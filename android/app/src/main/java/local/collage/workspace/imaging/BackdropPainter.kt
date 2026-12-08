package local.collage.workspace.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import local.collage.workspace.colorassist.OkLab
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a [CanvasBackdrop] as a clean, texture-free soft gradient, matching macOS `BackdropRenderer`:
 * 1. A linear gradient along `angle`, its stops interpolated in OKLab (smootherstep per segment).
 * 2. Soft radial light glows with a Gaussian-like falloff that reaches zero at the rim.
 * 3. 智能填充's edge light ([SmartLightField]) when the spec carries one and its photos are placed;
 *    then the backdrop is rendered once into a cached bitmap (at most [PREVIEW_MAX_PIXELS] or
 *    [EXPORT_MAX_PIXELS] on the long side, like macOS) and scaled into the bounds.
 * Preview, staging thumbnails and export all draw through here, so they share the same colours.
 */
object BackdropPainter {
    private const val LINEAR_SAMPLES = 32
    private const val GLOW_SAMPLES = 16
    const val PREVIEW_MAX_PIXELS = 480
    const val EXPORT_MAX_PIXELS = 1536

    private data class LitKey(val spec: CanvasBackdrop, val width: Int, val height: Int, val frames: List<Int>)

    private val litCache = object : LruCache<LitKey, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: LitKey, value: Bitmap): Int = value.byteCount
    }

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

    /**
     * [lightFrames] are the photo frames of `spec.light`'s sources (canvas pixels), as
     * [CanvasBackdrop.lightFrames] resolves them; with [canvasSize] they turn on the edge light.
     */
    fun draw(
        canvas: Canvas,
        bounds: RectF,
        spec: CanvasBackdrop,
        canvasSize: PixelSize? = null,
        lightFrames: List<RectD?> = emptyList(),
        maxPixels: Int = PREVIEW_MAX_PIXELS,
    ) {
        if (!spec.isValid || bounds.width() <= 0f || bounds.height() <= 0f) return
        if (spec.light != null && canvasSize != null && lightFrames.any { it != null }) {
            val lit = litBitmap(spec, canvasSize, lightFrames, maxPixels)
            if (lit != null) {
                canvas.drawBitmap(lit, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
                return
            }
        }
        drawGradient(canvas, bounds, spec)
    }

    private fun litBitmap(spec: CanvasBackdrop, canvasSize: PixelSize, frames: List<RectD?>, maxPixels: Int): Bitmap? {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return null
        val longest = max(canvasSize.width, canvasSize.height)
        val scale = if (longest > maxPixels) maxPixels.toDouble() / longest else 1.0
        val width = max(8, (canvasSize.width * scale).roundToInt())
        val height = max(8, (canvasSize.height * scale).roundToInt())
        val key = LitKey(
            spec, width, height,
            frames.flatMap { frame ->
                if (frame == null) listOf(-1) else listOf(frame.x, frame.y, frame.width, frame.height).map { it.roundToInt() }
            },
        )
        synchronized(litCache) { litCache.get(key) }?.let { return it }
        val field = SmartLightField.build(spec, frames, canvasSize) ?: return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.SRGB))
        drawGradient(Canvas(bitmap), RectF(0f, 0f, width.toFloat(), height.toFloat()), spec)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        field.apply(pixels, width, height)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        synchronized(litCache) { litCache.put(key, bitmap) }
        return bitmap
    }

    private fun drawGradient(canvas: Canvas, bounds: RectF, spec: CanvasBackdrop) {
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
