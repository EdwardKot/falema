package local.collage.workspace.assetlibrary

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import local.collage.workspace.layout.PixelSize
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Sole owner of photo source permissions, direct local folder scanning (with MANAGE_EXTERNAL_STORAGE),
 * fast DocumentsContract SAF folder enumeration, System Gallery (Photo Picker) imports,
 * and controlled read-only stream access.
 *
 * Thread-safety & performance design:
 * - All I/O (SAF cursors, File listing, EXIF probes) runs lock-free in parallel (limitedParallelism(4)).
 * - In-memory cache maps are mutated strictly under a short-held [cacheLock] (microseconds),
 *   so multithreaded throughput is preserved with zero race conditions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AssetLibraryStore(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val probeDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val scanGeneration = AtomicLong(0L)

    private val cacheLock = Any()
    private val directFolderNodes = ArrayList<FolderNode>()
    private val directAssetsCache = LinkedHashMap<String, List<PhotoAsset>>()
    private val safFolderNodes = ArrayList<FolderNode>()
    private val safAssetsCache = LinkedHashMap<String, List<PhotoAsset>>()
    private val galleryAssets = LinkedHashMap<String, PhotoAsset>()

    private var activeScanJob: Job? = null
    private var activeLocalScanJob: Job? = null
    private var activeImportJob: Job? = null
    private var activeProbeJob: Job? = null

    private val _state = MutableStateFlow(
        AssetLibraryState(hasAllFilesAccess = Environment.isExternalStorageManager()),
    )
    val state: StateFlow<AssetLibraryState> = _state.asStateFlow()

    val current: AssetLibraryState get() = _state.value

    init {
        scope.launch {
            val granted = Environment.isExternalStorageManager()
            _state.update { it.copy(hasAllFilesAccess = granted) }
            if (granted) {
                scanDirectLocalPhotoFolders(autoSelectIfEmpty = true)
            }
            restoreLastTreeIfPermitted()
        }
    }

    /**
     * Called from MainActivity.onResume() to detect newly granted All Files Access immediately.
     */
    fun refreshAllFilesAccessStatus() {
        val granted = Environment.isExternalStorageManager()
        val wasGranted = _state.value.hasAllFilesAccess
        _state.update { it.copy(hasAllFilesAccess = granted) }
        if (granted && (!wasGranted || synchronized(cacheLock) { directFolderNodes.isEmpty() })) {
            scanDirectLocalPhotoFolders(autoSelectIfEmpty = _state.value.selectedFolderId == null)
        }
    }

    /**
     * Scans standard local storage photo directories (DCIM, Pictures, Download) directly via java.io.File
     * when All Files Access is granted — zero SAF Binder IPC overhead.
     */
    fun scanDirectLocalPhotoFolders(autoSelectIfEmpty: Boolean = false) {
        if (!Environment.isExternalStorageManager()) {
            _state.update { it.copy(hasAllFilesAccess = false) }
            return
        }
        activeLocalScanJob?.cancel()
        val generation = scanGeneration.incrementAndGet()
        _state.update { it.copy(hasAllFilesAccess = true, loading = true, errorMessage = null) }

        activeLocalScanJob = scope.launch {
            try {
                val externalRoot = Environment.getExternalStorageDirectory()
                val roots = listOf(
                    "相机与相册 (DCIM)" to File(externalRoot, Environment.DIRECTORY_DCIM),
                    "图片 (Pictures)" to File(externalRoot, Environment.DIRECTORY_PICTURES),
                    "下载 (Download)" to File(externalRoot, Environment.DIRECTORY_DOWNLOADS),
                ).filter { (_, dir) -> dir.exists() && dir.isDirectory && dir.canRead() }

                val discoveredFolders = ArrayList<FolderNode>()
                val discoveredByFolder = LinkedHashMap<String, List<PhotoAsset>>()

                for ((label, rootDir) in roots) {
                    if (!isActive) return@launch
                    scanLocalDirRecursive(
                        dir = rootDir,
                        displayName = label,
                        parentId = null,
                        depth = 0,
                        maxDepth = 3,
                        outFolders = discoveredFolders,
                        outAssetsByFolder = discoveredByFolder,
                    )
                }

                if (!isActive) return@launch

                val visibleToProbe: List<PhotoAsset>
                synchronized(cacheLock) {
                    directFolderNodes.clear()
                    directFolderNodes.addAll(discoveredFolders)
                    directAssetsCache.clear()
                    directAssetsCache.putAll(discoveredByFolder)

                    val preferredFolder = if (autoSelectIfEmpty && _state.value.selectedFolderId == null) {
                        discoveredFolders.firstOrNull { it.photoCount > 0 }?.id
                            ?: discoveredFolders.firstOrNull()?.id
                    } else {
                        _state.value.selectedFolderId
                    }
                    visibleToProbe = publishSnapshotLocked(
                        selectedFolderId = preferredFolder,
                        loading = false,
                        errorMessage = null,
                    )
                }

                if (visibleToProbe.isNotEmpty()) {
                    launchDimensionProbe(visibleToProbe, generation)
                }
            } catch (t: Throwable) {
                if (!isActive) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        errorMessage = "扫描本机照片目录失败：${t.message ?: "请重试"}",
                    )
                }
            }
        }
    }

    private fun restoreLastTreeIfPermitted() {
        val savedUri = prefs.getString(KEY_LAST_TREE_URI, null) ?: return
        val uri = runCatching { Uri.parse(savedUri) }.getOrNull() ?: return
        val persisted = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        if (persisted) {
            openSafTree(uri, takePermission = false)
        }
    }

    /**
     * Opens a SAF folder tree (local storage or USB-C card reader) using fast DocumentsContract cursor queries.
     */
    fun openSafTree(treeUri: Uri, takePermission: Boolean = true) {
        if (takePermission) {
            runCatching {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.edit().putString(KEY_LAST_TREE_URI, treeUri.toString()).apply()
        }

        activeScanJob?.cancel()
        activeProbeJob?.cancel()
        val generation = scanGeneration.incrementAndGet()

        _state.update {
            it.copy(
                rootTreeUriString = treeUri.toString(),
                loading = true,
                errorMessage = null,
            )
        }

        activeScanJob = scope.launch {
            try {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val rootName = queryRootDisplayName(treeUri, rootDocId) ?: "已选文件夹"

                val discoveredFolders = ArrayList<FolderNode>()
                val discoveredByFolder = LinkedHashMap<String, List<PhotoAsset>>()

                scanSafFolderRecursive(
                    treeUri = treeUri,
                    folderDocId = rootDocId,
                    folderName = rootName,
                    parentId = null,
                    depth = 0,
                    maxDepth = 4,
                    outFolders = discoveredFolders,
                    outAssetsByFolder = discoveredByFolder,
                )

                if (!isActive || scanGeneration.get() != generation) return@launch

                val rootFolderId = safFolderKey(treeUri.toString(), rootDocId)
                val visible: List<PhotoAsset>
                synchronized(cacheLock) {
                    safFolderNodes.clear()
                    safFolderNodes.addAll(discoveredFolders)
                    safAssetsCache.clear()
                    safAssetsCache.putAll(discoveredByFolder)
                    visible = publishSnapshotLocked(
                        selectedFolderId = rootFolderId,
                        rootTreeUriString = treeUri.toString(),
                        loading = false,
                        errorMessage = null,
                    )
                }

                launchDimensionProbe(visible, generation)
            } catch (t: Throwable) {
                if (!isActive || scanGeneration.get() != generation) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        errorMessage = "读取文件夹失败：${t.message ?: "请重新选择目录"}",
                    )
                }
            }
        }
    }

    /**
     * Imports photos selected via Android System Photo Picker / System Gallery (系统图库导入).
     */
    fun importFromSystemGallery(uris: List<Uri>, append: Boolean = true) {
        if (uris.isEmpty()) return
        activeImportJob?.cancel()
        activeProbeJob?.cancel()
        val generation = scanGeneration.incrementAndGet()

        _state.update { it.copy(loading = true, errorMessage = null) }

        activeImportJob = scope.launch {
            try {
                val prepared = ArrayList<PhotoAsset>(uris.size)
                for (uri in uris) {
                    if (!isActive || scanGeneration.get() != generation) return@launch
                    runCatching {
                        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val id = uri.toString()
                    val meta = queryOpenableMeta(uri)
                    prepared.add(
                        PhotoAsset(
                            id = id,
                            uriString = id,
                            displayName = meta.displayName,
                            folderId = GALLERY_FOLDER_ID,
                            size = PixelSize(width = 4000, height = 3000),
                            sizeBytes = meta.sizeBytes,
                            lastModified = System.currentTimeMillis(),
                            mimeType = meta.mimeType,
                            sourceKind = AssetSourceKind.SystemGallery,
                            isSizeResolved = false,
                        ),
                    )
                }

                if (!isActive || scanGeneration.get() != generation) return@launch

                val newlyAdded = ArrayList<PhotoAsset>()
                val visible: List<PhotoAsset>
                synchronized(cacheLock) {
                    if (!append) galleryAssets.clear()
                    for (asset in prepared) {
                        if (!galleryAssets.containsKey(asset.id)) {
                            galleryAssets[asset.id] = asset
                            newlyAdded.add(asset)
                        }
                    }
                    visible = publishSnapshotLocked(
                        selectedFolderId = GALLERY_FOLDER_ID,
                        loading = false,
                        errorMessage = null,
                    )
                }

                launchDimensionProbe(newlyAdded.ifEmpty { visible }, generation)
            } catch (t: Throwable) {
                if (!isActive || scanGeneration.get() != generation) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        errorMessage = "系统图库导入失败：${t.message ?: "请重试"}",
                    )
                }
            }
        }
    }

    fun clearSystemGalleryImports() {
        synchronized(cacheLock) {
            galleryAssets.clear()
            val nextSelected = if (_state.value.selectedFolderId == GALLERY_FOLDER_ID) {
                (directFolderNodes + safFolderNodes).firstOrNull()?.id
            } else {
                _state.value.selectedFolderId
            }
            publishSnapshotLocked(selectedFolderId = nextSelected, loading = false, errorMessage = null)
        }
    }

    fun selectFolder(folderId: String) {
        val generation = scanGeneration.incrementAndGet()
        activeProbeJob?.cancel()
        val visible = synchronized(cacheLock) {
            publishSnapshotLocked(selectedFolderId = folderId, loading = false, errorMessage = null)
        }
        val unresolved = visible.filterNot { it.isSizeResolved }
        if (unresolved.isNotEmpty()) {
            launchDimensionProbe(unresolved, generation)
        }
    }

    fun refreshCurrentFolder() {
        val selected = _state.value.selectedFolderId
        when {
            selected == GALLERY_FOLDER_ID -> return
            selected?.startsWith(LOCAL_FOLDER_PREFIX) == true -> {
                scanDirectLocalPhotoFolders(autoSelectIfEmpty = false)
            }
            else -> {
                val treeUriStr = _state.value.rootTreeUriString ?: return
                val uri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return
                openSafTree(uri, takePermission = false)
            }
        }
    }

    /**
     * Thread-safe metadata update called from multi-threaded PreviewImageCache decoders.
     */
    fun updateAssetMetadata(assetId: String, orientedSize: PixelSize, isHdr: Boolean) {
        if (orientedSize.width <= 0 || orientedSize.height <= 0) return
        val existing = _state.value.allAssets[assetId] ?: return
        if (existing.isSizeResolved && existing.size == orientedSize && existing.isHdr == isHdr) return

        val updated = existing.copy(
            size = orientedSize,
            isSizeResolved = true,
            isHdr = existing.isHdr || isHdr,
        )
        synchronized(cacheLock) {
            when (updated.sourceKind) {
                AssetSourceKind.SystemGallery -> galleryAssets[assetId] = updated
                AssetSourceKind.DirectLocalFile -> {
                    directAssetsCache[updated.folderId]?.let { list ->
                        directAssetsCache[updated.folderId] = list.map { if (it.id == assetId) updated else it }
                    }
                }
                AssetSourceKind.SafFolder -> {
                    safAssetsCache[updated.folderId]?.let { list ->
                        safAssetsCache[updated.folderId] = list.map { if (it.id == assetId) updated else it }
                    }
                }
            }
            _state.update { current ->
                val nextAll = current.allAssets.toMutableMap()
                nextAll[assetId] = updated
                val nextVisible = current.visibleAssets.map { if (it.id == assetId) updated else it }
                current.copy(allAssets = nextAll, visibleAssets = nextVisible)
            }
        }
    }

    fun openInputStream(assetId: String): InputStream? {
        val uriStr = _state.value.allAssets[assetId]?.uriString ?: assetId
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        return if (uri.scheme == "file") {
            val path = uri.path ?: return null
            runCatching { FileInputStream(File(path)) }.getOrNull()
        } else {
            runCatching { resolver.openInputStream(uri) }.getOrNull()
        }
    }

    fun createImageDecoderSource(assetId: String): ImageDecoder.Source? {
        val uriStr = _state.value.allAssets[assetId]?.uriString ?: assetId
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        return if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val file = File(path)
            if (file.exists() && file.canRead()) {
                runCatching { ImageDecoder.createSource(file) }.getOrNull()
            } else {
                null
            }
        } else {
            runCatching { ImageDecoder.createSource(resolver, uri) }.getOrNull()
        }
    }

    /**
     * Must be called from a background IO coroutine (never main thread).
     */
    fun isAssetReadable(assetId: String): Boolean {
        val uriStr = _state.value.allAssets[assetId]?.uriString ?: assetId
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return false
        return if (uri.scheme == "file") {
            val path = uri.path ?: return false
            val file = File(path)
            file.exists() && file.canRead()
        } else {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
        }
    }

    /** Must be called while holding [cacheLock]. */
    private fun publishSnapshotLocked(
        selectedFolderId: String?,
        rootTreeUriString: String? = _state.value.rootTreeUriString,
        loading: Boolean,
        errorMessage: String?,
    ): List<PhotoAsset> {
        val mergedFolders = ArrayList<FolderNode>(
            1 + directFolderNodes.size + safFolderNodes.size,
        )
        if (galleryAssets.isNotEmpty()) {
            mergedFolders.add(
                FolderNode(
                    id = GALLERY_FOLDER_ID,
                    title = "系统图库",
                    treeUriString = null,
                    documentId = null,
                    parentId = null,
                    depth = 0,
                    photoCount = galleryAssets.size,
                    isSystemGallery = true,
                ),
            )
        }
        mergedFolders.addAll(safFolderNodes)
        mergedFolders.addAll(directFolderNodes)

        val mergedAll = LinkedHashMap<String, PhotoAsset>()
        galleryAssets.values.forEach { mergedAll[it.id] = it }
        safAssetsCache.values.forEach { list -> list.forEach { mergedAll[it.id] = it } }
        directAssetsCache.values.forEach { list -> list.forEach { mergedAll[it.id] = it } }

        val resolvedSelected = selectedFolderId?.takeIf { id ->
            id == GALLERY_FOLDER_ID && galleryAssets.isNotEmpty() ||
                safAssetsCache.containsKey(id) ||
                directAssetsCache.containsKey(id)
        } ?: mergedFolders.firstOrNull()?.id

        val visible = when {
            resolvedSelected == null -> emptyList()
            resolvedSelected == GALLERY_FOLDER_ID -> galleryAssets.values.toList()
            safAssetsCache.containsKey(resolvedSelected) -> safAssetsCache[resolvedSelected].orEmpty()
            else -> directAssetsCache[resolvedSelected].orEmpty()
        }

        _state.update { current ->
            current.copy(
                rootTreeUriString = rootTreeUriString,
                folders = mergedFolders,
                selectedFolderId = resolvedSelected,
                allAssets = mergedAll,
                visibleAssets = visible,
                loading = loading,
                errorMessage = errorMessage,
            )
        }
        return visible
    }

    private fun scanLocalDirRecursive(
        dir: File,
        displayName: String,
        parentId: String?,
        depth: Int,
        maxDepth: Int,
        outFolders: MutableList<FolderNode>,
        outAssetsByFolder: MutableMap<String, List<PhotoAsset>>,
    ) {
        val entries = dir.listFiles() ?: return
        val folderKey = "$LOCAL_FOLDER_PREFIX${dir.absolutePath}"
        val photos = ArrayList<PhotoAsset>()
        val subdirs = ArrayList<File>()

        for (entry in entries) {
            val name = entry.name
            if (name.startsWith(".")) continue
            if (entry.isDirectory) {
                if (depth < maxDepth && entry.canRead()) {
                    subdirs.add(entry)
                }
            } else if (entry.isFile && isSupportedImage("", name)) {
                val uriStr = Uri.fromFile(entry).toString()
                photos.add(
                    PhotoAsset(
                        id = uriStr,
                        uriString = uriStr,
                        displayName = name,
                        folderId = folderKey,
                        size = PixelSize(width = 4000, height = 3000),
                        sizeBytes = entry.length(),
                        lastModified = entry.lastModified(),
                        mimeType = mimeFromExtension(name),
                        sourceKind = AssetSourceKind.DirectLocalFile,
                        isSizeResolved = false,
                    ),
                )
            }
        }

        photos.sortByDescending { it.lastModified }
        subdirs.sortBy { it.name.lowercase() }

        val childFolders = ArrayList<FolderNode>()
        val childAssets = LinkedHashMap<String, List<PhotoAsset>>()
        for (sub in subdirs) {
            scanLocalDirRecursive(
                dir = sub,
                displayName = sub.name,
                parentId = folderKey,
                depth = depth + 1,
                maxDepth = maxDepth,
                outFolders = childFolders,
                outAssetsByFolder = childAssets,
            )
        }

        // Only add directories that contain photos directly or in descendants (keeps folder list tidy)
        if (photos.isNotEmpty() || childFolders.isNotEmpty()) {
            outFolders.add(
                FolderNode(
                    id = folderKey,
                    title = displayName,
                    treeUriString = null,
                    documentId = dir.absolutePath,
                    parentId = parentId,
                    depth = depth,
                    photoCount = photos.size,
                    isDirectLocal = true,
                    hasChildren = childFolders.isNotEmpty(),
                ),
            )
            outAssetsByFolder[folderKey] = photos
            outFolders.addAll(childFolders)
            outAssetsByFolder.putAll(childAssets)
        }
    }

    private fun scanSafFolderRecursive(
        treeUri: Uri,
        folderDocId: String,
        folderName: String,
        parentId: String?,
        depth: Int,
        maxDepth: Int,
        outFolders: MutableList<FolderNode>,
        outAssetsByFolder: MutableMap<String, List<PhotoAsset>>,
    ) {
        val folderKey = safFolderKey(treeUri.toString(), folderDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        val photos = ArrayList<PhotoAsset>()
        val subdirs = ArrayList<Pair<String, String>>()

        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                if (name.startsWith(".")) continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (depth < maxDepth) {
                        subdirs.add(docId to name.ifBlank { docId })
                    }
                } else if (isSupportedImage(mime, name)) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                    val lastMod = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                    val uriStr = docUri.toString()
                    photos.add(
                        PhotoAsset(
                            id = uriStr,
                            uriString = uriStr,
                            displayName = name.ifBlank { docId },
                            folderId = folderKey,
                            size = PixelSize(width = 4000, height = 3000),
                            sizeBytes = sizeBytes,
                            lastModified = lastMod,
                            mimeType = mime,
                            sourceKind = AssetSourceKind.SafFolder,
                            isSizeResolved = false,
                        ),
                    )
                }
            }
        }

        photos.sortBy { it.displayName.lowercase() }
        subdirs.sortBy { it.second.lowercase() }

        outFolders.add(
            FolderNode(
                id = folderKey,
                title = folderName,
                treeUriString = treeUri.toString(),
                documentId = folderDocId,
                parentId = parentId,
                depth = depth,
                photoCount = photos.size,
                isSystemGallery = false,
                hasChildren = subdirs.isNotEmpty(),
            ),
        )
        outAssetsByFolder[folderKey] = photos

        for ((childDocId, childName) in subdirs) {
            scanSafFolderRecursive(
                treeUri = treeUri,
                folderDocId = childDocId,
                folderName = childName,
                parentId = folderKey,
                depth = depth + 1,
                maxDepth = maxDepth,
                outFolders = outFolders,
                outAssetsByFolder = outAssetsByFolder,
            )
        }
    }

    private fun launchDimensionProbe(assets: List<PhotoAsset>, generation: Long) {
        val pending = assets.filterNot { it.isSizeResolved }
        if (pending.isEmpty()) return

        activeProbeJob = scope.launch {
            val batchSize = 16
            for (chunk in pending.chunked(batchSize)) {
                if (!isActive || scanGeneration.get() != generation) return@launch
                // Lock-free 4-way parallel EXIF & bounds probing
                val probed = coroutineScope {
                    chunk.map { asset ->
                        async(probeDispatcher) {
                            val size = probeOrientedSize(asset.uriString)
                            if (size != null) asset.id to size else null
                        }
                    }.awaitAll().filterNotNull().toMap()
                }
                if (probed.isEmpty() || !isActive || scanGeneration.get() != generation) continue

                applyProbedSizes(probed)
            }
        }
    }

    private fun applyProbedSizes(probed: Map<String, PixelSize>) {
        synchronized(cacheLock) {
            probed.forEach { (id, size) ->
                galleryAssets[id]?.let { existing ->
                    galleryAssets[id] = existing.copy(size = size, isSizeResolved = true)
                }
            }
            fun updateMap(map: LinkedHashMap<String, List<PhotoAsset>>) {
                map.keys.toList().forEach { key ->
                    val list = map[key] ?: return@forEach
                    var changed = false
                    val updated = list.map { asset ->
                        val resolved = probed[asset.id]
                        if (resolved != null) {
                            changed = true
                            asset.copy(size = resolved, isSizeResolved = true)
                        } else {
                            asset
                        }
                    }
                    if (changed) map[key] = updated
                }
            }
            updateMap(safAssetsCache)
            updateMap(directAssetsCache)

            _state.update { current ->
                val nextAll = current.allAssets.toMutableMap()
                probed.forEach { (id, size) ->
                    nextAll[id]?.let { existing ->
                        nextAll[id] = existing.copy(size = size, isSizeResolved = true)
                    }
                }
                val nextVisible = current.visibleAssets.map { asset ->
                    val resolved = probed[asset.id]
                    if (resolved != null) asset.copy(size = resolved, isSizeResolved = true) else asset
                }
                current.copy(allAssets = nextAll, visibleAssets = nextVisible)
            }
        }
    }

    private fun probeOrientedSize(uriStr: String): PixelSize? {
        return runCatching {
            val uri = Uri.parse(uriStr)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val orientation: Int

            if (uri.scheme == "file") {
                val path = uri.path ?: return@runCatching null
                BitmapFactory.decodeFile(path, bounds)
                orientation = runCatching {
                    ExifInterface(path).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } else {
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                orientation = resolver.openInputStream(uri)?.use { stream ->
                    runCatching {
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            }

            var w = bounds.outWidth
            var h = bounds.outHeight
            if (w <= 0 || h <= 0) return@runCatching null

            if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                val tmp = w
                w = h
                h = tmp
            }
            PixelSize(width = w, height = h)
        }.getOrNull()
    }

    private fun queryRootDisplayName(treeUri: Uri, rootDocId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return runCatching {
            resolver.query(docUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private data class OpenableMeta(
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String,
    )

    private fun queryOpenableMeta(uri: Uri): OpenableMeta {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "图库照片"
        var sizeBytes = 0L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
        }
        val mimeType = resolver.getType(uri) ?: "image/jpeg"
        return OpenableMeta(displayName = displayName, sizeBytes = sizeBytes, mimeType = mimeType)
    }

    private fun isSupportedImage(mimeType: String, displayName: String): Boolean {
        val lowerMime = mimeType.lowercase()
        if (lowerMime.startsWith("image/") && !lowerMime.contains("svg") && !lowerMime.contains("gif")) {
            return true
        }
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXTENSIONS
    }

    private fun mimeFromExtension(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "avif" -> "image/avif"
        "dng" -> "image/x-adobe-dng"
        else -> "image/jpeg"
    }

    private fun safFolderKey(treeUri: String, docId: String): String = "$treeUri::$docId"

    companion object {
        const val GALLERY_FOLDER_ID = "gallery://imported"
        private const val LOCAL_FOLDER_PREFIX = "local://"
        private const val PREFS_NAME = "asset_library_prefs"
        private const val KEY_LAST_TREE_URI = "last_saf_tree_uri"
        private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "avif", "dng")
    }
}
