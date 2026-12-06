package local.collage.workspace.workspaceui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.collage.workspace.assetlibrary.AssetLibraryState
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.assetlibrary.FolderNode
import local.collage.workspace.assetlibrary.PhotoAsset
import local.collage.workspace.composition.StagedPhotoUsage
import local.collage.workspace.designsystem.PaneHeader
import local.collage.workspace.designsystem.UsageBadge
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.imaging.PreviewImageCache

@Composable
internal fun LibraryPane(
    libraryState: AssetLibraryState,
    usage: StagedPhotoUsage,
    usageFilter: LibraryUsageFilter,
    selectedAssetId: String?,
    canvasPageId: String,
    dragSession: PhotoDragSession,
    dragDirection: PhotoDragDirection?,
    imageCache: PreviewImageCache,
    columns: Int = 2,
    onRequestAllFilesAccess: () -> Unit,
    onOpenSafFolder: () -> Unit,
    onImportSystemGallery: () -> Unit,
    onClearSystemGallery: () -> Unit,
    onRefreshFolder: () -> Unit,
    onSelectFolder: (String) -> Unit,
    onSelectUsageFilter: (LibraryUsageFilter) -> Unit,
    onTapAsset: (PhotoAsset) -> Unit,
    onJumpToStagedPage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shownAssets = remember(libraryState.visibleAssets, usage.counts, usageFilter) {
        when (usageFilter) {
            LibraryUsageFilter.All -> libraryState.visibleAssets
            LibraryUsageFilter.Unused -> libraryState.visibleAssets.filter { (usage.counts[it.id] ?: 0) == 0 }
            LibraryUsageFilter.Used -> libraryState.visibleAssets.filter { (usage.counts[it.id] ?: 0) > 0 }
        }
    }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        if (libraryState.folders.isNotEmpty()) {
            PaneHeader(title = "来源") {
                IconButton(
                    onClick = onImportSystemGallery,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.PhotoGallery,
                        contentDescription = "从系统图库导入",
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = onOpenSafFolder,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Folder,
                        contentDescription = "打开素材文件夹",
                        modifier = Modifier.size(17.dp),
                    )
                }
                if (libraryState.selectedFolderId != AssetLibraryStore.GALLERY_FOLDER_ID) {
                    IconButton(
                        onClick = onRefreshFolder,
                        enabled = !libraryState.loading,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Refresh,
                            contentDescription = "刷新目录",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 148.dp),
                contentPadding = PaddingValues(horizontal = WorkspaceTokens.SpacingS, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(libraryState.folders, key = { it.id }) { folder ->
                    FolderRow(
                        folder = folder,
                        selected = folder.id == libraryState.selectedFolderId,
                        onSelect = { onSelectFolder(folder.id) },
                        onClearGallery = if (folder.isSystemGallery) onClearSystemGallery else null,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(
                thickness = WorkspaceTokens.Hairline,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
        }

        // Assets header + usage filter pills
        PaneHeader(
            title = "素材",
            countText = if (libraryState.loading) null else "${shownAssets.size} 张",
        ) {
            if (libraryState.loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            }
        }

        if (libraryState.visibleAssets.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = WorkspaceTokens.SpacingM, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LibraryUsageFilter.entries.forEach { filter ->
                    val active = filter == usageFilter
                    Surface(
                        shape = RoundedCornerShape(WorkspaceTokens.PillRadius),
                        color = if (active) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(WorkspaceTokens.PillRadius))
                            .clickable { onSelectUsageFilter(filter) },
                    ) {
                        Text(
                            text = filter.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        libraryState.errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = WorkspaceTokens.SpacingM, vertical = 4.dp),
            )
        }

        when {
            libraryState.visibleAssets.isEmpty() && !libraryState.loading -> {
                EmptyLibraryPrompt(
                    hasSelectedSource = libraryState.selectedFolderId != null,
                    hasAllFilesAccess = libraryState.hasAllFilesAccess,
                    onRequestAllFilesAccess = onRequestAllFilesAccess,
                    onImportSystemGallery = onImportSystemGallery,
                    onOpenSafFolder = onOpenSafFolder,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            shownAssets.isEmpty() && !libraryState.loading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前筛选下暂无照片",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = WorkspaceTokens.SpacingM,
                        end = WorkspaceTokens.SpacingM,
                        top = 4.dp,
                        bottom = WorkspaceTokens.SpacingL,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
                    verticalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
                ) {
                    items(shownAssets, key = { it.id }) { asset ->
                        val count = usage.counts[asset.id] ?: 0
                        val locations = usage.locations[asset.id].orEmpty()
                        AssetThumbnailTile(
                            asset = asset,
                            usageCount = count,
                            usageLocations = locations,
                            isSelected = asset.id == selectedAssetId,
                            canvasPageId = canvasPageId,
                            dragSession = dragSession,
                            dragDirection = dragDirection,
                            imageCache = imageCache,
                            onTap = { onTapAsset(asset) },
                            onJumpToPage = onJumpToStagedPage,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(
    folder: FolderNode,
    selected: Boolean,
    onSelect: () -> Unit,
    onClearGallery: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(WorkspaceTokens.ThumbRadius)
    val bg = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .clickable(onClick = onSelect)
            .padding(
                start = (8 + folder.depth * 14).dp,
                end = 8.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = when {
                folder.isSystemGallery -> WorkspaceIcons.PhotoGallery
                folder.isDirectLocal -> WorkspaceIcons.StorageDrive
                else -> WorkspaceIcons.Folder
            },
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = folder.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = folder.photoCount.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onClearGallery != null) {
            IconButton(
                onClick = onClearGallery,
                modifier = Modifier.size(22.dp),
            ) {
                Icon(
                    imageVector = WorkspaceIcons.Close,
                    contentDescription = "清空已选图库照片",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun AssetThumbnailTile(
    asset: PhotoAsset,
    usageCount: Int,
    usageLocations: List<StagedPhotoUsage.Location>,
    isSelected: Boolean,
    canvasPageId: String,
    dragSession: PhotoDragSession,
    dragDirection: PhotoDragDirection?,
    imageCache: PreviewImageCache,
    onTap: () -> Unit,
    onJumpToPage: (String) -> Unit,
) {
    var jumpMenuExpanded by remember { mutableStateOf(false) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentAsset by rememberUpdatedState(asset)
    val haptics = LocalHapticFeedback.current
    val isDragging = dragSession.source?.let { it.slot == null && it.assetId == asset.id } == true

    val shape = RoundedCornerShape(WorkspaceTokens.ThumbRadius)
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }
    val borderWidth = if (isSelected) 2.dp else WorkspaceTokens.Hairline
    val clampedRatio = asset.aspectRatio.coerceIn(0.6f, 1.85f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(clampedRatio)
            .alpha(if (isDragging) 0.42f else 1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(borderWidth, borderColor, shape)
            .onGloballyPositioned { coordinates = it }
            .then(
                if (dragDirection == null) Modifier else Modifier.pointerInput(asset.id, canvasPageId, dragDirection, dragSession) {
                    awaitEachGesture {
                        val start = awaitPhotoDragStart(dragDirection) ?: return@awaitEachGesture
                        val tile = coordinates?.takeIf(LayoutCoordinates::isAttached) ?: return@awaitEachGesture
                        val source = PhotoDragSource(currentAsset.id, currentAsset.aspectRatio, canvasPageId)
                        if (!dragSession.begin(source, tile.localToRoot(start.change.position))) return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        try {
                            val release = followPhotoDrag(start) { position, _ ->
                                dragSession.move(source, tile.localToRoot(position))
                            }
                            if (release != null && tile.isAttached) {
                                dragSession.finish(source, tile.localToRoot(release))
                            }
                        } finally {
                            dragSession.cancel(source)
                        }
                    }
                },
            )
            .clickable(onClick = onTap),
    ) {
        AssetImage(
            assetId = asset.id,
            imageCache = imageCache,
            maxSidePx = PreviewImageCache.THUMBNAIL_MAX_PX,
            contentDescription = asset.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        if (asset.isHdr) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp),
            ) {
                Text(
                    text = "HDR",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }

        // Tapping usage badge jumps straight to staged page(s)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(5.dp),
        ) {
            UsageBadge(
                count = usageCount,
                onClick = if (usageLocations.isNotEmpty()) {
                    {
                        if (usageLocations.size == 1) {
                            onJumpToPage(usageLocations.first().pageId)
                        } else {
                            jumpMenuExpanded = true
                        }
                    }
                } else {
                    null
                },
            )
            DropdownMenu(
                expanded = jumpMenuExpanded,
                onDismissRequest = { jumpMenuExpanded = false },
            ) {
                usageLocations.forEach { loc ->
                    DropdownMenuItem(
                        text = { Text("跳转到待渲染 · 第 ${loc.number} 张") },
                        onClick = {
                            jumpMenuExpanded = false
                            onJumpToPage(loc.pageId)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryPrompt(
    hasSelectedSource: Boolean,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onImportSystemGallery: () -> Unit,
    onOpenSafFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(WorkspaceTokens.SpacingL),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (hasSelectedSource) "当前目录暂无照片" else "导入照片开始拼图",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(WorkspaceTokens.SpacingM))
        if (!hasAllFilesAccess) {
            Button(
                onClick = onRequestAllFilesAccess,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = WorkspaceIcons.StorageDrive,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("授予所有文件权限")
            }
            Spacer(modifier = Modifier.height(WorkspaceTokens.SpacingS))
        }
        FilledTonalButton(
            onClick = onImportSystemGallery,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = WorkspaceIcons.PhotoGallery,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("从系统图库导入")
        }
        Spacer(modifier = Modifier.height(WorkspaceTokens.SpacingS))
        OutlinedButton(
            onClick = onOpenSafFolder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = WorkspaceIcons.Folder,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("打开文件夹 / 读卡器")
        }
    }
}
