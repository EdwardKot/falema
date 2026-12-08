package local.collage.workspace.workspaceui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.SlotAddress
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.FreePhotoResize
import local.collage.workspace.layout.PageLayout
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import local.collage.workspace.layout.SnapGuides
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun CanvasStagePane(
    snapshot: CompositionSnapshot,
    page: CollagePage,
    isDraft: Boolean,
    assetSizes: Map<String, PixelSize>,
    uiState: WorkspaceUiState,
    dragSession: PhotoDragSession,
    imageCache: PreviewImageCache,
    canRandomize: Boolean,
    canSmartPair: Boolean,
    onSelectSlot: (String) -> Unit,
    onRemoveSlotPhoto: (SlotAddress, String) -> Boolean,
    onClearPage: () -> Unit,
    onAccessibleSwap: (SlotAddress, SlotAddress) -> Boolean,
    onSampleColor: (String, Double, Double) -> Unit,
    onExitEyedropper: () -> Unit,
    onBeginFreeTransform: () -> Unit,
    onUpdateFreeFrame: (String, FreePhotoFrame) -> Unit,
    onEndFreeTransform: () -> Unit,
    onRandomize: () -> Unit,
    onSmartPair: () -> Unit,
    onToggleKeep: () -> Unit,
    onHandOffToAgent: () -> Unit,
    onStageOrNewDraft: () -> Unit,
    onDismissPairReason: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val placements = remember(snapshot.canvas, snapshot.arrangement, page, assetSizes) {
        page.placements(snapshot.canvas, snapshot.arrangement, assetSizes)
    }

    var snapVertical by remember { mutableStateOf<Double?>(null) }
    var snapHorizontal by remember { mutableStateOf<Double?>(null) }

    Column(modifier = modifier) {
        // Center studio desk with floating physical paper canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val maxWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val maxHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val canvasW = snapshot.canvas.width.toFloat().coerceAtLeast(1f)
                val canvasH = snapshot.canvas.height.toFloat().coerceAtLeast(1f)
                val scale = min(maxWpx / canvasW, maxHpx / canvasH)
                val displayWpx = canvasW * scale
                val displayHpx = canvasH * scale
                val displayWdp = with(density) { displayWpx.toDp() }
                val displayHdp = with(density) { displayHpx.toDp() }

                val latestPlacements by rememberUpdatedState(placements)
                val latestCanvas by rememberUpdatedState(snapshot.canvas)
                val latestSelectSlot by rememberUpdatedState(onSelectSlot)
                val latestUpdateFreeFrame by rememberUpdatedState(onUpdateFreeFrame)
                val haptics = LocalHapticFeedback.current

                PaperCanvasSurface(
                    background = snapshot.background,
                    material = snapshot.material,
                    strength = snapshot.textureStrength,
                    elevation = 16.dp,
                    canvasScale = scale,
                    modifier = Modifier
                        .size(width = displayWdp, height = displayHdp)
                        .photoDragPaper(dragSession, page.id)
                        .let { baseMod ->
                            if (page.template == PageTemplate.Free && uiState.primarySlotId != null && !uiState.pickingColor) {
                                val targetSlotId = uiState.primarySlotId
                                baseMod.pointerInput(page.id, targetSlotId, scale) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        var startedPinch = false
                                        do {
                                            val event = awaitPointerEvent()
                                            val pressedCount = event.changes.count { it.pressed }
                                            if (pressedCount >= 2) {
                                                val zoom = event.calculateZoom()
                                                if (zoom != 1f) {
                                                    if (!startedPinch) {
                                                        startedPinch = true
                                                        onBeginFreeTransform()
                                                    }
                                                    val pl = latestPlacements.firstOrNull { it.id == targetSlotId }
                                                    if (pl != null) {
                                                        val currentRect = pl.image ?: pl.slot
                                                        val bounds = RectD(
                                                            0.0,
                                                            0.0,
                                                            latestCanvas.width.toDouble(),
                                                            latestCanvas.height.toDouble(),
                                                        )
                                                        val scaled = FreePhotoResize.scaleCentered(
                                                            photo = currentRect,
                                                            factor = zoom.toDouble(),
                                                            bounds = bounds,
                                                        )
                                                        onUpdateFreeFrame(
                                                            targetSlotId,
                                                            FreePhotoFrame.fromRect(scaled, latestCanvas),
                                                        )
                                                    }
                                                    event.changes.forEach { it.consume() }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                        if (startedPinch) {
                                            onEndFreeTransform()
                                        }
                                    }
                                }
                            } else {
                                baseMod
                            }
                        },
                ) {
                    val accentColor = MaterialTheme.colorScheme.primary
                    val isDarkPaper = snapshot.background.isDark
                    val guideStrokeColor = if (isDarkPaper) {
                        Color.White.copy(alpha = 0.34f)
                    } else {
                        Color.Black.copy(alpha = 0.24f)
                    }
                    val guideFillColor = if (isDarkPaper) {
                        Color.White.copy(alpha = 0.06f)
                    } else {
                        Color.Black.copy(alpha = 0.045f)
                    }

                    // Render slots in z-order
                    page.slots.zip(placements).forEachIndexed { index, (slot, placement) ->
                        val isSelected = slot.id in uiState.selectedSlotIds
                        val address = SlotAddress(page.id, slot.id)
                        val isDragSource = dragSession.source?.slot == address
                        val dimSource = isDragSource && dragSession.showsLiftedPhoto
                        val isDropTarget = dragSession.hovered?.let { it.canvas && it.address == address } == true
                        val isKept = uiState.keptSlotId == slot.id
                        val hasPhoto = slot.assetId != null
                        val activeRect = if (hasPhoto && placement.image != null) placement.image else placement.guide

                        var movePreview by remember(address) { mutableStateOf(Offset.Zero) }
                        val leftPx = (activeRect.minX * scale).toFloat()
                        val topPx = (activeRect.minY * scale).toFloat()
                        val widthPx = (activeRect.width * scale).toFloat().coerceAtLeast(1f)
                        val heightPx = (activeRect.height * scale).toFloat().coerceAtLeast(1f)
                        val widthDp = with(density) { widthPx.toDp() }
                        val heightDp = with(density) { heightPx.toDp() }

                        var coordinates by remember(address) { mutableStateOf<LayoutCoordinates?>(null) }
                        val canDrag = hasPhoto && !uiState.pickingColor
                        val free = page.template == PageTemplate.Free

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset((leftPx + movePreview.x).roundToInt(), (topPx + movePreview.y).roundToInt())
                                }
                                .size(width = widthDp, height = heightDp)
                                .photoDropTarget(dragSession, address, index, canvas = true)
                                .onGloballyPositioned { coordinates = it }
                                .alpha(if (dimSource) 0.42f else 1f)
                                .semantics {
                                    if (!uiState.pickingColor) {
                                        onClick("选择照片位") { onSelectSlot(slot.id); true }
                                        val photoId = slot.assetId
                                        if (photoId != null) {
                                            customActions = listOf(
                                                CustomAccessibilityAction("移出照片") { onRemoveSlotPhoto(address, photoId) },
                                            ) + page.slots.mapIndexedNotNull { targetIndex, target ->
                                                if (target.id == slot.id) null else CustomAccessibilityAction(
                                                    label = "与照片位 ${targetIndex + 1} 交换",
                                                    action = { onAccessibleSwap(address, SlotAddress(page.id, target.id)) },
                                                )
                                            }
                                        }
                                    }
                                }
                                .pointerInput(slot.id, page.id, uiState.pickingColor, slot.assetId) {
                                    detectTapGestures { offset ->
                                        if (uiState.pickingColor && slot.assetId != null) {
                                            val nx = (offset.x / widthPx).toDouble().coerceIn(0.0, 1.0)
                                            val ny = (offset.y / heightPx).toDouble().coerceIn(0.0, 1.0)
                                            onSampleColor(slot.assetId, nx, ny)
                                        } else {
                                            onSelectSlot(slot.id)
                                        }
                                    }
                                }
                                .then(
                                    if (!canDrag) Modifier else Modifier.pointerInput(address, slot.assetId, free, scale, dragSession) {
                                        awaitEachGesture {
                                            val start = awaitPhotoDragStart() ?: return@awaitEachGesture
                                            val assetId = slot.assetId
                                            val layout = coordinates?.takeIf(LayoutCoordinates::isAttached) ?: return@awaitEachGesture

                                            val moveOnPaper = free && !start.heldBeforeMotion
                                            val source = PhotoDragSource(
                                                assetId, widthPx / heightPx, page.id, address, movesOnCanvas = moveOnPaper,
                                            )
                                            val origin = layout.localToRoot(start.change.position)
                                            if (!dragSession.begin(source, origin)) return@awaitEachGesture
                                            try {
                                                if (moveOnPaper) {
                                                    val initial = latestPlacements.firstOrNull { it.id == slot.id }
                                                        ?: return@awaitEachGesture
                                                    val canvas = latestCanvas
                                                    val bounds = RectD(0.0, 0.0, canvas.width.toDouble(), canvas.height.toDouble())
                                                    val others = latestPlacements.filter { it.id != slot.id }.map { it.image ?: it.slot }
                                                    val tolerance = 10.0 / scale.toDouble().coerceAtLeast(0.05)
                                                    val anchor = origin - start.overSlop
                                                    var frame: FreePhotoFrame? = null
                                                    latestSelectSlot(slot.id)
                                                    val release = followPhotoDrag(start) { position, _ ->
                                                        val root = layout.localToRoot(position)
                                                        dragSession.move(source, root)
                                                        val snapped = SnapGuides.move(
                                                            frame = initial.slot,
                                                            photo = initial.image ?: initial.slot,
                                                            deltaX = (root.x - anchor.x) / scale.toDouble(),
                                                            deltaY = (root.y - anchor.y) / scale.toDouble(),
                                                            bounds = bounds,
                                                            others = others,
                                                            tolerance = tolerance,
                                                        )
                                                        movePreview = Offset(
                                                            ((snapped.frame.minX - initial.slot.minX) * scale).toFloat(),
                                                            ((snapped.frame.minY - initial.slot.minY) * scale).toFloat(),
                                                        )
                                                        snapVertical = snapped.vertical.takeUnless { dragSession.showsLiftedPhoto }
                                                        snapHorizontal = snapped.horizontal.takeUnless { dragSession.showsLiftedPhoto }
                                                        frame = FreePhotoFrame.fromRect(snapped.frame, canvas)
                                                    }
                                                    if (release != null && layout.isAttached) {
                                                        dragSession.finish(source, layout.localToRoot(release)) {
                                                            frame?.let { latestUpdateFreeFrame(slot.id, it) }
                                                        }
                                                    }
                                                } else {
                                                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                    val release = followPhotoDrag(start) { position, _ ->
                                                        dragSession.move(source, layout.localToRoot(position))
                                                    }
                                                    if (release != null && layout.isAttached) {
                                                        dragSession.finish(source, layout.localToRoot(release))
                                                    }
                                                }
                                            } finally {
                                                dragSession.cancel(source)
                                                movePreview = Offset.Zero
                                                snapVertical = null
                                                snapHorizontal = null
                                            }
                                        }
                                    },
                                ),
                        ) {
                            if (slot.assetId != null) {
                                AssetImage(
                                    assetId = slot.assetId,
                                    imageCache = imageCache,
                                    maxSidePx = PreviewImageCache.CANVAS_PREVIEW_MAX_PX,
                                    placeholderMaxSidePx = PreviewImageCache.THUMBNAIL_MAX_PX,
                                    contentDescription = "已放置照片",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                // Empty slot brightness-adaptive dashed 4:3 frame
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(color = guideFillColor)
                                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                    drawRect(
                                        color = if (isSelected) accentColor else guideStrokeColor,
                                        style = Stroke(
                                            width = if (isSelected) 2.5f else 1.5f,
                                            pathEffect = if (isSelected) null else dash,
                                        ),
                                    )
                                }
                                Text(
                                    text = "从素材库选片",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isDarkPaper) {
                                        Color.White.copy(alpha = 0.52f)
                                    } else {
                                        Color.Black.copy(alpha = 0.42f)
                                    },
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }

                            // Selection / swap / drop-target highlight border tight around photo edge
                            if (isSelected || isDropTarget) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            if (isDropTarget) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                                        )
                                        .border(
                                            width = if (isDropTarget) 3.dp else 2.dp,
                                            color = accentColor,
                                        ),
                                )
                            }

                            // Pinned indicator badge (preview only, never exported)
                            if (isKept && hasPhoto) {
                                Surface(
                                    shape = CircleShape,
                                    color = accentColor.copy(alpha = 0.88f),
                                    contentColor = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(24.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = WorkspaceIcons.Pin,
                                            contentDescription = "已保留此照片",
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Free-layout 4 corner proportional resize handles (macOS v0.0.11 first-principles direct manipulation)
                        if (page.template == PageTemplate.Free &&
                            isSelected &&
                            uiState.selectedSlotIds.size == 1 &&
                            !uiState.pickingColor &&
                            hasPhoto &&
                            !isDragSource
                        ) {
                            val siblingRects = placements
                                .filter { it.id != slot.id }
                                .map { it.image ?: it.slot }
                            FreeCornerHandles(
                                slotId = slot.id,
                                photoRect = activeRect,
                                siblings = siblingRects,
                                scale = scale,
                                canvasSize = snapshot.canvas,
                                onBeginResize = onBeginFreeTransform,
                                onSnapGuidesChanged = { v, h ->
                                    snapVertical = v
                                    snapHorizontal = h
                                },
                                onResizeFrame = { nextFrame -> onUpdateFreeFrame(slot.id, nextFrame) },
                                onEndResize = {
                                    snapVertical = null
                                    snapHorizontal = null
                                    onEndFreeTransform()
                                },
                            )
                        }
                    }

                    // Active snap guide lines (free layout)
                    if (snapVertical != null || snapHorizontal != null) {
                        val guideColor = MaterialTheme.colorScheme.primary
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                            snapVertical?.let { vx ->
                                val x = (vx * scale).toFloat()
                                drawLine(
                                    color = guideColor,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1.5f,
                                    pathEffect = dash,
                                )
                            }
                            snapHorizontal?.let { hy ->
                                val y = (hy * scale).toFloat()
                                drawLine(
                                    color = guideColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1.5f,
                                    pathEffect = dash,
                                )
                            }
                        }
                    }
                }
            }

            // Zero-jump floating status capsule above docked bottom bar (macOS v0.0.9+ design)
            val capsuleText = when {
                uiState.pickingColor -> "点击画布中的照片取色"
                uiState.pairReason != null -> uiState.pairReason
                uiState.bannerMessage != null -> uiState.bannerMessage
                else -> null
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = capsuleText != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(WorkspaceTokens.PillRadius),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 6.dp,
                    border = androidx.compose.foundation.BorderStroke(
                        WorkspaceTokens.Hairline,
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                uiState.pickingColor -> WorkspaceIcons.Eyedropper
                                else -> WorkspaceIcons.Sparkles
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = capsuleText.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (uiState.pickingColor || uiState.pairReason != null) {
                            IconButton(
                                onClick = {
                                    when {
                                        uiState.pickingColor -> onExitEyedropper()
                                        else -> onDismissPairReason()
                                    }
                                },
                                modifier = Modifier.size(22.dp),
                            ) {
                                Icon(
                                    imageVector = WorkspaceIcons.Close,
                                    contentDescription = "关闭提示",
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fixed 52dp docked bottom bar (exact macOS Posterino-inspired bottom action dock)
        HorizontalDivider(
            thickness = WorkspaceTokens.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(WorkspaceTokens.BottomBarHeight)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            val compactTools = maxWidth < 380.dp
            val showPrimaryLabel = maxWidth >= 280.dp
            val utilitySize = if (compactTools) Modifier.size(40.dp, 36.dp) else Modifier.height(36.dp)
            val primarySize = if (showPrimaryLabel) Modifier.height(36.dp) else utilitySize
            val canClear = !uiState.pickingColor && page.slots.any { it.assetId != null }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compactTools) 4.dp else WorkspaceTokens.SpacingM),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactTools) 3.dp else WorkspaceTokens.SpacingS),
            ) {
                if (compactTools) {
                    IconButton(onClick = onClearPage, enabled = canClear, modifier = Modifier.size(36.dp)) {
                        Icon(WorkspaceIcons.Trash, contentDescription = "清空画布", modifier = Modifier.size(18.dp))
                    }
                } else {
                    TextButton(onClick = onClearPage, enabled = canClear) { Text("清空画布") }
                }
                Spacer(modifier = Modifier.weight(1f))

                // Random pair
                FilledTonalButton(
                    onClick = onRandomize,
                    enabled = canRandomize,
                    contentPadding = PaddingValues(horizontal = if (compactTools) 0.dp else 10.dp),
                    modifier = utilitySize,
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Shuffle,
                        contentDescription = if (compactTools) "随机配图" else null,
                        modifier = Modifier.size(15.dp),
                    )
                    if (!compactTools) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("随机", style = MaterialTheme.typography.labelMedium)
                    }
                }

                // Smart pair
                FilledTonalButton(
                    onClick = onSmartPair,
                    enabled = canSmartPair || uiState.isSmartPairing,
                    contentPadding = PaddingValues(horizontal = if (compactTools) 0.dp else 10.dp),
                    modifier = utilitySize.semantics {
                        if (compactTools && uiState.isSmartPairing) contentDescription = "取消智能配对"
                    },
                ) {
                    if (uiState.isSmartPairing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = WorkspaceIcons.Sparkles,
                            contentDescription = if (compactTools) "智能配对" else null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    if (!compactTools) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (uiState.isSmartPairing) "取消" else "智能",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                // 「交给 AI」: copy a brief for the photo-editing-desk skill; the user attaches the photos
                TextButton(
                    onClick = onHandOffToAgent,
                    enabled = page.slots.any { it.assetId != null },
                    contentPadding = PaddingValues(horizontal = if (compactTools) 0.dp else 8.dp),
                    modifier = utilitySize.semantics {
                        if (compactTools) contentDescription = "交给 AI"
                    },
                ) {
                    Icon(WorkspaceIcons.PaperPlane, contentDescription = null, modifier = Modifier.size(15.dp))
                    if (!compactTools) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("交给 AI", style = MaterialTheme.typography.labelMedium)
                    }
                }

                // Pin / keep selected slot
                val canPin = page.slots.size >= 2 &&
                    uiState.primarySlotId?.let { id -> page.slots.any { it.id == id && it.assetId != null } } == true
                val isPinned = uiState.keptSlotId != null
                IconButton(
                    onClick = onToggleKeep,
                    enabled = canPin,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (isPinned) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                Color.Transparent
                            },
                        ),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Pin,
                        contentDescription = if (isPinned) "取消保留照片" else "保留所选照片",
                        tint = if (isPinned) {
                            MaterialTheme.colorScheme.primary
                        } else if (canPin) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }

                // Primary CTA: Stage draft or switch back to new draft
                if (isDraft) {
                    Button(
                        onClick = onStageOrNewDraft,
                        enabled = page.isComplete,
                        contentPadding = PaddingValues(horizontal = if (showPrimaryLabel) 14.dp else 0.dp),
                        modifier = primarySize,
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Plus,
                            contentDescription = if (showPrimaryLabel) null else "加入待渲染",
                            modifier = Modifier.size(15.dp),
                        )
                        if (showPrimaryLabel) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("加入待渲染", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                } else {
                    FilledTonalButton(
                        onClick = onStageOrNewDraft,
                        contentPadding = PaddingValues(horizontal = if (showPrimaryLabel) 12.dp else 0.dp),
                        modifier = primarySize,
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Plus,
                            contentDescription = if (showPrimaryLabel) null else "新拼图",
                            modifier = Modifier.size(15.dp),
                        )
                        if (showPrimaryLabel) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("新拼图", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeCornerHandles(
    slotId: String,
    photoRect: RectD,
    siblings: List<RectD>,
    scale: Float,
    canvasSize: PixelSize,
    onBeginResize: () -> Unit,
    onSnapGuidesChanged: (Double?, Double?) -> Unit,
    onResizeFrame: (FreePhotoFrame) -> Unit,
    onEndResize: () -> Unit,
) {
    val density = LocalDensity.current
    val hitSizeDp = 32.dp
    val hitHalfPx = with(density) { (hitSizeDp / 2).toPx() }
    val accent = MaterialTheme.colorScheme.primary
    val latestRect by rememberUpdatedState(photoRect)
    val latestSiblings by rememberUpdatedState(siblings)

    val corners = listOf(
        FreePhotoResize.Corner.TopLeading to Offset((photoRect.minX * scale).toFloat(), (photoRect.minY * scale).toFloat()),
        FreePhotoResize.Corner.TopTrailing to Offset((photoRect.maxX * scale).toFloat(), (photoRect.minY * scale).toFloat()),
        FreePhotoResize.Corner.BottomLeading to Offset((photoRect.minX * scale).toFloat(), (photoRect.maxY * scale).toFloat()),
        FreePhotoResize.Corner.BottomTrailing to Offset((photoRect.maxX * scale).toFloat(), (photoRect.maxY * scale).toFloat()),
    )

    corners.forEach { (corner, pos) ->
        var startPhoto by remember(slotId, corner) { mutableStateOf<RectD?>(null) }
        var accumX by remember(slotId, corner) { mutableStateOf(0.0) }
        var accumY by remember(slotId, corner) { mutableStateOf(0.0) }

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (pos.x - hitHalfPx).roundToInt(),
                        (pos.y - hitHalfPx).roundToInt(),
                    )
                }
                .size(hitSizeDp)
                .pointerInput(slotId, corner, scale, canvasSize) {
                    detectDragGestures(
                        onDragStart = {
                            startPhoto = latestRect
                            accumX = 0.0
                            accumY = 0.0
                            onBeginResize()
                        },
                        onDragEnd = { onEndResize() },
                        onDragCancel = { onEndResize() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val origin = startPhoto ?: return@detectDragGestures
                            accumX += dragAmount.x / scale
                            accumY += dragAmount.y / scale
                            val bounds = RectD(
                                0.0,
                                0.0,
                                canvasSize.width.toDouble(),
                                canvasSize.height.toDouble(),
                            )
                            val tolerance = 10.0 / scale.toDouble().coerceAtLeast(0.05)
                            val snapped = FreePhotoResize.resizeWithSnap(
                                photo = origin,
                                corner = corner,
                                deltaX = accumX,
                                deltaY = accumY,
                                bounds = bounds,
                                others = latestSiblings,
                                tolerance = tolerance,
                            )
                            onSnapGuidesChanged(snapped.vertical, snapped.horizontal)
                            onResizeFrame(FreePhotoFrame.fromRect(snapped.frame, canvasSize))
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, accent, CircleShape),
            )
        }
    }
}
