package local.collage.workspace.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import local.collage.workspace.R
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.imaging.PageRasterizer
import local.collage.workspace.jpegencoding.EncoderBackend
import local.collage.workspace.jpegencoding.JpegEncoder
import local.collage.workspace.jpegencoding.OutputDynamicRange
import local.collage.workspace.layout.PixelSize
import kotlin.coroutines.coroutineContext

sealed interface ExportDestination {
    data object SystemGallery : ExportDestination
    data class SafFolder(val treeUri: Uri, val displayName: String? = null) : ExportDestination
}

enum class ExportScope {
    StagedBatch,
    CurrentPage,
}

data class BatchBlockingIssue(
    val pageId: String,
    val pageNumber: Int,
    val message: String,
)

data class ExportedPageOutcome(
    val pageNumber: Int,
    val fileName: String,
    val dynamicRange: OutputDynamicRange,
    val maxHeadroom: Float,
    val backend: EncoderBackend = EncoderBackend.MozJpeg444,
)

data class FailedExportPage(
    val pageNumber: Int,
    val page: CollagePage,
    val fileName: String,
    val error: String,
)

data class ExportProgress(
    val completed: Int,
    val total: Int,
    val currentPageNumber: Int,
)

data class ExportState(
    val scope: ExportScope = ExportScope.StagedBatch,
    val isRunning: Boolean = false,
    val progress: ExportProgress? = null,
    val batchPrefix: String? = null,
    val outcomes: List<ExportedPageOutcome> = emptyList(),
    val failures: List<FailedExportPage> = emptyList(),
    val statusMessage: String? = null,
    val completedButtonLabel: String? = null,
    val completedSnapshot: CompositionSnapshot? = null,
    val completedPageId: String? = null,
    val destinationLabel: String? = null,
) {
    val canRetry: Boolean
        get() = !isRunning && failures.isNotEmpty()

    val isCompletedSuccess: Boolean
        get() = !isRunning && outcomes.isNotEmpty() && failures.isEmpty() && completedButtonLabel != null

    fun isBatchCompletedFor(snapshot: CompositionSnapshot): Boolean =
        scope == ExportScope.StagedBatch && isCompletedSuccess && completedSnapshot == snapshot

    fun isCurrentPageCompletedFor(snapshot: CompositionSnapshot, pageId: String): Boolean =
        scope == ExportScope.CurrentPage &&
            isCompletedSuccess &&
            completedSnapshot == snapshot &&
            completedPageId == pageId
}

/**
 * Sole owner of batch export lifecycle: snapshot freezing, validation, sequential rasterization,
 * atomic file publishing (MediaStore Pictures/发了吗 or SAF tree), cancellation cleanup, and retry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExportSession(
    context: Context,
    private val assetLibrary: AssetLibraryStore,
    private val rasterizer: PageRasterizer,
    private val encoder: JpegEncoder,
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))

    private val _state = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var lastFrozenSnapshot: CompositionSnapshot? = null
    private var lastAssetSizes: Map<String, PixelSize> = emptyMap()
    private var lastDestination: ExportDestination? = null
    private var lastScope: ExportScope = ExportScope.StagedBatch
    private var lastTargetPageId: String? = null

    private val appName: String = appContext.getString(R.string.app_name)

    suspend fun validate(snapshot: CompositionSnapshot): BatchBlockingIssue? = withContext(Dispatchers.IO) {
        snapshot.stagedPages.forEachIndexed { idx, page ->
            coroutineContext.ensureActive()
            val number = idx + 1
            if (!page.isComplete) {
                return@withContext BatchBlockingIssue(
                    pageId = page.id,
                    pageNumber = number,
                    message = "第 $number 张尚有空照片位",
                )
            }
            for (slot in page.slots) {
                coroutineContext.ensureActive()
                val assetId = slot.assetId ?: continue
                if (!assetLibrary.isAssetReadable(assetId)) {
                    return@withContext BatchBlockingIssue(
                        pageId = page.id,
                        pageNumber = number,
                        message = "第 $number 张有缺失或不可读照片",
                    )
                }
            }
        }
        null
    }

    fun startBatch(
        snapshot: CompositionSnapshot,
        assetSizes: Map<String, PixelSize>,
        destination: ExportDestination,
    ) {
        if (_state.value.isRunning) return
        val pages = snapshot.stagedPages
        if (pages.isEmpty()) return

        // Fast in-memory completeness guard before launching background IO validation & export
        pages.forEachIndexed { idx, page ->
            if (!page.isComplete) {
                _state.update { it.copy(statusMessage = "第 ${idx + 1} 张尚有空照片位") }
                return
            }
        }

        val prefix = ExportBatchName.makePrefix()
        val tasks = pages.mapIndexed { idx, page ->
            val num = idx + 1
            Triple(num, page, ExportBatchName.pageFileName(prefix, num))
        }

        lastFrozenSnapshot = snapshot
        lastAssetSizes = HashMap(assetSizes)
        lastDestination = destination
        lastScope = ExportScope.StagedBatch
        lastTargetPageId = null

        launchTasks(
            scope = ExportScope.StagedBatch,
            targetPageId = null,
            prefix = prefix,
            snapshot = snapshot,
            assetSizes = lastAssetSizes,
            destination = destination,
            tasks = tasks,
            previousOutcomes = emptyList(),
        )
    }

    /**
     * Exports only the currently active canvas page (draft or selected staged page)
     * without requiring it to be added to the staging queue.
     */
    fun startCurrentPage(
        snapshot: CompositionSnapshot,
        page: CollagePage,
        assetSizes: Map<String, PixelSize>,
        destination: ExportDestination,
    ) {
        if (_state.value.isRunning) return
        if (!page.isComplete) {
            _state.value = ExportState(
                scope = ExportScope.CurrentPage,
                statusMessage = "当前画布尚有空照片位",
            )
            return
        }

        val prefix = ExportBatchName.makePrefix()
        val tasks = listOf(Triple(1, page, ExportBatchName.pageFileName(prefix, 1)))

        lastFrozenSnapshot = snapshot
        lastAssetSizes = HashMap(assetSizes)
        lastDestination = destination
        lastScope = ExportScope.CurrentPage
        lastTargetPageId = page.id

        launchTasks(
            scope = ExportScope.CurrentPage,
            targetPageId = page.id,
            prefix = prefix,
            snapshot = snapshot,
            assetSizes = lastAssetSizes,
            destination = destination,
            tasks = tasks,
            previousOutcomes = emptyList(),
        )
    }

    fun retryFailed() {
        val current = _state.value
        val snapshot = lastFrozenSnapshot ?: return
        val destination = lastDestination ?: return
        val prefix = current.batchPrefix ?: return
        if (current.isRunning || current.failures.isEmpty()) return

        val retryTasks = current.failures.map { Triple(it.pageNumber, it.page, it.fileName) }
        launchTasks(
            scope = lastScope,
            targetPageId = lastTargetPageId,
            prefix = prefix,
            snapshot = snapshot,
            assetSizes = lastAssetSizes,
            destination = destination,
            tasks = retryTasks,
            previousOutcomes = current.outcomes,
        )
    }

    fun cancel() {
        activeJob?.cancel()
    }

    fun dismissStatus() {
        if (_state.value.isRunning) return
        _state.value = ExportState()
    }

    /** The success button describes only the snapshot that produced those files. */
    fun clearCompletedStatusFor(snapshot: CompositionSnapshot) {
        val current = _state.value
        if (current.isCompletedSuccess && current.completedSnapshot != snapshot) {
            _state.value = ExportState()
        }
    }

    private fun launchTasks(
        scope: ExportScope,
        targetPageId: String?,
        prefix: String,
        snapshot: CompositionSnapshot,
        assetSizes: Map<String, PixelSize>,
        destination: ExportDestination,
        tasks: List<Triple<Int, CollagePage, String>>,
        previousOutcomes: List<ExportedPageOutcome>,
    ) {
        val destLabel = when (destination) {
            ExportDestination.SystemGallery -> "系统相册 / Pictures/$appName"
            is ExportDestination.SafFolder -> destination.displayName ?: "所选文件夹"
        }

        _state.value = ExportState(
            scope = scope,
            isRunning = true,
            progress = ExportProgress(
                completed = 0,
                total = tasks.size,
                currentPageNumber = tasks.first().first,
            ),
            batchPrefix = prefix,
            outcomes = previousOutcomes,
            failures = emptyList(),
            statusMessage = if (scope == ExportScope.CurrentPage) {
                "正在导出当前画布…"
            } else {
                "正在渲染 ${tasks.size} 张拼图…"
            },
            destinationLabel = destLabel,
        )

        activeJob = this.scope.launch {
            val outcomes = previousOutcomes.toMutableList()
            val failures = mutableListOf<FailedExportPage>()
            val completedPageNumbers = HashSet<Int>()
            val failedPageNumbers = HashSet<Int>()
            val progressMutex = Mutex()
            val pageSemaphore = Semaphore(permits = pageConcurrency(snapshot.canvas, tasks.size))
            var completedInRun = 0

            try {
                coroutineScope {
                    tasks.map { (pageNumber, page, fileName) ->
                        async {
                            pageSemaphore.withPermit {
                                coroutineContext.ensureActive()
                                try {
                                    val outcome = exportSinglePage(
                                        pageNumber = pageNumber,
                                        page = page,
                                        fileName = fileName,
                                        snapshot = snapshot,
                                        assetSizes = assetSizes,
                                        destination = destination,
                                    )
                                    progressMutex.withLock {
                                        outcomes.add(outcome)
                                        outcomes.sortBy { it.pageNumber }
                                        completedPageNumbers.add(pageNumber)
                                        completedInRun++
                                        _state.update {
                                            it.copy(
                                                outcomes = outcomes.toList(),
                                                progress = ExportProgress(
                                                    completed = completedInRun,
                                                    total = tasks.size,
                                                    currentPageNumber = pageNumber,
                                                ),
                                                statusMessage = "已完成 $completedInRun / ${tasks.size} 张…",
                                            )
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    progressMutex.withLock {
                                        failedPageNumbers.add(pageNumber)
                                        failures.add(
                                            FailedExportPage(
                                                pageNumber = pageNumber,
                                                page = page,
                                                fileName = fileName,
                                                error = t.message ?: "写入失败",
                                            ),
                                        )
                                        failures.sortBy { it.pageNumber }
                                        completedInRun++
                                        _state.update {
                                            it.copy(
                                                progress = ExportProgress(
                                                    completed = completedInRun,
                                                    total = tasks.size,
                                                    currentPageNumber = pageNumber,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }

                val hdrCount = outcomes.count { it.dynamicRange == OutputDynamicRange.UltraHdr }
                val sdrCount = outcomes.count { it.dynamicRange == OutputDynamicRange.Sdr }
                val mozCount = outcomes.count { it.backend == EncoderBackend.MozJpeg444 }
                val sdrTag = if (mozCount > 0) "SDR · MozJPEG 4:4:4" else "SDR"
                val drSummary = when {
                    hdrCount > 0 && sdrCount > 0 -> "含 $hdrCount 张 Ultra HDR · $sdrCount 张 $sdrTag"
                    hdrCount > 0 -> "全部 Ultra HDR"
                    else -> "全部 $sdrTag"
                }

                val summary = if (failures.isEmpty()) {
                    if (scope == ExportScope.CurrentPage) {
                        "已导出当前画布至$destLabel（$drSummary）"
                    } else {
                        "已导出 ${outcomes.size} 张至$destLabel（$drSummary）"
                    }
                } else {
                    if (scope == ExportScope.CurrentPage) {
                        "当前画布导出失败：${failures.first().error}"
                    } else {
                        "成功 ${outcomes.size} 张，失败 ${failures.size} 张，可按原编号重试"
                    }
                }
                val buttonLabel = if (failures.isEmpty()) {
                    if (scope == ExportScope.CurrentPage) {
                        "已导出当前"
                    } else {
                        "已导出 ${outcomes.size} 张至$destLabel"
                    }
                } else {
                    null
                }

                _state.update {
                    it.copy(
                        scope = scope,
                        isRunning = false,
                        progress = null,
                        outcomes = outcomes.toList(),
                        failures = failures.toList(),
                        statusMessage = summary,
                        completedButtonLabel = buttonLabel,
                        completedSnapshot = snapshot.takeIf { buttonLabel != null },
                        completedPageId = targetPageId.takeIf { buttonLabel != null },
                    )
                }
            } catch (_: CancellationException) {
                val remaining = tasks
                    .filter { (num, _, _) -> num !in completedPageNumbers && num !in failedPageNumbers }
                    .map { (num, pg, fn) -> FailedExportPage(num, pg, fn, "已取消") }
                val mergedFailures = (failures + remaining).sortedBy { it.pageNumber }
                _state.update {
                    it.copy(
                        isRunning = false,
                        progress = null,
                        outcomes = outcomes.toList(),
                        failures = mergedFailures,
                        statusMessage = "已取消导出，保留已完成的 ${outcomes.size} 张",
                    )
                }
            }
        }
    }

    private suspend fun exportSinglePage(
        pageNumber: Int,
        page: CollagePage,
        fileName: String,
        snapshot: CompositionSnapshot,
        assetSizes: Map<String, PixelSize>,
        destination: ExportDestination,
    ): ExportedPageOutcome = withContext(Dispatchers.IO) {
        val rasterized = rasterizer.rasterize(page, snapshot, assetSizes)
        try {
            coroutineContext.ensureActive()
            val report = when (destination) {
                ExportDestination.SystemGallery -> writeToMediaStore(fileName) { out ->
                    encoder.encode(rasterized, out)
                }
                is ExportDestination.SafFolder -> writeToSafTree(destination.treeUri, fileName) { out ->
                    encoder.encode(rasterized, out)
                }
            }
            ExportedPageOutcome(
                pageNumber = pageNumber,
                fileName = fileName,
                dynamicRange = report.dynamicRange,
                maxHeadroom = report.maxHeadroom,
                backend = report.backend,
            )
        } finally {
            if (!rasterized.bitmap.isRecycled) {
                rasterized.bitmap.recycle()
            }
        }
    }

    private fun <T> writeToMediaStore(fileName: String, writer: (java.io.OutputStream) -> T): T {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$appName")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法在系统相册中创建文件")
        try {
            val result = resolver.openOutputStream(uri)?.use { stream ->
                writer(stream).also { stream.flush() }
            } ?: throw IllegalStateException("无法打开相册输出流")

            val publish = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            return result
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun <T> writeToSafTree(treeUri: Uri, fileName: String, writer: (java.io.OutputStream) -> T): T {
        val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, "image/jpeg", fileName)
            ?: throw IllegalStateException("无法在目标目录创建 $fileName")
        try {
            return resolver.openOutputStream(createdUri, "w")?.use { stream ->
                writer(stream).also { stream.flush() }
            } ?: throw IllegalStateException("无法写入 $fileName")
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
            throw t
        }
    }

    companion object {
        /**
         * Pixel-adaptive page concurrency mirrored from macOS `ExportSession.concurrencyLimit`.
         * ≤ 6 MP keeps two pages in flight, > 6 MP still allows two, > 16 MP renders strictly one
         * page at a time so a 6144 × 6144 HDR batch never holds two ~150 MB canvases plus sources.
         */
        internal fun pageConcurrency(canvas: PixelSize, pageCount: Int, baseLimit: Int = 2): Int {
            val clamped = canvas.clamped
            val pixels = clamped.width.toLong() * clamped.height.toLong()
            val cap = when {
                pixels > 16_000_000L -> 1
                pixels > 6_000_000L -> minOf(2, baseLimit)
                else -> baseLimit
            }
            return maxOf(1, minOf(cap, maxOf(1, pageCount)))
        }
    }
}
