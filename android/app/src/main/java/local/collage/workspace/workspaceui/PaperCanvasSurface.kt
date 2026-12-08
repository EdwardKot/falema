package local.collage.workspace.workspaceui

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.imaging.CanvasPaper
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD

fun BackgroundColor.toComposeColor(): Color = Color(
    red = red.toFloat().coerceIn(0f, 1f),
    green = green.toFloat().coerceIn(0f, 1f),
    blue = blue.toFloat().coerceIn(0f, 1f),
    alpha = 1f,
)

/**
 * Physical paper surface with Android 17 AGSL RuntimeShader paper grain (or the soft backdrop
 * gradient) and 3-layer elevation.
 * Owned by workspaceui (consuming imaging.CanvasPaper) so designsystem remains pure UI primitives.
 */
@Composable
fun PaperCanvasSurface(
    background: BackgroundColor,
    material: CanvasMaterial,
    strength: Double,
    modifier: Modifier = Modifier,
    backdrop: CanvasBackdrop? = null,
    elevation: Dp = 14.dp,
    cornerRadius: Dp = 2.dp,
    canvasScale: Float = 1f,
    /** Output canvas size and the backdrop's light-source frames (see [CanvasBackdrop.lightFrames]). */
    canvasSize: PixelSize? = null,
    lightFrames: List<RectD?> = emptyList(),
    content: @Composable BoxScope.() -> Unit = {},
) {
    val isDarkTheme = isSystemInDarkTheme()
    val shape = RoundedCornerShape(cornerRadius)
    val hairlineBorderColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.11f)
    }
    val agslPaint = remember(background, material, strength, canvasScale, backdrop) {
        if (backdrop != null || material == CanvasMaterial.Plain || strength <= 0.001) {
            null
        } else {
            Paint().apply {
                shader = CanvasPaper.createPreviewShader(
                    background = background,
                    material = material,
                    strength = strength.toFloat(),
                    canvasScale = canvasScale,
                )
            }
        }
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (isDarkTheme) 0.55f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (isDarkTheme) 0.65f else 0.22f),
            )
            .clip(shape)
            .background(background.toComposeColor())
            .border(WorkspaceTokens.Hairline, hairlineBorderColor, shape),
    ) {
        if (backdrop != null) {
            // Same drawing path as export: gradient, glow, then the tiled grain at output density.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas ->
                    CanvasPaper.drawBackground(
                        canvas = canvas.nativeCanvas,
                        bounds = RectF(0f, 0f, size.width, size.height),
                        background = background,
                        material = material,
                        strength = strength,
                        backdrop = backdrop,
                        textureScale = canvasScale,
                        canvasSize = canvasSize,
                        lightFrames = lightFrames,
                    )
                }
            }
        } else if (agslPaint != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, agslPaint)
                }
            }
        }
        content()
    }
}
