package local.collage.workspace.imaging

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure ISO 21496-1 / Android Gainmap remapping math (no Android framework dependency so JVM testable).
 * Re-normalizes per-photo HDR gainmap samples from each photo's (ratioMin, ratioMax, gamma)
 * into a unified page-level headroom space [1.0, pageRatioMax] with gamma = 1.0,
 * preventing lower-headroom HDR photos from blowing out when paired with higher-headroom HDR photos.
 */
object HdrGainmapRemap {
    private val LN2 = ln(2.0)

    /**
     * Builds a 256-entry lookup table mapping an 8-bit source gainmap channel value [0..255]
     * into the unified page gainmap channel value [0..255] for `pageRatioMin = 1.0`, `pageGamma = 1.0`.
     */
    fun buildChannelLut(
        srcRatioMin: Float,
        srcRatioMax: Float,
        srcGamma: Float,
        pageRatioMax: Float,
    ): IntArray {
        val lut = IntArray(256)
        val safePageMax = pageRatioMax.toDouble().coerceAtLeast(1.0001)
        val logPageMax = ln(safePageMax) / LN2
        val safeSrcMin = srcRatioMin.toDouble().coerceAtLeast(1e-4)
        val safeSrcMax = srcRatioMax.toDouble().coerceAtLeast(safeSrcMin)
        val logSrcMin = ln(safeSrcMin) / LN2
        val logSrcMax = ln(safeSrcMax) / LN2
        val invGamma = if (srcGamma.isFinite() && srcGamma > 1e-4f) 1.0 / srcGamma.toDouble() else 1.0

        for (v in 0..255) {
            val g = v / 255.0
            val recovery = if (g <= 0.0) 0.0 else g.pow(invGamma)
            val logBoost = logSrcMin * (1.0 - recovery) + logSrcMax * recovery
            val normalized = (logBoost / logPageMax).coerceIn(0.0, 1.0)
            lut[v] = (normalized * 255.0).roundToInt().coerceIn(0, 255)
        }
        return lut
    }

    /**
     * Remaps a single ARGB_8888 pixel using precomputed per-channel LUTs.
     */
    fun remapPixel(argb: Int, lutR: IntArray, lutG: IntArray, lutB: IntArray): Int {
        val r = lutR[(argb ushr 16) and 0xFF]
        val g = lutG[(argb ushr 8) and 0xFF]
        val b = lutB[argb and 0xFF]
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
