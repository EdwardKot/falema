package local.collage.workspace.workspaceui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.SlotAddress
import local.collage.workspace.designsystem.PaneHeader
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.export.BatchBlockingIssue
import local.collage.workspace.export.ExportScope
import local.collage.workspace.export.ExportState
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.layout.PixelSize
import kotlin.math.roundToInt

@Composable
internal fun StagingPane(
    snapshot: CompositionSnapshot,
    assetSizes: Map<String, PixelSize>,
    selectedPageId: String?,
    dragSession: PhotoDragSession,
    blockingIssue: BatchBlockingIssue?,
    exportState: ExportState,
    imageCache: PreviewImageCache,
    compactEmpty: Boolean = false,
    onSelectPage: (String) -> Unit,
    onMovePage: (String, Int) -> Unit,
    onDeletePage: (String) -> Unit,
    onClearStaging: () -> Unit,
    onOpenBatchReview: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onCancelExport: () -> Unit,
    onRetryExport: () -> Unit,
    onDismissExportStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = snapshot.stagedPages

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        PaneHeader(
            title = "待渲染",
            countText = "${pages.size} 张",
        ) {
            IconButton(
                onClick = onOpenBatchReview,
                enabled = pages.isNotEmpty(),
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = WorkspaceIcons.GridReview,
                    contentDescription = "批量审阅",
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = onClearStaging,
                enabled = pages.isNotEmpty(),
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = WorkspaceIcons.Trash,
                    contentDescription = "清空待渲染",
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (pages.isEmpty()) {
            if (!compactEmpty) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = WorkspaceTokens.SpacingM),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "完成拼图后，点击下方“加入待渲染”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = WorkspaceTokens.SpacingM,
                    vertical = WorkspaceTokens.SpacingXS,
                ),
                verticalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
            ) {
                itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                    StagedPageCard(
                        page = page,
                        number = index + 1,
                        totalCount = pages.size,
                        snapshot = snapshot,
                        assetSizes = assetSizes,
                        imageCache = imageCache,
                        isSelected = selectedPageId == page.id,
                        dragSession = dragSession,
                        hasIssue = blockingIssue?.pageId == page.id,
                        onSelect = { onSelectPage(page.id) },
                        onMoveUp = { onMovePage(page.id, -1) },
                        onMoveDown = { onMovePage(page.id, 1) },
                        onDelete = { onDeletePage(page.id) },
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = WorkspaceTokens.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )

        // Export status & Render All primary CTA
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(WorkspaceTokens.SpacingM),
            verticalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
        ) {
            if (blockingIssue != null) {
                TextButton(
                    onClick = { onSelectPage(blockingIssue.pageId) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(
                        text = "${blockingIssue.message}（点击定位）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            val isBatchScope = exportState.scope == ExportScope.StagedBatch
            val showAuxiliaryStatus = isBatchScope && (
                exportState.isRunning ||
                    exportState.failures.isNotEmpty() ||
                    (!exportState.isCompletedSuccess && exportState.statusMessage != null)
                )
            if (showAuxiliaryStatus) {
                ExportStatusBlock(
                    state = exportState,
                    onCancel = onCancelExport,
                    onRetry = onRetryExport,
                    onDismiss = onDismissExportStatus,
                )
            }

            if (exportState.isBatchCompletedFor(snapshot) && blockingIssue == null) {
                FilledTonalButton(
                    onClick = onDismissExportStatus,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = exportState.completedButtonLabel.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Button(
                    onClick = onOpenExportDialog,
                    enabled = pages.isNotEmpty() && blockingIssue == null && !exportState.isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Export,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            isBatchScope && exportState.isRunning -> {
                                val prog = exportState.progress
                                if (prog != null) "正在导出 ${prog.completed}/${prog.total} 张…" else "正在渲染…"
                            }
                            pages.isNotEmpty() -> "渲染全部（${pages.size} 张）…"
                            else -> "渲染全部…"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun StagedPageCard(
    page: CollagePage,
    number: Int,
    totalCount: Int,
    snapshot: CompositionSnapshot,
    assetSizes: Map<String, PixelSize>,
    imageCache: PreviewImageCache,
    isSelected: Boolean,
    dragSession: PhotoDragSession,
    hasIssue: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(WorkspaceTokens.TileRadius)
    val scheme = MaterialTheme.colorScheme
    val bgColor = if (isSelected) {
        scheme.primary.copy(alpha = 0.14f)
    } else {
        scheme.onSurface.copy(alpha = 0.04f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, scheme.primary.copy(alpha = 0.5f), shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onSelect)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MiniPagePreview(
                page = page,
                snapshot = snapshot,
                assetSizes = assetSizes,
                imageCache = imageCache,
                height = 56.dp,
                dragSession = dragSession,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "第 $number 张",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                Text(
                    text = if (hasIssue) "存在空位或缺失" else "${page.template.title} · ${page.slots.size}图",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasIssue) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Always-reachable touch controls for tablet (no mouse hover required)
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = number > 1,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.ChevronUp,
                        contentDescription = "前移第 $number 张",
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = number < totalCount,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.ChevronDown,
                        contentDescription = "后移第 $number 张",
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Trash,
                        contentDescription = "移出第 $number 张",
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }


    }
}

@Composable
internal fun MiniPagePreview(
    page: CollagePage,
    snapshot: CompositionSnapshot,
    assetSizes: Map<String, PixelSize>,
    imageCache: PreviewImageCache,
    height: Dp,
    modifier: Modifier = Modifier,
    dragSession: PhotoDragSession? = null,
) {
    val aspect = (snapshot.canvas.width.toFloat() / snapshot.canvas.height.toFloat()).coerceIn(0.4f, 2.5f)
    val width = height * aspect
    val density = LocalDensity.current
    val widthPx = with(density) { width.toPx() }
    val scale = widthPx / snapshot.canvas.width.toFloat().coerceAtLeast(1f)
    val placements = remember(snapshot.canvas, snapshot.arrangement, page, assetSizes) {
        page.placements(snapshot.canvas, snapshot.arrangement, assetSizes)
    }

    PaperCanvasSurface(
        background = snapshot.backgroundFor(page),
        backdrop = snapshot.backdropFor(page),
        material = snapshot.material,
        strength = snapshot.textureStrength,
        canvasSize = snapshot.canvas,
        lightFrames = snapshot.backdropFor(page)?.lightFrames(page, placements).orEmpty(),
        elevation = 2.dp,
        cornerRadius = 2.dp,
        modifier = modifier
            .size(width = width, height = height)
            .aspectRatio(aspect),
    ) {
        page.slots.zip(placements).forEachIndexed { index, (slot, placement) ->
            val assetId = slot.assetId
            if (assetId == null && dragSession == null) return@forEachIndexed
            val address = SlotAddress(page.id, slot.id)
            val highlighted = dragSession?.hovered?.let { !it.canvas && it.address == address } == true
            val dropTarget = if (dragSession == null) Modifier else {
                Modifier.photoDropTarget(dragSession, address, index, canvas = false)
            }
            val rect = placement.image ?: placement.guide
            val x = (rect.minX * scale).toFloat()
            val y = (rect.minY * scale).toFloat()
            val wDp = with(density) { (rect.width * scale).toFloat().coerceAtLeast(1f).toDp() }
            val hDp = with(density) { (rect.height * scale).toFloat().coerceAtLeast(1f).toDp() }

            Box(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(width = wDp, height = hDp)
                    .then(dropTarget),
            ) {
                if (assetId != null) {
                    AssetImage(
                        assetId = assetId,
                        imageCache = imageCache,
                        maxSidePx = PreviewImageCache.THUMBNAIL_MAX_PX,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (highlighted) {
                    Box(Modifier.fillMaxSize().border(2.dp, MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}

@Composable
private fun ExportStatusBlock(
    state: ExportState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        state.progress?.let { prog ->
            val fraction = if (prog.total > 0) prog.completed.toFloat() / prog.total.toFloat() else 0f
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = state.statusMessage.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state.isRunning) {
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelSmall)
                }
            } else if (state.canRetry) {
                TextButton(
                    onClick = onRetry,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text("重试", style = MaterialTheme.typography.labelSmall)
                }
            } else {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Close,
                        contentDescription = "关闭状态",
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}
