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
 */
@Composable
fun AssetImage(
    assetId: String,
    imageCache: PreviewImageCache,
    maxSidePx: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    var bitmap by remember(assetId, maxSidePx) {
        mutableStateOf<Bitmap?>(imageCache.getCached(assetId, maxSidePx, software = false))
    }

    LaunchedEffect(assetId, maxSidePx) {
        if (bitmap == null) {
            bitmap = imageCache.load(assetId, maxSidePx, software = false)
        }
    }

    val loaded = bitmap != null
    val alpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(durationMillis = WorkspaceMotion.GentleMs),
        label = "assetImageFade",
    )

    Box(modifier = modifier) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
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
