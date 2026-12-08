package local.collage.workspace.imaging

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Seamless, aspect-preserving tileable procedural paper textures shared across
 * GPU preview (AGSL RuntimeShader) and export rasterization (cached BitmapShader),
 * aligned 1:1 with macOS CanvasPaper.swift.
 */
object CanvasPaper {
    const val TILE_SIZE: Int = 512

    private val fineTile: Bitmap by lazy {
        makePeriodicTile(side = TILE_SIZE) { u, v ->
            val fineTooth = periodicNoise(u, v, 256, 256, 0x00fe1284u)
            val mediumTooth = periodicNoise(u, v, 128, 128, 0x0073a1b9u)
            val undulation = periodicNoise(u, v, 16, 16, 0x0019d042u)
            fineTooth * 12.0 + mediumTooth * 7.0 + undulation * 4.0
        }
    }

    private val cottonTile: Bitmap by lazy {
        makePeriodicTile(side = TILE_SIZE) { u, v ->
            val cloudLow = periodicNoise(u, v, 8, 8, 0x00b01d01u)
            val cloudMid = periodicNoise(u, v, 24, 24, 0x00b01d02u)
            val fibers = periodicNoise(u, v, 16, 96, 0x00b01d03u)
            val crossFibers = periodicNoise(u, v, 64, 16, 0x00b01d04u)
            val tooth = periodicNoise(u, v, 192, 192, 0x00b01d05u)
            cloudLow * 10.0 + cloudMid * 9.0 + fibers * 7.0 + crossFibers * 4.5 + tooth * 9.0
        }
    }

    private val laidTile: Bitmap by lazy {
        makePeriodicTile(side = TILE_SIZE) { u, v ->
            val wobble = periodicNoise(u, v, 8, 8, 0x00ca7101u) * 0.0025
            val ribs = sin((v + wobble) * 2.0 * PI * 128.0)
            val chainWave = max(0.0, cos(u * 2.0 * PI * 8.0)).pow(14.0)
            val pulp = periodicNoise(u, v, 32, 32, 0x00ca7102u)
            val tooth = periodicNoise(u, v, 256, 256, 0x00ca7103u)
            ribs * 14.0 - chainWave * 11.0 + pulp * 5.0 + tooth * 7.0
        }
    }

    fun textureBitmap(material: CanvasMaterial): Bitmap? = when (material) {
        CanvasMaterial.Plain -> null
        CanvasMaterial.Paper -> fineTile
        CanvasMaterial.Cotton -> cottonTile
        CanvasMaterial.Laid -> laidTile
    }

    /**
     * Draws the solid background (or the soft [backdrop] gradient) + seamless tiled paper grain on an
     * Android Canvas. Used by export, and by the preview whenever a backdrop is shown.
     * [textureScale] maps output pixels to drawn pixels so grain density matches export.
     */
    fun drawBackground(
        canvas: Canvas,
        bounds: RectF,
        background: BackgroundColor,
        material: CanvasMaterial,
        strength: Double,
        backdrop: CanvasBackdrop? = null,
        textureScale: Float = 1f,
        canvasSize: PixelSize? = null,
        lightFrames: List<RectD?> = emptyList(),
        backdropMaxPixels: Int = BackdropPainter.PREVIEW_MAX_PIXELS,
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = background.toAndroidColorInt()
            style = Paint.Style.FILL
        }
        canvas.drawRect(bounds, bgPaint)
        if (backdrop != null) {
            BackdropPainter.draw(canvas, bounds, backdrop, canvasSize, lightFrames, backdropMaxPixels)
        }

        val alpha = strength.coerceIn(0.0, 1.0)
        val tile = textureBitmap(material)
        if (tile == null || alpha <= 0.001) return

        val texturePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                if (textureScale != 1f) {
                    setLocalMatrix(Matrix().apply { setScale(textureScale, textureScale) })
                }
            }
            this.alpha = (alpha * 255.0).roundToInt().coerceIn(0, 255)
        }
        canvas.drawRect(bounds, texturePaint)
    }

    /**
     * Creates an Android 17 AGSL RuntimeShader for zero-allocation GPU real-time paper texture preview,
     * sampling in output canvas pixel coordinates via [canvasScale] so grain density matches export 1:1.
     */
    fun createPreviewShader(
        background: BackgroundColor,
        material: CanvasMaterial,
        strength: Float,
        canvasScale: Float = 1f,
    ): RuntimeShader {
        val shader = RuntimeShader(AGSL_PAPER_SHADER)
        shader.setFloatUniform(
            "uBaseColor",
            background.red.toFloat(),
            background.green.toFloat(),
            background.blue.toFloat(),
        )
        val mode = when (material) {
            CanvasMaterial.Plain -> 0f
            CanvasMaterial.Paper -> 1f
            CanvasMaterial.Cotton -> 2f
            CanvasMaterial.Laid -> 3f
        }
        shader.setFloatUniform("uMode", mode)
        shader.setFloatUniform("uStrength", strength.coerceIn(0f, 1f))
        shader.setFloatUniform("uCanvasScale", canvasScale.coerceIn(0.05f, 4f))
        return shader
    }

    private fun makePeriodicTile(
        side: Int,
        sample: (u: Double, v: Double) -> Double,
    ): Bitmap {
        val pixels = IntArray(side * side)
        val invSide = 1.0 / side.toDouble()
        var idx = 0
        for (y in 0 until side) {
            val v = y * invSide
            for (x in 0 until side) {
                val u = x * invSide
                val signed = sample(u, v).roundToInt()
                val opacity = abs(signed).coerceIn(0, 255)
                val channel = if (signed >= 0) 255 else 0
                pixels[idx++] = Color.argb(opacity, channel, channel, channel)
            }
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    }

    private fun periodicNoise(u: Double, v: Double, periodX: Int, periodY: Int, seed: UInt): Double {
        val fx = u * periodX.toDouble()
        val fy = v * periodY.toDouble()
        val ix = floor(fx).toInt()
        val iy = floor(fy).toInt()
        val tx = fx - ix.toDouble()
        val ty = fy - iy.toDouble()
        val sx = tx * tx * (3.0 - 2.0 * tx)
        val sy = ty * ty * (3.0 - 2.0 * ty)

        val x0 = ((ix % periodX) + periodX) % periodX
        val x1 = (x0 + 1) % periodX
        val y0 = ((iy % periodY) + periodY) % periodY
        val y1 = (y0 + 1) % periodY

        val n00 = latticeHash(x0, y0, seed)
        val n10 = latticeHash(x1, y0, seed)
        val n01 = latticeHash(x0, y1, seed)
        val n11 = latticeHash(x1, y1, seed)

        val nx0 = n00 + (n10 - n00) * sx
        val nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    private fun latticeHash(x: Int, y: Int, seed: UInt): Double {
        var h = seed xor (x.toUInt() * 0x9e3779b1u) xor (y.toUInt() * 0x85ebca77u)
        h = h xor (h shr 15)
        h *= 0x2c1b3c6du
        h = h xor (h shr 12)
        h *= 0x297a2d39u
        h = h xor (h shr 15)
        return ((h and 0x00ffffffu).toDouble() / 16777215.0) * 2.0 - 1.0
    }

    private const val AGSL_PAPER_SHADER = """
        uniform float3 uBaseColor;
        uniform float uMode;
        uniform float uStrength;
        uniform float uCanvasScale;

        float hash12(float2 p) {
            float3 p3 = fract(float3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z) * 2.0 - 1.0;
        }

        float valueNoise(float2 uv, float2 period, float seedOffset) {
            float2 f = uv * period;
            float2 i = floor(f);
            float2 t = fract(f);
            float2 s = t * t * (3.0 - 2.0 * t);
            float2 i0 = mod(i, period);
            float2 i1 = mod(i + 1.0, period);
            float n00 = hash12(i0 + seedOffset);
            float n10 = hash12(float2(i1.x, i0.y) + seedOffset);
            float n01 = hash12(float2(i0.x, i1.y) + seedOffset);
            float n11 = hash12(i1 + seedOffset);
            return mix(mix(n00, n10, s.x), mix(n01, n11, s.x), s.y);
        }

        half4 main(float2 fragCoord) {
            if (uMode < 0.5 || uStrength <= 0.001) {
                return half4(half3(uBaseColor), 1.0);
            }
            float2 canvasPx = fragCoord / max(uCanvasScale, 0.12);
            float2 uv = fract(canvasPx / 512.0);
            float signedVal = 0.0;
            if (uMode < 1.5) {
                // Fine rag tooth + subtle undulation
                signedVal = valueNoise(uv, float2(256.0, 256.0), 1.0) * 12.0
                          + valueNoise(uv, float2(128.0, 128.0), 17.0) * 7.0
                          + valueNoise(uv, float2(16.0, 16.0), 37.0) * 4.0;
            } else if (uMode < 2.5) {
                // Cotton pulp + organic fibers + fine tooth
                signedVal = valueNoise(uv, float2(8.0, 8.0), 5.0) * 10.0
                          + valueNoise(uv, float2(24.0, 24.0), 23.0) * 9.0
                          + valueNoise(uv, float2(16.0, 96.0), 41.0) * 7.0
                          + valueNoise(uv, float2(64.0, 16.0), 67.0) * 4.5
                          + valueNoise(uv, float2(192.0, 192.0), 89.0) * 9.0;
            } else {
                // Archival laid ribs + vertical chain lines + fine tooth
                float wobble = valueNoise(uv, float2(8.0, 8.0), 11.0) * 0.0025;
                float ribs = sin((uv.y + wobble) * 6.2831853 * 128.0);
                float chainWave = pow(max(0.0, cos(uv.x * 6.2831853 * 8.0)), 14.0);
                signedVal = ribs * 14.0 - chainWave * 11.0
                          + valueNoise(uv, float2(32.0, 32.0), 29.0) * 5.0
                          + valueNoise(uv, float2(256.0, 256.0), 53.0) * 7.0;
            }
            float a = clamp(abs(signedVal) / 255.0, 0.0, 1.0) * uStrength;
            float3 target = signedVal >= 0.0 ? float3(1.0) : float3(0.0);
            float3 rgb = mix(uBaseColor, target, a);
            return half4(half3(rgb), 1.0);
        }
    """
}

fun BackgroundColor.toAndroidColorInt(): Int = Color.rgb(
    (red.coerceIn(0.0, 1.0) * 255.0).roundToInt(),
    (green.coerceIn(0.0, 1.0) * 255.0).roundToInt(),
    (blue.coerceIn(0.0, 1.0) * 255.0).roundToInt(),
)
