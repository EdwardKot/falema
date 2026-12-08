package local.collage.workspace.pairingassist

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure-Kotlin near-duplicate check (burst frames, the same shot re-exported), standing in for the
 * Vision feature-print distance macOS uses in `PhotoPairing.duplicateDistance`. No ML model.
 *
 * Two photos count as the same shot only when their 16 × 16 luminance structure is almost perfectly
 * correlated *and* their 12 × 12 colour layout barely differs. Calibrated on a real 52-photo travel
 * set: a 14-second burst pair scores correlation 0.96 / colour difference 0.06, while the closest
 * genuinely different shot (same golden hour, different subject) scores 0.88 / 0.11. A global
 * measure like this cannot see past re-framing, so duplicates with a moved camera can slip through.
 */
object NearDuplicate {
    private const val LUMA_GRID = 16
    private const val COLOR_GRID = 12
    const val MIN_CORRELATION = 0.93f
    const val MAX_COLOR_DIFFERENCE = 0.09f

    class Signature internal constructor(
        internal val luma: FloatArray,
        internal val color: FloatArray,
    )

    fun signature(argb: IntArray, width: Int, height: Int): Signature? {
        if (width < LUMA_GRID || height < LUMA_GRID || argb.size < width * height) return null
        val luma = FloatArray(LUMA_GRID * LUMA_GRID)
        boxAverage(argb, width, height, LUMA_GRID) { cell, r, g, b ->
            luma[cell] = (0.2126 * r + 0.7152 * g + 0.0722 * b).toFloat()
        }
        val mean = luma.average()
        var variance = 0.0
        for (v in luma) variance += (v - mean) * (v - mean)
        val sd = sqrt(variance / luma.size).coerceAtLeast(1e-6)
        for (i in luma.indices) luma[i] = ((luma[i] - mean) / sd).toFloat()

        val color = FloatArray(COLOR_GRID * COLOR_GRID * 3)
        boxAverage(argb, width, height, COLOR_GRID) { cell, r, g, b ->
            color[cell * 3] = (r / 255.0).toFloat()
            color[cell * 3 + 1] = (g / 255.0).toFloat()
            color[cell * 3 + 2] = (b / 255.0).toFloat()
        }
        return Signature(luma, color)
    }

    /** Pearson correlation of luminance structure, −1…1. */
    fun correlation(a: Signature, b: Signature): Float {
        var sum = 0.0
        for (i in a.luma.indices) sum += a.luma[i] * b.luma[i]
        return (sum / a.luma.size).toFloat()
    }

    /** Mean absolute RGB difference of the colour layout, 0…1. */
    fun colorDifference(a: Signature, b: Signature): Float {
        var sum = 0.0
        for (i in a.color.indices) sum += abs(a.color[i] - b.color[i])
        return (sum / a.color.size).toFloat()
    }

    fun isNearDuplicate(a: Signature?, b: Signature?): Boolean =
        a != null && b != null &&
            correlation(a, b) >= MIN_CORRELATION &&
            colorDifference(a, b) <= MAX_COLOR_DIFFERENCE

    private inline fun boxAverage(
        argb: IntArray,
        width: Int,
        height: Int,
        grid: Int,
        store: (cell: Int, r: Double, g: Double, b: Double) -> Unit,
    ) {
        for (gy in 0 until grid) {
            val y0 = gy * height / grid
            val y1 = maxOf(y0 + 1, (gy + 1) * height / grid)
            for (gx in 0 until grid) {
                val x0 = gx * width / grid
                val x1 = maxOf(x0 + 1, (gx + 1) * width / grid)
                var r = 0.0
                var g = 0.0
                var b = 0.0
                var count = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val c = argb[y * width + x]
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                }
                store(gy * grid + gx, r / count, g / count, b / count)
            }
        }
    }
}
