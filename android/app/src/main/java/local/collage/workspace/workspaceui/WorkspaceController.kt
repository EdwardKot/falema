package local.collage.workspace.workspaceui

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.assetlibrary.PhotoAsset
import local.collage.workspace.colorassist.ColorAssistEngine
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.composition.PhotoBackground
import local.collage.workspace.composition.SlotAddress
import local.collage.workspace.export.BatchBlockingIssue
import local.collage.workspace.export.ExportDestination
import local.collage.workspace.export.ExportScope
import local.collage.workspace.export.ExportSession
import local.collage.workspace.imaging.CacheManager
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PhotoAlignment
import local.collage.workspace.pairingassist.RandomPairing
import local.collage.workspace.pairingassist.SmartPairingEngine
import local.collage.workspace.presetlibrary.LayoutExchange
import local.collage.workspace.presetlibrary.PresetLibraryStore
import local.collage.workspace.projectdocument.ProjectDocumentStore
import local.collage.workspace.updater.AppUpdateManager

enum class LibraryUsageFilter(val title: String) {
    All("全部"),
    Unused("未使用"),
    Used("已使用"),
}

enum class StudioPaneTab(val title: String) {
    Canvas("画布"),
    Library("素材"),
    Inspector("参数"),
    Staging("待渲染"),
}

data class WorkspaceUiState(
    val selectedPageId: String? = null, // null => draft
    val selectedSlotIds: Set<String> = emptySet(),
    val primarySlotId: String? = null,
    val multiSelectMode: Boolean = false,
    val selectedAssetId: String? = null,
    val keptSlotId: String? = null,
    val pickingColor: Boolean = false,
    val isComputingSoftBg: Boolean = false,
    val stagingAfterFill: Boolean = false,
    val isSmartPairing: Boolean = false,
    val pairReason: String? = null,
    val usageFilter: LibraryUsageFilter = LibraryUsageFilter.All,
    val showLibraryPane: Boolean = true,
    val showInspectorPane: Boolean = true,
    val portraitTab: StudioPaneTab = StudioPaneTab.Library,
    val compactTab: StudioPaneTab = StudioPaneTab.Canvas,
    val showBatchReview: Boolean = false,
    val exportDialogScope: ExportScope? = null,
    val showColorPicker: Boolean = false,
    val showSavePresetDialog: Boolean = false,
    val showSaveTemplateDialog: Boolean = false,
    /** Pasted layout awaiting confirmation in the import preview. */
    val layoutImport: LayoutExchange.Imported? = null,
    val showStorageAndCacheDialog: Boolean = false,
    val bannerMessage: String? = null,
)

/**
 * Coordinates short-lived UI interaction state and delegates all persistent mutations
 * to the single-owner business modules. Zero main-thread disk or SAF I/O.
 */
class WorkspaceController(
    val compositionStore: CompositionStore,
    val assetLibrary: AssetLibraryStore,
    val colorAssist: ColorAssistEngine,
    val smartPairing: SmartPairingEngine,
    val presetLibrary: PresetLibraryStore,
    val projectDocument: ProjectDocumentStore,
    val exportSession: ExportSession,
    val cacheManager: CacheManager,
    val appUpdateManager: AppUpdateManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    private val _blockingIssue = MutableStateFlow<BatchBlockingIssue?>(null)
    val blockingIssue: StateFlow<BatchBlockingIssue?> = _blockingIssue.asStateFlow()

    internal val photoDrag = PhotoDragSession(::commitPhotoDrop) { source ->
        source.slot?.let { removePhotoFromSlot(it, source.assetId) }
    }

    private var lastRandomAssignments: Map<String, String> = emptyMap()
    private var lastSmartPairSet: Set<String> = emptySet()
    private var pendingSafExportScope: ExportScope = ExportScope.StagedBatch
    private var pairingJob: Job? = null
    private var colorJob: Job? = null
    private var pendingFill: PendingSmartFill? = null

    private fun cancelColorJob() {
        colorJob?.cancel()
        pendingFill = null
        _uiState.update { it.copy(isComputingSoftBg = false, stagingAfterFill = false) }
    }
    private var bannerJob: Job? = null

    init {
        scope.launch {
            compositionStore.snapshot.collectLatest { snap ->
                reconcileSelection(snap)
            }
        }

        scope.launch {
            combine(compositionStore.snapshot, exportSession.state) { snap, export ->
                export.isCompletedSuccess && export.completedSnapshot != snap
            }.collect { stale ->
                if (stale) exportSession.clearCompletedStatusFor(compositionStore.current)
            }
        }

        // Notify via floating canvas capsule when a single-page top-bar export finishes
        scope.launch {
            var wasRunningCurrentPage = false
            exportSession.state.collect { export ->
                if (export.scope == ExportScope.CurrentPage && export.isRunning) {
                    wasRunningCurrentPage = true
                } else if (wasRunningCurrentPage && export.scope == ExportScope.CurrentPage && !export.isRunning) {
                    wasRunningCurrentPage = false
                    export.statusMessage?.let(::showBanner)
                }
            }
        }

        // Background smart-pairing pre-analysis: profile the open folder while the user browses so
        // the first tap is (nearly) instant. Restarts on folder/content change, pauses during a tap.
        scope.launch {
            combine(assetLibrary.state, _uiState.map { it.isSmartPairing }.distinctUntilChanged()) { library, pairing ->
                PrewarmKey(library.selectedFolderId, library.loading, library.visibleAssets.size, pairing)
            }.distinctUntilChanged().collectLatest { key ->
                if (key.loading || key.paused || key.count < 2) return@collectLatest
                delay(1_500) // let the thumbnail grid decode first
                val usage = compositionStore.stagedUsage.value.counts
                val ordered = assetLibrary.current.visibleAssets.sortedBy { (usage[it.id] ?: 0) > 0 }
                smartPairing.prewarm(ordered)
            }
        }

        // Reactive background batch validation (zero Main-thread SAF/ContentResolver I/O)
        scope.launch {
            combine(
                compositionStore.snapshot,
                assetLibrary.state,
            ) { snap, _ -> snap }.collectLatest { snap ->
                if (snap.stagedPages.isEmpty()) {
                    _blockingIssue.value = null
                } else {
                    delay(120)
                    _blockingIssue.value = exportSession.validate(snap)
                }
            }
        }
    }

    private data class PrewarmKey(val folderId: String?, val loading: Boolean, val count: Int, val paused: Boolean)

    fun activePage(snapshot: CompositionSnapshot = compositionStore.current): CollagePage {
        val pageId = _uiState.value.selectedPageId
        return if (pageId != null) {
            snapshot.page(pageId) ?: snapshot.draft
        } else {
            snapshot.draft
        }
    }

    fun isEditingDraft(snapshot: CompositionSnapshot = compositionStore.current): Boolean =
        activePage(snapshot).id == snapshot.draft.id

    fun selectPage(pageId: String?) {
        photoDrag.cancel()
        pairingJob?.cancel()
        val snap = compositionStore.current
        val target = if (pageId == null) snap.draft else (snap.page(pageId) ?: snap.draft)
        if (target.id != activePage().id) cancelColorJob()
        val firstSlot = target.slots.firstOrNull()?.id
        _uiState.update {
            it.copy(
                selectedPageId = if (target.id == snap.draft.id) null else target.id,
                primarySlotId = firstSlot,
                selectedSlotIds = firstSlot?.let(::setOf) ?: emptySet(),
                keptSlotId = null,
                pickingColor = false,
                isSmartPairing = false,
                pairReason = null,
            )
        }
    }

    fun selectSlot(slotId: String) {
        val page = activePage()
        _uiState.update { state ->
            if (page.template == PageTemplate.Free && state.multiSelectMode) {
                val nextSet = if (slotId in state.selectedSlotIds) {
                    state.selectedSlotIds - slotId
                } else {
                    state.selectedSlotIds + slotId
                }
                state.copy(
                    selectedSlotIds = nextSet,
                    primarySlotId = nextSet.lastOrNull(),
                )
            } else {
                state.copy(
                    primarySlotId = slotId,
                    selectedSlotIds = setOf(slotId),
                )
            }
        }
    }

    fun toggleMultiSelectMode() {
        _uiState.update { state ->
            val next = !state.multiSelectMode
            state.copy(
                multiSelectMode = next,
                selectedSlotIds = if (!next) {
                    state.primarySlotId?.let(::setOf) ?: emptySet()
                } else {
                    state.selectedSlotIds
                },
            )
        }
    }

    fun selectLibraryAsset(assetId: String?) {
        _uiState.update { it.copy(selectedAssetId = assetId) }
    }

    /** External keyboard arrow-key navigation across visible filtered library assets. */
    fun stepLibraryAssetSelection(delta: Int) {
        val visible = filteredVisibleAssets()
        if (visible.isEmpty()) return
        val currentId = _uiState.value.selectedAssetId
        val currentIndex = visible.indexOfFirst { it.id == currentId }
        val nextIndex = if (currentIndex < 0) {
            0
        } else {
            (currentIndex + delta).coerceIn(0, visible.lastIndex)
        }
        _uiState.update { it.copy(selectedAssetId = visible[nextIndex].id) }
    }

    /** External keyboard Enter key places the highlighted library asset. */
    fun placeSelectedLibraryAsset(): Boolean {
        val selectedId = _uiState.value.selectedAssetId ?: return false
        val asset = filteredVisibleAssets().firstOrNull { it.id == selectedId } ?: return false
        placeAssetFromLibrary(asset)
        return true
    }

    private fun filteredVisibleAssets(): List<PhotoAsset> {
        val assets = assetLibrary.current.visibleAssets
        val counts = compositionStore.stagedUsage.value.counts
        return when (_uiState.value.usageFilter) {
            LibraryUsageFilter.All -> assets
            LibraryUsageFilter.Unused -> assets.filter { (counts[it.id] ?: 0) == 0 }
            LibraryUsageFilter.Used -> assets.filter { (counts[it.id] ?: 0) > 0 }
        }
    }

    private fun commitPhotoDrop(source: PhotoDragSource, destination: SlotAddress) {
        val snapshot = compositionStore.current
        val page = activePage(snapshot)
        val target = snapshot.page(destination.pageId) ?: return
        if (page.id != source.canvasPageId || target.slots.none { it.id == destination.slotId }) return
        val from = source.slot
        if (from != null) {
            if (snapshot.assetAt(from) == source.assetId) swapPhotos(from, destination)
        } else if (target.id == page.id && filteredVisibleAssets().any { it.id == source.assetId }) {
            placeAssetInSlot(source.assetId, target.id, destination.slotId)
        }
    }

    internal fun swapPhotos(from: SlotAddress, to: SlotAddress): Boolean {
        val snapshot = compositionStore.current
        val sourceAsset = snapshot.assetAt(from) ?: return false
        if (from.pageId != activePage(snapshot).id || sourceAsset == snapshot.assetAt(to)) return false
        if (!compositionStore.swap(from, to)) return false

        val samePage = from.pageId == to.pageId
        _uiState.update {
            it.copy(
                primarySlotId = if (samePage) to.slotId else it.primarySlotId,
                selectedSlotIds = if (samePage) setOf(to.slotId) else it.selectedSlotIds,
                keptSlotId = when (it.keptSlotId) {
                    from.slotId -> to.slotId.takeIf { samePage }
                    to.slotId -> from.slotId.takeIf { samePage }
                    else -> it.keptSlotId
                },
                pairReason = null,
            )
        }
        return true
    }

    /**
     * One-tap fast photo placement from library: places into selected empty slot,
     * or selected slot, or first empty slot, then advances selection to the next empty slot.
     */
    fun placeAssetFromLibrary(asset: PhotoAsset) {
        val snap = compositionStore.current
        val page = activePage(snap)
        val currentSlotId = _uiState.value.primarySlotId

        val targetSlot = when {
            currentSlotId != null && page.slots.any { it.id == currentSlotId && it.assetId == null } ->
                page.slots.first { it.id == currentSlotId }
            page.slots.any { it.assetId == null } ->
                page.slots.first { it.assetId == null }
            currentSlotId != null && page.slots.any { it.id == currentSlotId } ->
                page.slots.first { it.id == currentSlotId }
            else -> page.slots.firstOrNull()
        } ?: return

        compositionStore.place(asset.id, page.id, targetSlot.id)

        val updatedPage = compositionStore.current.page(page.id) ?: return
        val nextEmpty = updatedPage.slots.firstOrNull { it.assetId == null }
        val nextFocus = nextEmpty?.id ?: targetSlot.id
        _uiState.update {
            it.copy(
                selectedAssetId = asset.id,
                primarySlotId = nextFocus,
                selectedSlotIds = setOf(nextFocus),
                pairReason = null,
            )
        }
    }

    fun placeAssetInSlot(assetId: String, pageId: String, slotId: String) {
        compositionStore.place(assetId, pageId, slotId)
        _uiState.update {
            it.copy(
                selectedAssetId = assetId,
                primarySlotId = slotId,
                selectedSlotIds = setOf(slotId),
                pairReason = null,
            )
        }
    }

    internal fun removePhotoFromSlot(slot: SlotAddress, expectedAssetId: String): Boolean {
        val snapshot = compositionStore.current
        if (activePage(snapshot).id != slot.pageId || snapshot.assetAt(slot) != expectedAssetId) return false
        compositionStore.place(null, slot.pageId, slot.slotId)
        _uiState.update { state ->
            state.copy(
                keptSlotId = state.keptSlotId?.takeUnless { it == slot.slotId },
                pairReason = null,
            )
        }
        return true
    }

    fun clearActivePage() {
        photoDrag.cancel()
        val page = activePage()
        compositionStore.clearPage(page.id)
        _uiState.update {
            it.copy(
                keptSlotId = null,
                pairReason = null,
            )
        }
    }

    fun toggleKeepSelectedSlot() {
        val page = activePage()
        if (page.slots.size < 2) return
        val selectedId = _uiState.value.primarySlotId ?: return
        val slot = page.slots.firstOrNull { it.id == selectedId } ?: return
        if (slot.assetId == null) return
        _uiState.update { state ->
            state.copy(keptSlotId = if (state.keptSlotId == selectedId) null else selectedId)
        }
    }

    fun stageCurrentDraft() {
        if (!isEditingDraft()) {
            selectPage(null)
            return
        }
        pendingFill?.let { request ->
            request.requestStage()
            _uiState.update { it.copy(stagingAfterFill = request.stageRequested) }
            return
        }
        if (compositionStore.stageDraft()) {
            val nextDraft = compositionStore.current.draft
            val firstSlot = nextDraft.slots.firstOrNull()?.id
            _uiState.update {
                it.copy(
                    selectedPageId = null,
                    primarySlotId = firstSlot,
                    selectedSlotIds = firstSlot?.let(::setOf) ?: emptySet(),
                    keptSlotId = null,
                    pairReason = null,
                )
            }
            showBanner("已加入待渲染（共 ${compositionStore.current.stagedPages.size} 张）")
        }
    }

    fun randomizeActivePage() {
        val page = activePage()
        val candidates = assetLibrary.current.visibleAssets.map { it.id }
        val usage = compositionStore.stagedUsage.value.counts
        val kept = _uiState.value.keptSlotId?.takeIf { id ->
            page.slots.any { it.id == id && it.assetId != null }
        }
        val proposal = RandomPairing.propose(
            slots = page.slots,
            keepingSlotId = kept,
            candidates = candidates,
            usage = usage,
            excludingPrevious = lastRandomAssignments,
        )
        if (proposal == null) {
            showBanner("当前素材数量不足，无法随机配图")
            return
        }
        lastRandomAssignments = proposal
        compositionStore.applyPair(proposal, page.id, "随机配图")
        _uiState.update { it.copy(pairReason = null) }
    }

    fun runOrCancelSmartPairing() {
        if (_uiState.value.isSmartPairing) {
            pairingJob?.cancel()
            _uiState.update { it.copy(isSmartPairing = false) }
            return
        }
        val page = activePage()
        val candidates = assetLibrary.current.visibleAssets
        if (page.slots.size < 2 || candidates.size < 2) {
            showBanner("需要至少 2 个照片位和 2 张未使用素材")
            return
        }
        val kept = _uiState.value.keptSlotId?.takeIf { id ->
            page.slots.any { it.id == id && it.assetId != null }
        }
        val expectedPageId = page.id

        pairingJob?.cancel()
        _uiState.update { it.copy(isSmartPairing = true, pairReason = null) }
        pairingJob = scope.launch {
            try {
                val suggestion = smartPairing.propose(
                    slots = page.slots,
                    keepingSlotId = kept,
                    candidates = candidates,
                    stagedUsage = compositionStore.stagedUsage.value.counts,
                    previousPair = lastSmartPairSet,
                )
                if (activePage().id != expectedPageId) return@launch

                if (suggestion == null) {
                    _uiState.update { it.copy(isSmartPairing = false) }
                    showBanner("未使用素材不足，无法智能配对")
                    return@launch
                }
                lastSmartPairSet = suggestion.assignments.values.toSet()
                compositionStore.applyPair(suggestion.assignments, expectedPageId, "智能配对")
                _uiState.update {
                    it.copy(
                        isSmartPairing = false,
                        pairReason = suggestion.reason,
                    )
                }
            } catch (_: Throwable) {
                _uiState.update { it.copy(isSmartPairing = false) }
            }
        }
    }

    fun toggleEyedropper() {
        val page = activePage()
        if (page.slots.none { it.assetId != null }) return
        _uiState.update {
            it.copy(
                pickingColor = !it.pickingColor,
            )
        }
    }

    fun exitEyedropper() {
        _uiState.update { it.copy(pickingColor = false) }
    }

    /** Sets the base background (swatch or picker) and clears the active page's photo background. */
    fun setBaseBackground(color: BackgroundColor) {
        compositionStore.setBackground(color, activePage().id)
    }

    fun sampleColorAt(assetId: String, normX: Double, normY: Double) {
        val expectedPage = activePage()
        _uiState.update { it.copy(pickingColor = false) }
        cancelColorJob()
        colorJob = scope.launch {
            val sampled = colorAssist.samplePixel(assetId, normX, normY) ?: return@launch
            // Lands only if the user is still on the same, unchanged page.
            if (activePage() == expectedPage) {
                compositionStore.setPhotoBackground(PhotoBackground(color = sampled), expectedPage.id)
            }
        }
    }

    fun generateSoftBackground() {
        val snap = compositionStore.current
        val page = activePage(snap)
        val placements = page.placements(snap.canvas, snap.arrangement, assetLibrary.current.assetSizes)
        val contributions = page.slots.zip(placements).mapNotNull { (slot, placement) ->
            val assetId = slot.assetId ?: return@mapNotNull null
            val area = placement.image?.area ?: placement.slot.area
            ColorAssistEngine.Contribution(assetId = assetId, area = area, frame = placement.image)
        }
        if (contributions.isEmpty()) return

        if (pendingFill != null) return
        cancelColorJob()
        val request = PendingSmartFill(page, snap)
        pendingFill = request
        _uiState.update { it.copy(isComputingSoftBg = true) }
        colorJob = scope.launch {
            try {
                val result = colorAssist.adaptiveBackdrop(contributions, canvas = snap.canvas)
                if (pendingFill !== request) return@launch
                pendingFill = null
                val background = result?.let { PhotoBackground(color = it.color, backdrop = it.backdrop) }
                when (request.applyTo(compositionStore, activePage(), background)) {
                    PendingSmartFill.Outcome.Stage -> stageCurrentDraft()
                    PendingSmartFill.Outcome.Failed -> showBanner(
                        if (request.stageRequested) "智能填充失败，未加入待渲染" else "无法读取画布上的照片"
                    )
                    PendingSmartFill.Outcome.Changed -> if (request.stageRequested) showBanner("画布已更改，未加入待渲染")
                    PendingSmartFill.Outcome.Applied -> Unit
                }
            } finally {
                if (pendingFill == null || pendingFill === request) {
                    pendingFill = null
                    _uiState.update { it.copy(isComputingSoftBg = false, stagingAfterFill = false) }
                }
            }
        }
    }

    fun alignSelectedFreePhotos(alignment: PhotoAlignment) {
        val snap = compositionStore.current
        val page = activePage(snap)
        if (page.template != PageTemplate.Free) return
        val placements = page.placements(snap.canvas, snap.arrangement, assetLibrary.current.assetSizes)
        val selectedIds = _uiState.value.selectedSlotIds
        val targetPlacements = if (selectedIds.size >= (if (alignment.distributes) 3 else 2)) {
            placements.filter { it.id in selectedIds }
        } else {
            placements.filter { it.image != null }
        }
        val frames = alignment.frames(targetPlacements, snap.canvas) ?: return
        compositionStore.applyFrames(frames, page.id, alignment.title)
    }

    fun setUsageFilter(filter: LibraryUsageFilter) {
        _uiState.update { it.copy(usageFilter = filter) }
    }

    fun toggleLibraryPane() {
        _uiState.update { it.copy(showLibraryPane = !it.showLibraryPane) }
    }

    fun toggleInspectorPane() {
        _uiState.update { it.copy(showInspectorPane = !it.showInspectorPane) }
    }

    fun setPortraitTab(tab: StudioPaneTab) {
        _uiState.update { it.copy(portraitTab = tab) }
    }

    fun setCompactTab(tab: StudioPaneTab) {
        _uiState.update { it.copy(compactTab = tab) }
    }

    fun setShowBatchReview(show: Boolean) {
        _uiState.update { it.copy(showBatchReview = show) }
    }

    fun openExportDialog(scope: ExportScope) {
        _uiState.update { it.copy(exportDialogScope = scope) }
    }

    fun closeExportDialog() {
        _uiState.update { it.copy(exportDialogScope = null) }
    }

    fun prepareSafExport(scope: ExportScope) {
        pendingSafExportScope = scope
        _uiState.update { it.copy(exportDialogScope = null) }
    }

    fun setShowColorPicker(show: Boolean) {
        _uiState.update { it.copy(showColorPicker = show) }
    }

    fun setShowSavePresetDialog(show: Boolean) {
        _uiState.update { it.copy(showSavePresetDialog = show) }
    }

    fun setShowSaveTemplateDialog(show: Boolean) {
        _uiState.update { it.copy(showSaveTemplateDialog = show) }
    }

    /** The active page as shared-layout text (LAYOUT_FORMAT.md) for the clipboard. */
    fun currentLayoutText(): String {
        val snapshot = compositionStore.current
        val document = LayoutExchange.document(
            page = activePage(snapshot),
            snapshot = snapshot,
            assetSizes = assetLibrary.current.assetSizes,
            name = "我的版式",
        )
        return LayoutExchange.encode(document)
    }

    /** Parses pasted layout text and opens the import preview, or explains why it cannot be used. */
    fun importLayout(text: String?) {
        if (text.isNullOrBlank()) {
            showBanner("剪贴板里没有文字。请先复制版式文字。")
            return
        }
        try {
            val imported = LayoutExchange.decode(text)
            _uiState.update { it.copy(layoutImport = imported) }
        } catch (error: LayoutExchange.ImportException) {
            showBanner(error.message ?: "无法读取版式")
        }
    }

    fun dismissLayoutImport() {
        _uiState.update { it.copy(layoutImport = null) }
    }

    fun saveImportedLayout(name: String, apply: Boolean) {
        val imported = _uiState.value.layoutImport ?: return
        _uiState.update { it.copy(layoutImport = null) }
        val saved = presetLibrary.saveImportedTemplate(imported.document, name) ?: return
        if (apply && compositionStore.applyPageTemplate(saved.definition, activePage().id, saved.canvas)) {
            showBanner("已应用版式「${saved.name}」")
        } else {
            showBanner("已存为版式模板「${saved.name}」")
        }
    }

    fun openStorageAndCacheDialog() {
        assetLibrary.refreshAllFilesAccessStatus()
        _uiState.update { it.copy(showStorageAndCacheDialog = true) }
        scope.launch { cacheManager.refreshUsage() }
    }

    fun closeStorageAndCacheDialog() {
        _uiState.update { it.copy(showStorageAndCacheDialog = false) }
    }

    fun clearAllCaches() {
        scope.launch {
            cacheManager.clearAllCaches()
            appUpdateManager.onDiskCacheCleared()
            showBanner("已清理图像与磁盘缓存")
        }
    }

    fun dismissPairReason() {
        _uiState.update { it.copy(pairReason = null) }
    }

    fun startExport(destination: ExportDestination, scope: ExportScope) {
        _uiState.update { it.copy(exportDialogScope = null) }
        val snap = compositionStore.current
        when (scope) {
            ExportScope.StagedBatch -> exportSession.startBatch(
                snapshot = snap,
                assetSizes = assetLibrary.current.assetSizes,
                destination = destination,
            )
            ExportScope.CurrentPage -> exportSession.startCurrentPage(
                snapshot = snap,
                page = activePage(snap),
                assetSizes = assetLibrary.current.assetSizes,
                destination = destination,
            )
        }
    }

    fun startPendingSafExport(destination: ExportDestination) {
        startExport(destination = destination, scope = pendingSafExportScope)
    }

    fun saveProjectToUri(uri: Uri) {
        scope.launch {
            val result = projectDocument.saveToUri(
                uri = uri,
                snapshot = compositionStore.current,
                safRootTreeUri = assetLibrary.current.rootTreeUriString,
            )
            showBanner(if (result.isSuccess) "工程已保存" else "保存失败：${result.exceptionOrNull()?.message}")
        }
    }

    fun loadProjectFromUri(uri: Uri) {
        scope.launch {
            val result = projectDocument.loadFromUri(uri)
            result.onSuccess { doc ->
                photoDrag.cancel()
                compositionStore.installProject(doc.snapshot)
                doc.safRootTreeUri?.let { treeStr ->
                    runCatching { Uri.parse(treeStr) }.getOrNull()?.let { treeUri ->
                        assetLibrary.openSafTree(treeUri, takePermission = false)
                    }
                }
                selectPage(null)
                showBanner("已恢复工程（待渲染 ${doc.snapshot.stagedPages.size} 张）")
            }.onFailure { err ->
                showBanner("打开工程失败：${err.message}")
            }
        }
    }

    fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(bannerMessage = message) }
        bannerJob = scope.launch {
            delay(2800)
            _uiState.update { state ->
                if (state.bannerMessage == message) state.copy(bannerMessage = null) else state
            }
        }
    }

    private fun reconcileSelection(snap: CompositionSnapshot) {
        _uiState.update { state ->
            val validPage = if (state.selectedPageId != null && snap.page(state.selectedPageId) != null) {
                snap.page(state.selectedPageId)!!
            } else {
                snap.draft
            }
            val validSlotIds = validPage.slots.mapTo(HashSet()) { it.id }
            val nextSelected = state.selectedSlotIds.filter { it in validSlotIds }.toSet()
                .ifEmpty { validPage.slots.firstOrNull()?.id?.let(::setOf) ?: emptySet() }
            val nextPrimary = state.primarySlotId?.takeIf { it in validSlotIds }
                ?: nextSelected.firstOrNull()
            val nextKept = state.keptSlotId?.takeIf { id ->
                validPage.slots.any { it.id == id && it.assetId != null }
            }
            state.copy(
                selectedPageId = if (validPage.id == snap.draft.id) null else validPage.id,
                primarySlotId = nextPrimary,
                selectedSlotIds = nextSelected,
                keptSlotId = nextKept,
                multiSelectMode = if (validPage.template == PageTemplate.Free) state.multiSelectMode else false,
            )
        }
    }
}
