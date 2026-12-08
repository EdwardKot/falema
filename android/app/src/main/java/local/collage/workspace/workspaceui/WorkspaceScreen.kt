package local.collage.workspace.workspaceui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import local.collage.workspace.R
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.export.ExportDestination
import local.collage.workspace.export.ExportScope
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.FreePhotoResize
import local.collage.workspace.layout.RectD
import java.io.File

/**
 * Adaptive Android 17 tablet studio screen powered by WindowSizeClass:
 * - Expanded (>= 840 dp, Honor tablet landscape 1200 dp): 3-pane studio with resizable dividers
 * - Medium (600..839 dp, Honor tablet portrait 768 dp): Generous top Canvas + tabbed bottom studio dock
 * - Compact (< 600 dp, narrow split-screen): Single-pane switcher preserving 100% state
 */
@Composable
fun WorkspaceScreen(
    controller: WorkspaceController,
    imageCache: PreviewImageCache,
    onRequestAllFilesAccess: () -> Unit,
    onPickSystemGallery: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPickSafExportFolder: () -> Unit,
    onSaveProject: () -> Unit,
    onOpenProject: () -> Unit,
    onInstallUpdateApk: (File) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot by controller.compositionStore.snapshot.collectAsStateWithLifecycle()
    val usage by controller.compositionStore.stagedUsage.collectAsStateWithLifecycle()
    val undoState by controller.compositionStore.undoState.collectAsStateWithLifecycle()
    val libraryState by controller.assetLibrary.state.collectAsStateWithLifecycle()
    val customPresets by controller.presetLibrary.customPresets.collectAsStateWithLifecycle()
    val savedTemplates by controller.presetLibrary.pageTemplates.collectAsStateWithLifecycle()
    val exportState by controller.exportSession.state.collectAsStateWithLifecycle()
    val blockingIssue by controller.blockingIssue.collectAsStateWithLifecycle()
    val cacheUsage by controller.cacheManager.usage.collectAsStateWithLifecycle()
    val updateState by controller.appUpdateManager.state.collectAsStateWithLifecycle()
    val uiState by controller.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val isExpanded = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    val isMedium = !isExpanded && windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

    val activePage = remember(snapshot, uiState.selectedPageId) {
        controller.activePage(snapshot)
    }
    val isDraft = activePage.id == snapshot.draft.id

    var sidebarWidthDp by rememberSaveable { mutableFloatStateOf(WorkspaceTokens.SidebarWidthDefault.value) }
    var inspectorWidthDp by rememberSaveable { mutableFloatStateOf(WorkspaceTokens.InspectorWidthDefault.value) }
    var inspectorHeightRatio by rememberSaveable { mutableFloatStateOf(0.73f) }

    val handleFreeStepZoom: (String, Double) -> Unit = { slotId, factor ->
        val placements = activePage.placements(snapshot.canvas, snapshot.arrangement, libraryState.assetSizes)
        val pl = placements.firstOrNull { it.id == slotId }
        if (pl != null) {
            val base = pl.image ?: pl.slot
            val bounds = RectD(0.0, 0.0, snapshot.canvas.width.toDouble(), snapshot.canvas.height.toDouble())
            val scaled = FreePhotoResize.scaleCentered(base, factor, bounds)
            controller.compositionStore.setFreeFrame(
                frame = FreePhotoFrame.fromRect(scaled, snapshot.canvas),
                pageId = activePage.id,
                slotId = slotId,
            )
        }
    }

    val gridColumns = when {
        isExpanded -> 2
        isMedium -> 4
        else -> 3
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val mod = event.isCtrlPressed || event.isMetaPressed
                when {
                    event.key == Key.Escape && uiState.pickingColor -> {
                        controller.exitEyedropper()
                        true
                    }
                    event.key == Key.Escape && controller.photoDrag.source != null -> {
                        controller.photoDrag.cancel()
                        true
                    }
                    mod && event.key == Key.Z && event.isShiftPressed -> {
                        controller.compositionStore.redo()
                        true
                    }
                    mod && event.key == Key.Z -> {
                        controller.compositionStore.undo()
                        true
                    }
                    mod && event.key == Key.Y -> {
                        controller.compositionStore.redo()
                        true
                    }
                    !mod && event.key == Key.DirectionRight -> {
                        controller.stepLibraryAssetSelection(1)
                        true
                    }
                    !mod && event.key == Key.DirectionLeft -> {
                        controller.stepLibraryAssetSelection(-1)
                        true
                    }
                    !mod && event.key == Key.DirectionDown -> {
                        controller.stepLibraryAssetSelection(gridColumns)
                        true
                    }
                    !mod && event.key == Key.DirectionUp -> {
                        controller.stepLibraryAssetSelection(-gridColumns)
                        true
                    }
                    !mod && (event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                        controller.placeSelectedLibraryAsset()
                    }
                    else -> false
                }
            },
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Slim studio top bar
                StudioTopBar(
                    snapshot = snapshot,
                    isExpanded = isExpanded,
                    showLibrary = uiState.showLibraryPane,
                    showInspector = uiState.showInspectorPane,
                    canUndo = undoState.canUndo,
                    canRedo = undoState.canRedo,
                    canExportCurrentPage = activePage.isComplete && !exportState.isRunning,
                    isExportingCurrentPage = exportState.scope == ExportScope.CurrentPage && exportState.isRunning,
                    isCurrentPageExportCompleted = exportState.isCurrentPageCompletedFor(snapshot, activePage.id),
                    onToggleLibrary = controller::toggleLibraryPane,
                    onToggleInspector = controller::toggleInspectorPane,
                    onPickSystemGallery = onPickSystemGallery,
                    onPickSafFolder = onPickSafFolder,
                    onOpenStorageAndCache = controller::openStorageAndCacheDialog,
                    onUndo = { controller.compositionStore.undo() },
                    onRedo = { controller.compositionStore.redo() },
                    onSaveProject = onSaveProject,
                    onOpenProject = onOpenProject,
                    onExportCurrentPage = {
                        if (exportState.isCurrentPageCompletedFor(snapshot, activePage.id)) {
                            controller.exportSession.dismissStatus()
                        } else {
                            controller.openExportDialog(ExportScope.CurrentPage)
                        }
                    },
                )
                HorizontalDivider(
                    thickness = WorkspaceTokens.Hairline,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                val libraryContent: @Composable (Int, Modifier) -> Unit = { cols, mod ->
                    LibraryPane(
                        libraryState = libraryState,
                        usage = usage,
                        usageFilter = uiState.usageFilter,
                        selectedAssetId = uiState.selectedAssetId,
                        canvasPageId = activePage.id,
                        dragSession = controller.photoDrag,
                        dragDirection = when {
                            uiState.pickingColor -> null
                            isExpanded -> PhotoDragDirection.TowardCanvas
                            isMedium -> PhotoDragDirection.UpAfterLift
                            else -> null
                        },
                        imageCache = imageCache,
                        columns = cols,
                        onRequestAllFilesAccess = onRequestAllFilesAccess,
                        onOpenSafFolder = onPickSafFolder,
                        onImportSystemGallery = onPickSystemGallery,
                        onClearSystemGallery = controller.assetLibrary::clearSystemGalleryImports,
                        onRefreshFolder = controller.assetLibrary::refreshCurrentFolder,
                        onSelectFolder = controller.assetLibrary::selectFolder,
                        onSelectUsageFilter = controller::setUsageFilter,
                        onTapAsset = controller::placeAssetFromLibrary,
                        onJumpToStagedPage = { pageId ->
                            controller.selectPage(pageId)
                            if (!isExpanded && !isMedium) {
                                controller.setCompactTab(StudioPaneTab.Canvas)
                            }
                        },
                        modifier = mod,
                    )
                }

                val canvasContent: @Composable (Modifier) -> Unit = { mod ->
                    CanvasStagePane(
                        snapshot = snapshot,
                        page = activePage,
                        isDraft = isDraft,
                        assetSizes = libraryState.assetSizes,
                        uiState = uiState,
                        dragSession = controller.photoDrag,
                        imageCache = imageCache,
                        canRandomize = libraryState.visibleAssets.size >= activePage.slots.size,
                        canSmartPair = activePage.slots.size >= 2 && libraryState.visibleAssets.size >= 2,
                        onSelectSlot = controller::selectSlot,
                        onRemoveSlotPhoto = controller::removePhotoFromSlot,
                        onClearPage = controller::clearActivePage,
                        onAccessibleSwap = controller::swapPhotos,
                        onSampleColor = controller::sampleColorAt,
                        onExitEyedropper = controller::exitEyedropper,
                        onBeginFreeTransform = {
                            controller.compositionStore.beginAdjustment(CompositionStore.AdjustmentKind.FreeTransform)
                        },
                        onUpdateFreeFrame = { slotId, frame ->
                            controller.compositionStore.setFreeFrame(frame, activePage.id, slotId)
                        },
                        onEndFreeTransform = {
                            controller.compositionStore.endAdjustment(CompositionStore.AdjustmentKind.FreeTransform)
                        },
                        onRandomize = controller::randomizeActivePage,
                        onSmartPair = controller::runOrCancelSmartPairing,
                        onToggleKeep = controller::toggleKeepSelectedSlot,
                        onStageOrNewDraft = controller::stageCurrentDraft,
                        onDismissPairReason = controller::dismissPairReason,
                        modifier = mod,
                    )
                }

                val inspectorContent: @Composable (Modifier) -> Unit = { mod ->
                    InspectorPane(
                        snapshot = snapshot,
                        page = activePage,
                        assetSizes = libraryState.assetSizes,
                        uiState = uiState,
                        customPresets = customPresets,
                        savedTemplates = savedTemplates,
                        onSelectPreset = controller.compositionStore::selectPreset,
                        onSetCanvasWidth = controller.compositionStore::setCanvasWidth,
                        onSetCanvasHeight = controller.compositionStore::setCanvasHeight,
                        onOpenSavePreset = { controller.setShowSavePresetDialog(true) },
                        onApplyCustomPreset = { preset ->
                            controller.compositionStore.applyCustomPreset(
                                canvas = preset.canvas,
                                arrangement = preset.arrangement,
                                background = preset.background,
                                material = preset.material,
                                paperStrength = preset.paperStrength,
                            )
                        },
                        onDeleteCustomPreset = controller.presetLibrary::removeCustomPreset,
                        onSelectTemplate = { tmpl ->
                            if (!controller.compositionStore.setTemplate(tmpl, activePage.id)) {
                                controller.showBanner("当前照片数量超过该版式上限")
                            }
                        },
                        onAddSlot = {
                            controller.compositionStore.addSlot(activePage.id)?.let(controller::selectSlot)
                        },
                        onRemoveSelectedSlot = {
                            uiState.primarySlotId?.let { controller.compositionStore.removeSlot(it, activePage.id) }
                        },
                        onOpenSaveTemplate = { controller.setShowSaveTemplateDialog(true) },
                        onCopyLayout = {
                            context.getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText("版式", controller.currentLayoutText()))
                            controller.showBanner("已复制当前版式，可粘贴给他人或 AI 工具")
                        },
                        onImportLayout = {
                            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            controller.importLayout(text)
                        },
                        onApplySavedTemplate = { saved ->
                            if (!controller.compositionStore.applyPageTemplate(saved.definition, activePage.id, saved.canvas)) {
                                controller.showBanner("当前照片数量超过该模板槽位数")
                            }
                        },
                        onDeleteSavedTemplate = controller.presetLibrary::removePageTemplate,
                        onFitCanvasToPhoto = controller.compositionStore::fitCanvasToPhoto,
                        onFreeStepZoom = handleFreeStepZoom,
                        onFreeMoveLayer = { slotId, toFront ->
                            controller.compositionStore.moveLayer(slotId, activePage.id, toFront)
                        },
                        onToggleMultiSelect = controller::toggleMultiSelectMode,
                        onAlignFreePhotos = controller::alignSelectedFreePhotos,
                        onBeginAdjustment = controller.compositionStore::beginAdjustment,
                        onSetSpacing = controller.compositionStore::setSpacing,
                        onEndAdjustment = controller.compositionStore::endAdjustment,
                        onSetBackground = controller::setBaseBackground,
                        onOpenColorPicker = { controller.setShowColorPicker(true) },
                        onGenerateSoftBackground = controller::generateSoftBackground,
                        onToggleEyedropper = controller::toggleEyedropper,
                        onSetMaterial = controller.compositionStore::setMaterial,
                        onSetTextureStrength = controller.compositionStore::setTextureStrength,
                        onSetPreserveHdr = controller.compositionStore::setPreserveHdr,
                        modifier = mod,
                    )
                }

                val stagingContent: @Composable (Boolean, Modifier) -> Unit = { compactEmpty, mod ->
                    StagingPane(
                        snapshot = snapshot,
                        assetSizes = libraryState.assetSizes,
                        selectedPageId = uiState.selectedPageId,
                        dragSession = controller.photoDrag,
                        blockingIssue = blockingIssue,
                        exportState = exportState,
                        imageCache = imageCache,
                        compactEmpty = compactEmpty,
                        onSelectPage = { pageId ->
                            controller.selectPage(pageId)
                            if (!isExpanded && !isMedium) {
                                controller.setCompactTab(StudioPaneTab.Canvas)
                            }
                        },
                        onMovePage = controller.compositionStore::moveStagedPage,
                        onDeletePage = controller.compositionStore::deleteStagedPage,
                        onClearStaging = controller.compositionStore::clearStaging,
                        onOpenBatchReview = { controller.setShowBatchReview(true) },
                        onOpenExportDialog = { controller.openExportDialog(ExportScope.StagedBatch) },
                        onCancelExport = controller.exportSession::cancel,
                        onRetryExport = controller.exportSession::retryFailed,
                        onDismissExportStatus = controller.exportSession::dismissStatus,
                        modifier = mod,
                    )
                }

                when {
                    isExpanded -> {
                        val density = LocalDensity.current
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            AnimatedVisibility(visible = uiState.showLibraryPane) {
                                Row(modifier = Modifier.fillMaxHeight()) {
                                    libraryContent(
                                        2,
                                        Modifier
                                            .width(sidebarWidthDp.dp)
                                            .fillMaxHeight(),
                                    )
                                    HorizontalPaneDivider(
                                        onDragDeltaDp = { delta ->
                                            sidebarWidthDp = (sidebarWidthDp + delta).coerceIn(
                                                WorkspaceTokens.SidebarWidthMin.value,
                                                WorkspaceTokens.SidebarWidthMax.value,
                                            )
                                        },
                                        onDoubleTapReset = {
                                            sidebarWidthDp = WorkspaceTokens.SidebarWidthDefault.value
                                        },
                                        density = density,
                                    )
                                }
                            }

                            canvasContent(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )

                            AnimatedVisibility(visible = uiState.showInspectorPane) {
                                Row(modifier = Modifier.fillMaxHeight()) {
                                    HorizontalPaneDivider(
                                        onDragDeltaDp = { delta ->
                                            inspectorWidthDp = (inspectorWidthDp - delta).coerceIn(
                                                WorkspaceTokens.InspectorWidthMin.value,
                                                WorkspaceTokens.InspectorWidthMax.value,
                                            )
                                        },
                                        onDoubleTapReset = {
                                            inspectorWidthDp = WorkspaceTokens.InspectorWidthDefault.value
                                        },
                                        density = density,
                                    )
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .width(inspectorWidthDp.dp)
                                            .fillMaxHeight(),
                                    ) {
                                        val totalH = maxHeight.value.coerceAtLeast(320f)
                                        val compactEmptyStaging = snapshot.stagedPages.isEmpty() &&
                                            !(exportState.scope == ExportScope.StagedBatch &&
                                                (exportState.isRunning || exportState.statusMessage != null))
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            if (compactEmptyStaging) {
                                                // Ironclad UX rule: when Staging has 0 pages, keep it compact so all 5 Inspector sections never get clipped
                                                inspectorContent(
                                                    Modifier
                                                        .weight(1f)
                                                        .fillMaxWidth(),
                                                )
                                                HorizontalDivider(
                                                    thickness = WorkspaceTokens.Hairline,
                                                    color = MaterialTheme.colorScheme.outlineVariant,
                                                )
                                                stagingContent(
                                                    true,
                                                    Modifier.fillMaxWidth(),
                                                )
                                            } else {
                                                inspectorContent(
                                                    Modifier
                                                        .weight(inspectorHeightRatio.coerceIn(0.32f, 0.80f))
                                                        .fillMaxWidth(),
                                                )
                                                VerticalPaneDivider(
                                                    onDragDeltaDp = { deltaDp ->
                                                        inspectorHeightRatio =
                                                            (inspectorHeightRatio + deltaDp / totalH).coerceIn(0.32f, 0.80f)
                                                    },
                                                    onDoubleTapReset = { inspectorHeightRatio = 0.73f },
                                                    density = density,
                                                )
                                                stagingContent(
                                                    false,
                                                    Modifier
                                                        .weight((1f - inspectorHeightRatio).coerceIn(0.20f, 0.68f))
                                                        .fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    isMedium -> {
                        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            canvasContent(
                                Modifier
                                    .weight(0.56f)
                                    .fillMaxWidth(),
                            )
                            HorizontalDivider(
                                thickness = WorkspaceTokens.Hairline,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(
                                    StudioPaneTab.Library to "素材库 (${libraryState.visibleAssets.size})",
                                    StudioPaneTab.Inspector to "参数",
                                    StudioPaneTab.Staging to "待渲染 (${snapshot.stagedPages.size})",
                                ).forEach { (tab, label) ->
                                    val selected = uiState.portraitTab == tab
                                    Surface(
                                        shape = RoundedCornerShape(WorkspaceTokens.PillRadius),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(WorkspaceTokens.PillRadius))
                                            .clickable { controller.setPortraitTab(tab) },
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(
                                thickness = WorkspaceTokens.Hairline,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            Box(
                                modifier = Modifier
                                    .weight(0.44f)
                                    .fillMaxWidth(),
                            ) {
                                when (uiState.portraitTab) {
                                    StudioPaneTab.Library -> libraryContent(4, Modifier.fillMaxSize())
                                    StudioPaneTab.Inspector -> inspectorContent(Modifier.fillMaxSize())
                                    StudioPaneTab.Staging -> stagingContent(false, Modifier.fillMaxSize())
                                    StudioPaneTab.Canvas -> libraryContent(4, Modifier.fillMaxSize())
                                }
                            }
                        }
                    }

                    else -> {
                        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                when (uiState.compactTab) {
                                    StudioPaneTab.Canvas -> canvasContent(Modifier.fillMaxSize())
                                    StudioPaneTab.Library -> libraryContent(3, Modifier.fillMaxSize())
                                    StudioPaneTab.Inspector -> inspectorContent(Modifier.fillMaxSize())
                                    StudioPaneTab.Staging -> stagingContent(false, Modifier.fillMaxSize())
                                }
                            }
                            NavigationBar(tonalElevation = 2.dp) {
                                NavigationBarItem(
                                    selected = uiState.compactTab == StudioPaneTab.Canvas,
                                    onClick = { controller.setCompactTab(StudioPaneTab.Canvas) },
                                    icon = { Icon(WorkspaceIcons.LayoutStacked, null, Modifier.size(20.dp)) },
                                    label = { Text("画布") },
                                )
                                NavigationBarItem(
                                    selected = uiState.compactTab == StudioPaneTab.Library,
                                    onClick = { controller.setCompactTab(StudioPaneTab.Library) },
                                    icon = { Icon(WorkspaceIcons.PhotoGallery, null, Modifier.size(20.dp)) },
                                    label = { Text("素材") },
                                )
                                NavigationBarItem(
                                    selected = uiState.compactTab == StudioPaneTab.Inspector,
                                    onClick = { controller.setCompactTab(StudioPaneTab.Inspector) },
                                    icon = { Icon(WorkspaceIcons.Sliders, null, Modifier.size(20.dp)) },
                                    label = { Text("参数") },
                                )
                                NavigationBarItem(
                                    selected = uiState.compactTab == StudioPaneTab.Staging,
                                    onClick = { controller.setCompactTab(StudioPaneTab.Staging) },
                                    icon = { Icon(WorkspaceIcons.Export, null, Modifier.size(20.dp)) },
                                    label = { Text("待渲染(${snapshot.stagedPages.size})") },
                                )
                            }
                        }
                    }
                }
            }

            PhotoDragPreview(controller.photoDrag, imageCache)
        }
    }

    // Dialogs & Overlays
    if (uiState.showBatchReview) {
        BatchReviewDialog(
            snapshot = snapshot,
            assetSizes = libraryState.assetSizes,
            selectedPageId = uiState.selectedPageId,
            imageCache = imageCache,
            onSelectPage = { pageId ->
                controller.setShowBatchReview(false)
                controller.selectPage(pageId)
            },
            onDismiss = { controller.setShowBatchReview(false) },
        )
    }

    val exportScope = uiState.exportDialogScope
    if (exportScope != null) {
        ExportDestinationDialog(
            snapshot = snapshot,
            scope = exportScope,
            onExportToGallery = {
                controller.startExport(
                    destination = ExportDestination.SystemGallery,
                    scope = exportScope,
                )
            },
            onChooseSafFolder = {
                controller.prepareSafExport(exportScope)
                onPickSafExportFolder()
            },
            onDismiss = controller::closeExportDialog,
        )
    }

    if (uiState.showStorageAndCacheDialog) {
        StorageAndCacheDialog(
            currentVersion = controller.appUpdateManager.currentVersion,
            updateState = updateState,
            hasAllFilesAccess = libraryState.hasAllFilesAccess,
            cacheUsage = cacheUsage,
            onCheckUpdates = controller.appUpdateManager::checkForUpdates,
            onDownloadUpdate = controller.appUpdateManager::downloadUpdate,
            onCancelUpdate = controller.appUpdateManager::cancelActiveTask,
            onInstallUpdateApk = onInstallUpdateApk,
            onOpenExternalUrl = onOpenExternalUrl,
            onRequestAllFilesAccess = {
                controller.closeStorageAndCacheDialog()
                onRequestAllFilesAccess()
            },
            onRescanLocalFolders = {
                controller.assetLibrary.scanDirectLocalPhotoFolders(autoSelectIfEmpty = false)
                controller.showBanner("正在重新扫描本机相册目录…")
            },
            onClearCaches = controller::clearAllCaches,
            onDismiss = controller::closeStorageAndCacheDialog,
        )
    }

    if (uiState.showColorPicker) {
        CustomColorPickerDialog(
            initial = snapshot.backgroundFor(activePage),
            onApply = { color ->
                controller.setBaseBackground(color)
                controller.setShowColorPicker(false)
            },
            onDismiss = { controller.setShowColorPicker(false) },
        )
    }

    if (uiState.showSavePresetDialog) {
        NameInputDialog(
            title = "保存自定义预设",
            placeholder = "例如：胶片 4:5 暖纸",
            onConfirm = { name ->
                controller.presetLibrary.saveCustomPreset(name, snapshot)
                controller.setShowSavePresetDialog(false)
                controller.showBanner("已保存预设「$name」")
            },
            onDismiss = { controller.setShowSavePresetDialog(false) },
        )
    }

    uiState.layoutImport?.let { imported ->
        LayoutImportDialog(
            imported = imported,
            placedPhotos = activePage.slots.count { it.assetId != null },
            onSave = controller::saveImportedLayout,
            onDismiss = controller::dismissLayoutImport,
        )
    }

    if (uiState.showSaveTemplateDialog) {
        NameInputDialog(
            title = "保存版式模板",
            placeholder = "例如：三图错落拼贴",
            onConfirm = { name ->
                val ok = controller.presetLibrary.savePageTemplate(name, activePage, snapshot)
                controller.setShowSaveTemplateDialog(false)
                if (ok) controller.showBanner("已保存版式模板「$name」")
            },
            onDismiss = { controller.setShowSaveTemplateDialog(false) },
        )
    }
}

@Composable
private fun StudioTopBar(
    snapshot: CompositionSnapshot,
    isExpanded: Boolean,
    showLibrary: Boolean,
    showInspector: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    canExportCurrentPage: Boolean,
    isExportingCurrentPage: Boolean,
    isCurrentPageExportCompleted: Boolean,
    onToggleLibrary: () -> Unit,
    onToggleInspector: () -> Unit,
    onPickSystemGallery: () -> Unit,
    onPickSafFolder: () -> Unit,
    onOpenStorageAndCache: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveProject: () -> Unit,
    onOpenProject: () -> Unit,
    onExportCurrentPage: () -> Unit,
) {
    var projectMenuOpen by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .height(WorkspaceTokens.TopBarHeight),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
        ) {
            Row(
                modifier = Modifier.align(Alignment.CenterStart),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isExpanded) {
                    IconButton(onClick = onToggleLibrary, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = WorkspaceIcons.SidebarLeft,
                            contentDescription = if (showLibrary) "收起素材栏" else "展开素材栏",
                            tint = if (showLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onPickSystemGallery,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(WorkspaceIcons.PhotoGallery, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("系统图库", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onPickSafFolder,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(WorkspaceIcons.Folder, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("文件夹", style = MaterialTheme.typography.labelMedium)
                }

                Box {
                    IconButton(onClick = { projectMenuOpen = true }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = WorkspaceIcons.Save,
                            contentDescription = "工程文件",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = projectMenuOpen,
                        onDismissRequest = { projectMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("保存工程 (.flmproject)…") },
                            onClick = {
                                projectMenuOpen = false
                                onSaveProject()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("打开工程…") },
                            onClick = {
                                projectMenuOpen = false
                                onOpenProject()
                            },
                        )
                    }
                }
            }

            // Dead-center display name (from strings.xml) + canvas spec subtitle
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = "${snapshot.preset.title} ${snapshot.preset.ratioLabel} · ${snapshot.canvas.width}×${snapshot.canvas.height}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Undo,
                        contentDescription = "撤销",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Redo,
                        contentDescription = "重做",
                        modifier = Modifier.size(18.dp),
                    )
                }

                FilledTonalButton(
                    onClick = onExportCurrentPage,
                    enabled = canExportCurrentPage || isCurrentPageExportCompleted,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        imageVector = if (isCurrentPageExportCompleted) WorkspaceIcons.Check else WorkspaceIcons.Export,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = when {
                            isExportingCurrentPage -> "导出中…"
                            isCurrentPageExportCompleted -> "已导出当前"
                            else -> "导出当前"
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                IconButton(
                    onClick = onOpenStorageAndCache,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Settings,
                        contentDescription = "设置",
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (isExpanded) {
                    IconButton(onClick = onToggleInspector, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = WorkspaceIcons.SidebarRight,
                            contentDescription = if (showInspector) "收起参数栏" else "展开参数栏",
                            tint = if (showInspector) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalPaneDivider(
    onDragDeltaDp: (Float) -> Unit,
    onDoubleTapReset: () -> Unit,
    density: androidx.compose.ui.unit.Density,
) {
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTapReset() })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        onDragDeltaDp(with(density) { dragAmount.toDp().value })
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        VerticalDivider(
            thickness = if (dragging) 2.dp else WorkspaceTokens.Hairline,
            color = if (dragging) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        )
    }
}

@Composable
private fun VerticalPaneDivider(
    onDragDeltaDp: (Float) -> Unit,
    onDoubleTapReset: () -> Unit,
    density: androidx.compose.ui.unit.Density,
) {
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTapReset() })
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        onDragDeltaDp(with(density) { dragAmount.toDp().value })
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        HorizontalDivider(
            thickness = if (dragging) 2.dp else WorkspaceTokens.Hairline,
            color = if (dragging) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        )
        // Subtle pill grabber signaling vertical split resize (double-tap resets to default)
        Box(
            modifier = Modifier
                .width(30.dp)
                .height(3.5.dp)
                .clip(RoundedCornerShape(WorkspaceTokens.PillRadius))
                .background(
                    if (dragging) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                    },
                ),
        )
    }
}
