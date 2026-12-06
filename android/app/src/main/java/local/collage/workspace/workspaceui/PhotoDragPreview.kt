package local.collage.workspace.workspaceui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.imaging.PreviewImageCache
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.PhotoDragPreview(session: PhotoDragSession, imageCache: PreviewImageCache) {
    val source = session.source?.takeIf { session.showsLiftedPhoto } ?: return
    val removesPhoto = session.removesPhoto
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val width = 112.dp
    val height = width / source.aspectRatio.coerceIn(0.6f, 1.8f)
    val anchor = with(density) { Offset(width.toPx() / 2f, height.toPx() / 2f + 12.dp.toPx()) }
    val shape = RoundedCornerShape(WorkspaceTokens.ThumbRadius)
    Box(
        modifier = Modifier
            .matchParentSize()
            .onGloballyPositioned { rootOrigin = it.positionInRoot() },
    ) {
        Column(
            modifier = Modifier.offset {
                val topLeft = session.pointer - rootOrigin - anchor
                IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt())
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width, height)
                    .alpha(if (removesPhoto) 0.68f else 0.88f)
                    .shadow(16.dp, shape)
                    .clip(shape)
                    .border(1.5.dp, if (removesPhoto) MaterialTheme.colorScheme.error else Color.White, shape)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                AssetImage(
                    assetId = source.assetId,
                    imageCache = imageCache,
                    maxSidePx = PreviewImageCache.THUMBNAIL_MAX_PX,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (removesPhoto) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(WorkspaceTokens.PillRadius),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Text(
                        text = "松手移出",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
