package local.collage.workspace.imaging

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import local.collage.workspace.colorassist.OkLab
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a [CanvasBackdrop] as a clean, texture-free soft gradient, matching macOS `BackdropRenderer`:
 * 1. A linear gradient along `angle`, its stops interpolated in OKLab (smootherstep per segment).
 * 2. Soft radial light glows with a Gaussian-like falloff that reaches zero at the rim.
 * Preview, staging thumbnails and export all draw through here, so they share the same colours.
 */
object BackdropPainter {
    private const val LINEAR_SAMPLES = 32
    private const val GLOW_SAMPLES = 16

    /** sRGB colour ints of the OKLab-interpolated gradient. */
    fun gradientColors(spec: CanvasBackdrop): IntArray {
        val labs = spec.stops.map(OkLab::of)
        return IntArray(LINEAR_SAMPLES) { index ->
            val t = index.toDouble() / (LINEAR_SAMPLES - 1)
            val scaled = t * (labs.size - 1)
            val lower = min(labs.size - 2, scaled.toInt())
            val local = scaled - lower
            val eased = local * local * local * (local * (local * 6 - 15) + 10)
            argb(labs[lower].mixed(labs[lower + 1], eased).srgb, 1.0)
        }
    }

    fun draw(canvas: Canvas, bounds: RectF, spec: CanvasBackdrop) {
        if (!spec.isValid || bounds.width() <= 0f || bounds.height() <= 0f) return
        val width = bounds.width().toDouble()
        val height = bounds.height().toDouble()
        val dx = cos(spec.angle)
        val dy = sin(spec.angle)
        // Endpoints span the projected canvas so both corners land on the outer stops.
        val half = (abs(width * dx) + abs(height * dy)) / 2.0
        val cx = bounds.left + width / 2.0
        val cy = bounds.top + height / 2.0
        val positions = FloatArray(LINEAR_SAMPLES) { it.toFloat() / (LINEAR_SAMPLES - 1) }
        val linear = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                (cx - dx * half).toFloat(), (cy - dy * half).toFloat(),
                (cx + dx * half).toFloat(), (cy + dy * half).toFloat(),
                gradientColors(spec), positions, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(bounds, linear)

        val shortSide = min(width, height)
        for (glow in spec.blobs) {
            if (glow.opacity <= 0.0) continue
            val radius = (glow.radius * shortSide).toFloat()
            if (radius <= 0f) continue
            val glowPositions = FloatArray(GLOW_SAMPLES) { it.toFloat() / (GLOW_SAMPLES - 1) }
            val colors = IntArray(GLOW_SAMPLES) { index ->
                val t = index.toDouble() / (GLOW_SAMPLES - 1)
                argb(glow.color, glow.opacity * exp(-4.2 * t * t) * (1 - t * t))
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(
                    (bounds.left + glow.x * width).toFloat(), (bounds.top + glow.y * height).toFloat(),
                    radius, colors, glowPositions, Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(bounds, paint)
        }
    }

    private fun argb(color: BackgroundColor, alpha: Double): Int {
        fun channel(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0).roundToInt()
        return (channel(alpha) shl 24) or (channel(color.red) shl 16) or
            (channel(color.green) shl 8) or channel(color.blue)
    }
}
