package local.collage.workspace.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared visual tile inspired by macOS v0.0.11 SelectableTile (preset & layout cards).
 * Pure designsystem primitive with zero business-module dependencies.
 */
@Composable
fun SelectableTile(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(WorkspaceTokens.TileRadius)
    val scheme = MaterialTheme.colorScheme
    val bgColor = if (selected) {
        scheme.primary.copy(alpha = 0.13f)
    } else {
        scheme.onSurface.copy(alpha = 0.045f)
    }
    val borderColor = if (selected) {
        scheme.primary.copy(alpha = 0.65f)
    } else {
        scheme.outlineVariant.copy(alpha = 0.7f)
    }
    val borderWidth = if (selected) 1.5.dp else 0.75.dp

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(bgColor)
            .border(borderWidth, borderColor, shape)
            .semantics {
                this.selected = selected
                if (contentDescriptionText != null) {
                    this.contentDescription = contentDescriptionText
                }
            }
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Circular color swatch button with outer selection ring and subtle inner hairline border.
 */
@Composable
fun ColorSwatchButton(
    color: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .semantics {
                this.selected = selected
                this.contentDescription = label
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(size + 5.dp)
                    .border(2.dp, scheme.primary, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
                .border(0.75.dp, scheme.onSurface.copy(alpha = 0.22f), CircleShape),
        )
    }
}

/**
 * Staged photo usage badge: hidden when 0, animated numeric pill when >= 1.
 */
@Composable
fun UsageBadge(
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    if (count <= 0) return
    val baseMod = modifier.semantics {
        contentDescription = "已在待渲染中使用 $count 次"
    }
    Surface(
        modifier = if (onClick != null) {
            baseMod.clip(RoundedCornerShape(WorkspaceTokens.PillRadius)).clickable(onClick = onClick)
        } else {
            baseMod
        },
        shape = RoundedCornerShape(WorkspaceTokens.PillRadius),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 2.dp,
    ) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                (slideInVertically { -it / 2 } + fadeIn()) togetherWith
                    (slideOutVertically { it / 2 } + fadeOut())
            },
            label = "usageBadgeCount",
        ) { value ->
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Compact studio pane header with title, optional monospace count, and trailing actions.
 */
@Composable
fun PaneHeader(
    title: String,
    modifier: Modifier = Modifier,
    countText: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = WorkspaceTokens.SpacingM, vertical = WorkspaceTokens.SpacingS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WorkspaceTokens.SpacingS),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (countText != null) {
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        actions()
    }
}

/**
 * Flat macOS v0.0.10/11 style inspector section (no nested rounded gray boxes).
 */
@Composable
fun InspectorSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = WorkspaceTokens.SpacingM, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            trailing()
        }
        content()
    }
}

@Composable
fun InspectorDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = WorkspaceTokens.SpacingM),
        thickness = WorkspaceTokens.Hairline,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

/**
 * Vertically scrollable container that automatically draws a proportional right-edge scrollbar
 * and soft top/bottom edge fade whenever content overflows the viewport (e.g. when a split divider
 * shrinks the pane), ensuring clipped controls always remain unmistakably discoverable.
 */
@Composable
fun ScrollableStudioPane(
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val thumbColor = MaterialTheme.colorScheme.onSurfaceVariant
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .background(backgroundColor)
            .drawWithContent {
                drawContent()

                val maxScroll = scrollState.maxValue
                if (maxScroll > 0 && size.height > 1f) {
                    val viewportH = size.height
                    val totalContentH = viewportH + maxScroll.toFloat()

                    // Soft top/bottom edge fade signaling hidden scrollable content
                    val fadeH = 20.dp.toPx().coerceAtMost(viewportH * 0.25f)
                    if (scrollState.canScrollBackward) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(backgroundColor, Color.Transparent),
                                startY = 0f,
                                endY = fadeH,
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, fadeH),
                        )
                    }
                    if (scrollState.canScrollForward) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, backgroundColor),
                                startY = viewportH - fadeH,
                                endY = viewportH,
                            ),
                            topLeft = Offset(0f, viewportH - fadeH),
                            size = Size(size.width, fadeH),
                        )
                    }

                    // Persistent right-edge proportional scrollbar while content overflows
                    val barW = 3.5.dp.toPx()
                    val endPad = 2.5.dp.toPx()
                    val vertPad = 6.dp.toPx()
                    val trackH = (viewportH - vertPad * 2f).coerceAtLeast(16f)
                    val trackLeft = size.width - barW - endPad
                    val corner = CornerRadius(barW / 2f, barW / 2f)

                    drawRoundRect(
                        color = trackColor.copy(alpha = 0.28f),
                        topLeft = Offset(trackLeft, vertPad),
                        size = Size(barW, trackH),
                        cornerRadius = corner,
                    )

                    val minThumbH = 28.dp.toPx().coerceAtMost(trackH * 0.6f)
                    val thumbH = ((viewportH / totalContentH) * trackH).coerceIn(minThumbH, trackH)
                    val progress = (scrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                    val thumbTop = vertPad + (trackH - thumbH) * progress
                    val thumbAlpha = if (scrollState.isScrollInProgress) 0.72f else 0.42f

                    drawRoundRect(
                        color = thumbColor.copy(alpha = thumbAlpha),
                        topLeft = Offset(trackLeft, thumbTop),
                        size = Size(barW, thumbH),
                        cornerRadius = corner,
                    )
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(end = 5.dp, top = 4.dp, bottom = 8.dp),
            content = content,
        )
    }
}
