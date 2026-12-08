package local.collage.workspace.workspaceui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.composition.PublicationPreset
import local.collage.workspace.composition.SpacingEdge
import local.collage.workspace.designsystem.ColorSwatchButton
import local.collage.workspace.designsystem.InspectorDivider
import local.collage.workspace.designsystem.InspectorSection
import local.collage.workspace.designsystem.ScrollableStudioPane
import local.collage.workspace.designsystem.SelectableTile
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.FreePhotoResize
import local.collage.workspace.layout.PageLayout
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PhotoAlignment
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import local.collage.workspace.presetlibrary.CustomPreset
import local.collage.workspace.presetlibrary.LayoutExchange
import local.collage.workspace.presetlibrary.SavedPageTemplate
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Compact studio inspector faithfully reflecting macOS v0.0.11 visual hierarchy:
 * - Flat hairline sections (no nested rounded gray cards)
 * - Prominent SelectableTile visual cards for presets & 5 layout modes
 * - Collapsible Paper Material drawer with 2x2 live AGSL preview tiles
 * - Zero redundant prose, touch-comfortable tablet sizing.
 */
@Composable
fun InspectorPane(
    snapshot: CompositionSnapshot,
    page: CollagePage,
    assetSizes: Map<String, PixelSize>,
    uiState: WorkspaceUiState,
    customPresets: List<CustomPreset>,
    savedTemplates: List<SavedPageTemplate>,
    onSelectPreset: (PublicationPreset) -> Unit,
    onSetCanvasWidth: (Int) -> Unit,
    onSetCanvasHeight: (Int) -> Unit,
    onOpenSavePreset: () -> Unit,
    onApplyCustomPreset: (CustomPreset) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onSelectTemplate: (PageTemplate) -> Unit,
    onAddSlot: () -> Unit,
    onRemoveSelectedSlot: () -> Unit,
    onOpenSaveTemplate: () -> Unit,
    onCopyLayout: () -> Unit,
    onImportLayout: () -> Unit,
    onApplySavedTemplate: (SavedPageTemplate) -> Unit,
    onDeleteSavedTemplate: (String) -> Unit,
    onFitCanvasToPhoto: (PixelSize) -> Unit,
    onFreeStepZoom: (String, Double) -> Unit,
    onFreeMoveLayer: (String, Boolean) -> Unit,
    onToggleMultiSelect: () -> Unit,
    onAlignFreePhotos: (PhotoAlignment) -> Unit,
    onBeginAdjustment: (CompositionStore.AdjustmentKind) -> Unit,
    onSetSpacing: (SpacingEdge, Double) -> Unit,
    onEndAdjustment: (CompositionStore.AdjustmentKind) -> Unit,
    onSetBackground: (BackgroundColor) -> Unit,
    onOpenColorPicker: () -> Unit,
    onGenerateSoftBackground: () -> Unit,
    onToggleEyedropper: () -> Unit,
    onSetMaterial: (CanvasMaterial) -> Unit,
    onSetTextureStrength: (Double) -> Unit,
    onSetPreserveHdr: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScrollableStudioPane(
        backgroundColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        // 1. Canvas & Presets
        var presetMenuOpen by remember { mutableStateOf(false) }
        InspectorSection(
            title = "画布",
            trailing = {
                Box {
                    TextButton(
                        onClick = { presetMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                    ) {
                        Text("预设", style = MaterialTheme.typography.labelSmall)
                        Icon(
                            imageVector = WorkspaceIcons.ChevronDown,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = presetMenuOpen,
                        onDismissRequest = { presetMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("存为自定义预设…") },
                            onClick = {
                                presetMenuOpen = false
                                onOpenSavePreset()
                            },
                        )
                        if (customPresets.isNotEmpty()) {
                            HorizontalDivider()
                            customPresets.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text("${preset.name} (${preset.canvas.width}×${preset.canvas.height})") },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { onDeleteCustomPreset(preset.id) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                imageVector = WorkspaceIcons.Trash,
                                                contentDescription = "删除预设",
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    },
                                    onClick = {
                                        presetMenuOpen = false
                                        onApplyCustomPreset(preset)
                                    },
                                )
                            }
                        }
                    }
                }
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
            ) {
                PresetVisualTile(
                    title = "小红书",
                    ratio = "3:4",
                    frameW = 13f,
                    frameH = 17f,
                    selected = snapshot.preset == PublicationPreset.Xiaohongshu,
                    onClick = { onSelectPreset(PublicationPreset.Xiaohongshu) },
                    modifier = Modifier.weight(1f),
                )
                PresetVisualTile(
                    title = "朋友圈",
                    ratio = "1:1",
                    frameW = 15f,
                    frameH = 15f,
                    selected = snapshot.preset == PublicationPreset.Moments,
                    onClick = { onSelectPreset(PublicationPreset.Moments) },
                    modifier = Modifier.weight(1f),
                )
                PresetVisualTile(
                    title = "自定义",
                    ratio = "自由",
                    frameW = null,
                    frameH = null,
                    selected = snapshot.preset == PublicationPreset.Custom,
                    onClick = { onSelectPreset(PublicationPreset.Custom) },
                    modifier = Modifier.weight(1f),
                )
            }

            // Inline Width × Height px row
            DimensionRow(
                canvas = snapshot.canvas,
                heightEditable = snapshot.preset == PublicationPreset.Custom,
                onCommitWidth = onSetCanvasWidth,
                onCommitHeight = onSetCanvasHeight,
            )
        }

        InspectorDivider()

        // 2. Page Template (5-icon single-row strip + slot +/- + saved templates)
        val placedCount = page.slots.count { it.assetId != null }
        var templateMenuOpen by remember { mutableStateOf(false) }
        InspectorSection(
            title = "版式",
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = onAddSlot,
                        enabled = page.slots.size < page.template.slotLimit,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Plus,
                            contentDescription = "添加照片位",
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    IconButton(
                        onClick = onRemoveSelectedSlot,
                        enabled = uiState.primarySlotId != null && page.slots.size > page.template.initialCount,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Minus,
                            contentDescription = "删除照片位",
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Box {
                        TextButton(
                            onClick = { templateMenuOpen = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            Text("模板", style = MaterialTheme.typography.labelSmall)
                            Icon(
                                imageVector = WorkspaceIcons.ChevronDown,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = templateMenuOpen,
                            onDismissRequest = { templateMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("存为版式模板…") },
                                onClick = {
                                    templateMenuOpen = false
                                    onOpenSaveTemplate()
                                },
                            )
                            if (LayoutExchange.MENU_ENABLED) {
                                DropdownMenuItem(
                                    text = { Text("复制当前版式") },
                                    onClick = {
                                        templateMenuOpen = false
                                        onCopyLayout()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("从剪贴板导入版式…") },
                                    onClick = {
                                        templateMenuOpen = false
                                        onImportLayout()
                                    },
                                )
                            }
                            if (savedTemplates.isNotEmpty()) {
                                HorizontalDivider()
                                savedTemplates.forEach { saved ->
                                    DropdownMenuItem(
                                        text = { Text("${saved.name} (${saved.definition.frames.size}图)") },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { onDeleteSavedTemplate(saved.id) },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(
                                                    imageVector = WorkspaceIcons.Trash,
                                                    contentDescription = "删除模板",
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        },
                                        onClick = {
                                            templateMenuOpen = false
                                            onApplySavedTemplate(saved)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val items = listOf(
                    Triple(PageTemplate.Stacked, "上下", WorkspaceIcons.LayoutStacked),
                    Triple(PageTemplate.Single, "单张", WorkspaceIcons.LayoutSingle),
                    Triple(PageTemplate.Staggered, "错落", WorkspaceIcons.LayoutStaggered),
                    Triple(PageTemplate.Grid, "网格", WorkspaceIcons.LayoutGrid),
                    Triple(PageTemplate.Free, "自由", WorkspaceIcons.LayoutFree),
                )
                items.forEach { (template, shortTitle, icon) ->
                    val selected = page.template == template
                    val enabled = placedCount <= template.slotLimit
                    SelectableTile(
                        selected = selected,
                        enabled = enabled,
                        onClick = { onSelectTemplate(template) },
                        contentDescriptionText = template.title,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = shortTitle,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Single-photo fit canvas action
            if (page.template == PageTemplate.Single) {
                val singleSize = page.slots.firstOrNull()?.assetId?.let { assetSizes[it] }
                if (singleSize != null) {
                    FilledTonalButton(
                        onClick = { onFitCanvasToPhoto(singleSize) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                    ) {
                        Text("画布适应照片", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Free layout direct assist controls (zoom, layers, multi-select & alignment)
            if (page.template == PageTemplate.Free) {
                val singleSelectedId = if (uiState.selectedSlotIds.size == 1) uiState.primarySlotId else null
                if (singleSelectedId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FreeToolButton(
                            icon = WorkspaceIcons.ZoomOut,
                            label = "缩小",
                            onClick = { onFreeStepZoom(singleSelectedId, 1.0 / 1.12) },
                            modifier = Modifier.weight(1f),
                        )
                        FreeToolButton(
                            icon = WorkspaceIcons.ZoomIn,
                            label = "放大",
                            onClick = { onFreeStepZoom(singleSelectedId, 1.12) },
                            modifier = Modifier.weight(1f),
                        )
                        FreeToolButton(
                            icon = WorkspaceIcons.LayersFront,
                            label = "置顶",
                            enabled = page.slots.lastOrNull()?.id != singleSelectedId,
                            onClick = { onFreeMoveLayer(singleSelectedId, true) },
                            modifier = Modifier.weight(1f),
                        )
                        FreeToolButton(
                            icon = WorkspaceIcons.LayersBack,
                            label = "置底",
                            enabled = page.slots.firstOrNull()?.id != singleSelectedId,
                            onClick = { onFreeMoveLayer(singleSelectedId, false) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (placedCount >= 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (uiState.multiSelectMode) "多选对齐中（已选 ${uiState.selectedSlotIds.size}）" else "对齐与分布",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = onToggleMultiSelect,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            Text(
                                text = if (uiState.multiSelectMode) "完成多选" else "多选",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            PhotoAlignment.Left to "左",
                            PhotoAlignment.HorizontalCenter to "中",
                            PhotoAlignment.Right to "右",
                            PhotoAlignment.Top to "顶",
                            PhotoAlignment.VerticalCenter to "垂中",
                            PhotoAlignment.Bottom to "底",
                        ).forEach { (align, shortLabel) ->
                            SelectableTile(
                                selected = false,
                                onClick = { onAlignFreePhotos(align) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(vertical = 5.dp),
                                )
                            }
                        }
                    }
                    if (placedCount >= 3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SelectableTile(
                                selected = false,
                                onClick = { onAlignFreePhotos(PhotoAlignment.HorizontalGaps) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("水平等距", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 5.dp))
                            }
                            SelectableTile(
                                selected = false,
                                onClick = { onAlignFreePhotos(PhotoAlignment.VerticalGaps) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("垂直等距", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 5.dp))
                            }
                        }
                    }
                }
            }
        }

        InspectorDivider()

        // 3. Spacing (Top / Gap / Bottom)
        val maxSpacingPx = floor(PageLayout.MAX_SPACING * snapshot.canvas.height.toDouble()).toFloat().coerceAtLeast(1f)
        InspectorSection(title = "间距") {
            SpacingSliderRow(
                label = "上边距",
                pixels = (snapshot.arrangement.topInset * snapshot.canvas.height.toDouble()).roundToInt(),
                maxPixels = maxSpacingPx,
                onValueChange = {
                    onBeginAdjustment(CompositionStore.AdjustmentKind.Spacing)
                    onSetSpacing(SpacingEdge.Top, it.toDouble())
                },
                onValueChangeFinished = { onEndAdjustment(CompositionStore.AdjustmentKind.Spacing) },
            )
            SpacingSliderRow(
                label = "中缝",
                pixels = (snapshot.arrangement.gap * snapshot.canvas.height.toDouble()).roundToInt(),
                maxPixels = maxSpacingPx,
                onValueChange = {
                    onBeginAdjustment(CompositionStore.AdjustmentKind.Spacing)
                    onSetSpacing(SpacingEdge.Gap, it.toDouble())
                },
                onValueChangeFinished = { onEndAdjustment(CompositionStore.AdjustmentKind.Spacing) },
            )
            SpacingSliderRow(
                label = "下边距",
                pixels = (snapshot.arrangement.bottomInset * snapshot.canvas.height.toDouble()).roundToInt(),
                maxPixels = maxSpacingPx,
                onValueChange = {
                    onBeginAdjustment(CompositionStore.AdjustmentKind.Spacing)
                    onSetSpacing(SpacingEdge.Bottom, it.toDouble())
                },
                onValueChangeFinished = { onEndAdjustment(CompositionStore.AdjustmentKind.Spacing) },
            )
        }

        InspectorDivider()

        // 4. Background (Swatches + Custom Picker + Area-Weighted Soft BG + Eyedropper + Collapsible Paper Material)
        val hasPhotos = placedCount > 0
        val pageBackground = snapshot.backgroundFor(page)
        val usesBaseBackground = page.photoBackground == null
        val softBackdropActive = page.photoBackground?.backdrop != null
        InspectorSection(title = "背景") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ColorSwatchButton(
                    color = BackgroundColor.Paper.toComposeColor(),
                    selected = usesBaseBackground && pageBackground == BackgroundColor.Paper,
                    label = "浅灰白",
                    onClick = { onSetBackground(BackgroundColor.Paper) },
                )
                ColorSwatchButton(
                    color = BackgroundColor.Charcoal.toComposeColor(),
                    selected = usesBaseBackground && pageBackground == BackgroundColor.Charcoal,
                    label = "深炭灰",
                    onClick = { onSetBackground(BackgroundColor.Charcoal) },
                )
                // Custom color wheel / picker button showing active color if custom
                val isCustomColor = usesBaseBackground && pageBackground != BackgroundColor.Paper &&
                    pageBackground != BackgroundColor.Charcoal
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenColorPicker),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCustomColor) {
                        Box(
                            modifier = Modifier
                                .size(33.dp)
                                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                if (isCustomColor) {
                                    pageBackground.toComposeColor()
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            )
                            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WorkspaceIcons.Palette,
                            contentDescription = "自定义颜色",
                            tint = if (isCustomColor) {
                                if (pageBackground.isDark) Color.White else Color.Black
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Tone-on-tone gallery mat; tapping again while it shows swaps light and deep.
                FilledTonalButton(
                    onClick = onGenerateSoftBackground,
                    enabled = hasPhotos && !uiState.isComputingSoftBg,
                    colors = if (softBackdropActive) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    if (uiState.isComputingSoftBg) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = WorkspaceIcons.Sparkles,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("智能填充", style = MaterialTheme.typography.labelSmall)
                }

                // Eyedropper toggle
                IconButton(
                    onClick = onToggleEyedropper,
                    enabled = hasPhotos,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(
                            if (uiState.pickingColor) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            } else {
                                Color.Transparent
                            },
                        ),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Eyedropper,
                        contentDescription = if (uiState.pickingColor) "退出取色" else "从画布取色",
                        tint = if (uiState.pickingColor) {
                            MaterialTheme.colorScheme.primary
                        } else if (hasPhotos) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            // Collapsible Paper Texture section (macOS v0.0.11 default collapsed)
            PaperMaterialDrawer(
                background = pageBackground,
                backdrop = snapshot.backdropFor(page),
                material = snapshot.material,
                strength = snapshot.textureStrength,
                onSelectMaterial = onSetMaterial,
                onChangeStrength = { value ->
                    onBeginAdjustment(CompositionStore.AdjustmentKind.PaperStrength)
                    onSetTextureStrength(value)
                },
                onFinishStrength = { onEndAdjustment(CompositionStore.AdjustmentKind.PaperStrength) },
            )
        }

        InspectorDivider()

        // 5. Output HDR Switch
        InspectorSection(title = "输出") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "保留 HDR",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Switch(
                    checked = snapshot.preserveHdr,
                    onCheckedChange = onSetPreserveHdr,
                    modifier = Modifier.height(28.dp),
                )
            }
        }
    }
}

@Composable
private fun PresetVisualTile(
    title: String,
    ratio: String,
    frameW: Float?,
    frameH: Float?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SelectableTile(
        selected = selected,
        onClick = onClick,
        contentDescriptionText = "$title $ratio",
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier.height(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (frameW != null && frameH != null) {
                    Box(
                        modifier = Modifier
                            .size(width = frameW.dp, height = frameH.dp)
                            .border(
                                width = 1.5.dp,
                                color = if (selected) accent else muted,
                                shape = RoundedCornerShape(2.5.dp),
                            ),
                    )
                } else {
                    Icon(
                        imageVector = WorkspaceIcons.Sliders,
                        contentDescription = null,
                        tint = if (selected) accent else muted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = ratio,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) accent else muted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DimensionRow(
    canvas: PixelSize,
    heightEditable: Boolean,
    onCommitWidth: (Int) -> Unit,
    onCommitHeight: (Int) -> Unit,
) {
    var widthText by remember(canvas.width) { mutableStateOf(canvas.width.toString()) }
    var heightText by remember(canvas.height) { mutableStateOf(canvas.height.toString()) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("宽", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CompactNumberBox(
            value = widthText,
            enabled = true,
            onValueChange = { widthText = it.filter(Char::isDigit).take(4) },
            onCommit = { widthText.toIntOrNull()?.let(onCommitWidth) },
            modifier = Modifier.weight(1f),
        )
        Text("×", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("高", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CompactNumberBox(
            value = heightText,
            enabled = heightEditable,
            onValueChange = { heightText = it.filter(Char::isDigit).take(4) },
            onCommit = { heightText.toIntOrNull()?.let(onCommitHeight) },
            modifier = Modifier.weight(1f),
        )
        Text("px", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CompactNumberBox(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(shape)
            .background(if (enabled) scheme.surface else scheme.onSurface.copy(alpha = 0.05f))
            .border(WorkspaceTokens.Hairline, scheme.outlineVariant, shape)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (enabled) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    color = scheme.onSurface,
                    textAlign = TextAlign.End,
                ),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onCommit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpacingSliderRow(
    label: String,
    pixels: Int,
    maxPixels: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(38.dp),
        )
        SlimStudioSlider(
            value = pixels.toFloat().coerceIn(0f, maxPixels),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..maxPixels,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${pixels}px",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlimStudioSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        interactionSource = interactionSource,
        thumb = {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, scheme.primary, CircleShape),
            )
        },
        track = { sliderState ->
            val fraction = if (sliderState.valueRange.endInclusive > sliderState.valueRange.start) {
                ((sliderState.value - sliderState.valueRange.start) /
                    (sliderState.valueRange.endInclusive - sliderState.valueRange.start)).coerceIn(0f, 1f)
            } else {
                0f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.outlineVariant.copy(alpha = 0.65f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.primary),
                )
            }
        },
        modifier = modifier.height(24.dp),
    )
}

@Composable
private fun PaperMaterialDrawer(
    background: BackgroundColor,
    backdrop: CanvasBackdrop?,
    material: CanvasMaterial,
    strength: Double,
    onSelectMaterial: (CanvasMaterial) -> Unit,
    onChangeStrength: (Double) -> Unit,
    onFinishStrength: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val summary = if (material == CanvasMaterial.Plain) {
        material.title
    } else {
        "${material.title} · ${(strength * 100.0).roundToInt()}%"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "纸张纹理",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall,
                color = if (material == CanvasMaterial.Plain) {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = WorkspaceIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(if (expanded) 90f else 0f),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val materials = CanvasMaterial.entries
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in materials.chunked(2)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            row.forEach { item ->
                                val selected = item == material
                                SelectableTile(
                                    selected = selected,
                                    onClick = { onSelectMaterial(item) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PaperCanvasSurface(
                                            background = background,
                                            backdrop = backdrop,
                                            material = item,
                                            strength = if (item == CanvasMaterial.Plain) 0.0 else strength.coerceAtLeast(0.65),
                                            elevation = 1.dp,
                                            cornerRadius = 4.dp,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (material != CanvasMaterial.Plain) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "强度",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(34.dp),
                        )
                        SlimStudioSlider(
                            value = strength.toFloat(),
                            onValueChange = { onChangeStrength(it.toDouble()) },
                            onValueChangeFinished = onFinishStrength,
                            valueRange = 0f..1f,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(strength * 100.0).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(36.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SelectableTile(
        selected = false,
        enabled = enabled,
        onClick = onClick,
        contentDescriptionText = label,
        modifier = modifier,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier
                .padding(vertical = 6.dp)
                .size(16.dp),
        )
    }
}
