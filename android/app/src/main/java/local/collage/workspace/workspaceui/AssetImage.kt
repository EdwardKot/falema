package local.collage.workspace.workspaceui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import local.collage.workspace.designsystem.WorkspaceMotion
import local.collage.workspace.imaging.PreviewImageCache

/**
 * Hardware-accelerated image renderer with gentle 140ms decode fade-in and zero re-decode on relayout.
 * A cache hit renders on frame 0 with no fade. When [placeholderMaxSidePx] is given, an already
 * cached smaller decode (e.g. the 360px library thumbnail) stands in until the full size arrives,
 * so canvas slots never flash a gray block (mirrors macOS AssetImageView).
 */
@Composable
fun AssetImage(
    assetId: String,
    imageCache: PreviewImageCache,
    maxSidePx: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    placeholderMaxSidePx: Int? = null,
) {
    var bitmap by remember(assetId, maxSidePx) {
        mutableStateOf<Bitmap?>(imageCache.getCached(assetId, maxSidePx, software = false))
    }
    val placeholder = remember(assetId, placeholderMaxSidePx) {
        placeholderMaxSidePx?.let { imageCache.getCached(assetId, it, software = false) }
    }

    LaunchedEffect(assetId, maxSidePx) {
        if (bitmap == null) {
            bitmap = imageCache.load(assetId, maxSidePx, software = false)
        }
    }

    val shown = bitmap?.takeUnless { it.isRecycled } ?: placeholder?.takeUnless { it.isRecycled }
    val loaded = shown != null
    val alpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(durationMillis = WorkspaceMotion.GentleMs),
        label = "assetImageFade",
    )

    Box(modifier = modifier) {
        val bmp = shown
        if (bmp != null) {
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(alpha),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
            )
        }
    }
}
