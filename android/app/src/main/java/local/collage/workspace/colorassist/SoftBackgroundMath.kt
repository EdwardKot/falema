package local.collage.workspace.colorassist

import local.collage.workspace.composition.BackgroundColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure Kotlin area-weighted 24-bin circular hue histogram background synthesizer,
 * faithfully ported from macOS v0.0.10 ColorAssist.swift.
 * Keeps dominant hue vibrant and editorial instead of averaging complementary colors to muddy gray.
 */
object SoftBackgroundMath {
    const val BIN_COUNT: Int = 24

    data class HueBin(
        val weight: Double = 0.0,
        val sinSum: Double = 0.0,
        val cosSum: Double = 0.0,
        val satSum: Double = 0.0,
        val valSum: Double = 0.0,
    )

    data class PhotoProfile(
        val bins: List<HueBin>,
        val pixelCount: Double,
        val chromaticWeight: Double,
        val meanValue: Double,
        val dominantHue: Double?, // [0, 1) if chromatic
        val dominantSaturation: Double,
    )

    data class WeightedProfile(
        val profile: PhotoProfile,
        val area: Double,
    )

    fun softBackground(items: List<WeightedProfile>): BackgroundColor? {
        if (items.isEmpty()) return null
        val totalArea = items.sumOf { if (it.area > 0.0 && it.area.isFinite()) it.area else 0.0 }

        val wArr = DoubleArray(BIN_COUNT)
        val sinArr = DoubleArray(BIN_COUNT)
        val cosArr = DoubleArray(BIN_COUNT)
        val satArr = DoubleArray(BIN_COUNT)
        var avgValue = 0.0
        var avgChromaticDensity = 0.0

        for (item in items) {
            val weight = if (totalArea > 0.0) {
                if (item.area > 0.0 && item.area.isFinite()) item.area / totalArea else 0.0
            } else {
                1.0 / items.size.toDouble()
            }
            val denom = max(1.0, item.profile.pixelCount)
            avgValue += weight * item.profile.meanValue
            avgChromaticDensity += weight * (item.profile.chromaticWeight / denom)
            val scale = weight / denom
            for (i in 0 until BIN_COUNT) {
                val src = item.profile.bins[i]
                wArr[i] += src.weight * scale
                sinArr[i] += src.sinSum * scale
                cosArr[i] += src.cosSum * scale
                satArr[i] += src.satSum * scale
            }
        }

        // Smooth circular hue histogram [0.20, 0.60, 0.20] to find strongest coherent hue family
        var peakIndex = 0
        var peakScore = -1.0
        for (i in 0 until BIN_COUNT) {
            val prev = wArr[(i + BIN_COUNT - 1) % BIN_COUNT]
            val curr = wArr[i]
            val next = wArr[(i + 1) % BIN_COUNT]
            val score = 0.20 * prev + 0.60 * curr + 0.20 * next
            if (score > peakScore) {
                peakScore = score
                peakIndex = i
            }
        }

        var clusterWeight = 0.0
        var sinSum = 0.0
        var cosSum = 0.0
        var satSum = 0.0
        for (offset in -1..1) {
            val idx = (peakIndex + offset + BIN_COUNT) % BIN_COUNT
            clusterWeight += wArr[idx]
            sinSum += sinArr[idx]
            cosSum += cosArr[idx]
            satSum += satArr[idx]
        }

        val daylight = smoothstep(0.22, 0.38, avgValue)

        // Monochrome / near-achromatic photos -> neutral warm gallery paper or deep charcoal
        val dominantSat = if (clusterWeight > 0.0) satSum / clusterWeight else 0.0
        if (avgChromaticDensity < 0.012 || clusterWeight <= 0.0 || dominantSat < 0.08) {
            val r = 0.145 + (0.937 - 0.145) * daylight
            val g = 0.145 + (0.925 - 0.145) * daylight
            val b = 0.153 + (0.910 - 0.153) * daylight
            return BackgroundColor(r, g, b)
        }

        var hue = atan2(sinSum, cosSum) / (2.0 * PI)
        if (hue < 0.0) hue += 1.0

        val lightVal = (0.82 + 0.09 * avgValue).coerceIn(0.83, 0.91)
        val lightSat = (0.14 + 0.14 * dominantSat).coerceIn(0.15, 0.26)
        val darkVal = (0.20 + 0.30 * avgValue).coerceIn(0.20, 0.30)
        val darkSat = (0.25 + 0.18 * dominantSat).coerceIn(0.26, 0.40)

        val targetVal = darkVal + (lightVal - darkVal) * daylight
        var targetSat = darkSat + (lightSat - darkSat) * daylight

        // Soften perceptually intense HSV greens slightly
        val hueDeg = hue * 360.0
        if (hueDeg > 80.0 && hueDeg < 165.0) {
            val distance = abs(hueDeg - 122.5) / 42.5
            val greenFactor = 0.80 + 0.20 * distance.coerceIn(0.0, 1.0)
            targetSat *= greenFactor
        }

        val (r, g, b) = hsbToSrgb(hue, targetSat, targetVal)
        return BackgroundColor(r, g, b)
    }

    fun analyzeArgbPixels(pixels: IntArray): PhotoProfile? {
        val wArr = DoubleArray(BIN_COUNT)
        val sinArr = DoubleArray(BIN_COUNT)
        val cosArr = DoubleArray(BIN_COUNT)
        val satArr = DoubleArray(BIN_COUNT)
        val valArr = DoubleArray(BIN_COUNT)

        var pixelCount = 0.0
        var chromaticWeight = 0.0
        var valueSum = 0.0

        for (argb in pixels) {
            val alpha = ((argb ushr 24) and 0xFF) / 255.0
            if (alpha <= 0.05) continue
            val r = ((argb ushr 16) and 0xFF) / 255.0
            val g = ((argb ushr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0

            pixelCount += alpha
            val (h, s, v) = srgbToHsb(r, g, b)
            valueSum += v * alpha

            val shadowGate = smoothstep(0.08, 0.22, v)
            val highlightGate = 1.0 - 0.55 * smoothstep(0.90, 0.99, v)
            if (s >= 0.08 && shadowGate > 0.0) {
                val w = alpha * s.pow(1.35) * shadowGate * highlightGate
                val idx = (h * BIN_COUNT).toInt().coerceIn(0, BIN_COUNT - 1)
                val angle = h * 2.0 * PI
                wArr[idx] += w
                sinArr[idx] += sin(angle) * w
                cosArr[idx] += cos(angle) * w
                satArr[idx] += s * w
                valArr[idx] += v * w
                chromaticWeight += w
            }
        }

        if (pixelCount <= 0.0) return null
        val bins = List(BIN_COUNT) { i ->
            HueBin(
                weight = wArr[i],
                sinSum = sinArr[i],
                cosSum = cosArr[i],
                satSum = satArr[i],
                valSum = valArr[i],
            )
        }

        var peakIndex = 0
        var peakWeight = -1.0
        for (i in 0 until BIN_COUNT) {
            if (wArr[i] > peakWeight) {
                peakWeight = wArr[i]
                peakIndex = i
            }
        }
        val domHue = if (peakWeight > 0.0) {
            var h = atan2(sinArr[peakIndex], cosArr[peakIndex]) / (2.0 * PI)
            if (h < 0.0) h += 1.0
            h
        } else {
            null
        }
        val domSat = if (peakWeight > 0.0) satArr[peakIndex] / peakWeight else 0.0

        return PhotoProfile(
            bins = bins,
            pixelCount = pixelCount,
            chromaticWeight = chromaticWeight,
            meanValue = valueSum / pixelCount,
            dominantHue = domHue,
            dominantSaturation = domSat,
        )
    }

    fun syntheticProfile(red: Double, green: Double, blue: Double): PhotoProfile {
        val r = (red.coerceIn(0.0, 1.0) * 255.0).toInt()
        val g = (green.coerceIn(0.0, 1.0) * 255.0).toInt()
        val b = (blue.coerceIn(0.0, 1.0) * 255.0).toInt()
        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        return analyzeArgbPixels(intArrayOf(argb))!!
    }

    private fun srgbToHsb(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val v = maxC
        val s = if (maxC > 0.0) delta / maxC else 0.0
        var h = 0.0
        if (delta > 0.0) {
            h = when (maxC) {
                r -> ((g - b) / delta) % 6.0
                g -> (b - r) / delta + 2.0
                else -> (r - g) / delta + 4.0
            }
            h /= 6.0
            if (h < 0.0) h += 1.0
        }
        return Triple(h, s, v)
    }

    private fun hsbToSrgb(hue: Double, saturation: Double, brightness: Double): Triple<Double, Double, Double> {
        val h = (((hue % 1.0) + 1.0) % 1.0) * 6.0
        val c = brightness * saturation
        val x = c * (1.0 - abs((h % 2.0) - 1.0))
        val m = brightness - c
        val (r1, g1, b1) = when (h.toInt()) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return Triple(r1 + m, g1 + m, b1 + m)
    }

    private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}
