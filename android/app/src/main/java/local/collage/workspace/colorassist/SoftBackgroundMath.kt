package local.collage.workspace.colorassist

import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Per-photo colour profile (hue histogram for smart pairing, lightness histogram and grade cast for
 * the backdrop) and the tone-on-tone gallery mat, ported from macOS `ColorAssist.swift`.
 */
object SoftBackgroundMath {
    const val BIN_COUNT: Int = 24
    const val LIGHTNESS_BINS: Int = 32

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
        /** OKLab lightness histogram ([LIGHTNESS_BINS] buckets over 0..1), normalized to sum 1. */
        val lightness: List<Double>,
        /** The grade's colour cast: mean OKLab a/b of mid-tones, vivid accents down-weighted. */
        val castA: Double,
        val castB: Double,
        /** How much of the photo counted toward the cast (0..1). */
        val castWeight: Double,
        /** Edge strips for 智能填充's light; [ColorAssistEngine] samples them from an aspect-correct thumbnail. */
        val edges: EdgeStrips,
    )

    data class WeightedProfile(
        val profile: PhotoProfile,
        val area: Double,
    )

    /** Where one analysed photo sits, so its edge light can be anchored to it. */
    data class LightPlacement(
        val photo: String,
        val frame: RectD,
    )

    data class BackdropResult(
        /** Muted solid stand-in (the gradient's middle stop). */
        val color: BackgroundColor,
        val backdrop: CanvasBackdrop,
    )

    /**
     * Tone-on-tone gallery mat (pure local, deterministic, texture-free).
     *
     * A good mat recedes: it shares the photographs' grade instead of repeating their loudest
     * accent, and it sits outside their tonal range instead of in the muddy middle.
     * 1. Hue and strength come from the grade's colour cast (mid-tones, accents down-weighted), so
     *    teal-graded streets get slate, golden hour gets warm paper, black-and-white gets neutral.
     * 2. Light mat sits just above the photos' highlights; dark mat sits just above their shadows.
     *    Low-key sets default dark.
     * 3. One hue only, very low chroma, a gentle light fall-off and one soft glow.
     * 4. 智能填充: with [placements] (aligned with [items]) and [canvas], each placed photo's edge colours
     *    spill into the margin around it as light ([CanvasBackdrop.SmartLight]). The more neighbouring
     *    photos clash, the more neutral the mat (−70 % chroma at full clash).
     */
    fun adaptiveBackdrop(
        items: List<WeightedProfile>,
        placements: List<LightPlacement?> = emptyList(),
        canvas: PixelSize? = null,
    ): BackdropResult? {
        if (items.isEmpty()) return null
        val totalArea = items.sumOf { if (it.area > 0.0 && it.area.isFinite()) it.area else 0.0 }
        val histogram = DoubleArray(LIGHTNESS_BINS)
        var sumA = 0.0
        var sumB = 0.0
        var castWeight = 0.0
        for (item in items) {
            val area = if (item.area > 0.0 && item.area.isFinite()) item.area else 0.0
            val weight = if (totalArea > 0.0) area / totalArea else 1.0 / items.size
            item.profile.lightness.forEachIndexed { index, share ->
                if (index < LIGHTNESS_BINS) histogram[index] += share * weight
            }
            val castShare = weight * item.profile.castWeight
            sumA += item.profile.castA * castShare
            sumB += item.profile.castB * castShare
            castWeight += castShare
        }
        val castA = if (castWeight > 0.0) sumA / castWeight else 0.0
        val castB = if (castWeight > 0.0) sumB / castWeight else 0.0

        val shadows = percentile(0.10, histogram)
        val median = percentile(0.50, histogram)
        val highlights = percentile(0.92, histogram)
        val dark = median < 0.32

        val placed = ArrayList<Pair<String, EdgeStrips.Placed>>()
        if (canvas != null && canvas.width > 0 && canvas.height > 0) {
            items.zip(placements).forEach { (item, placement) ->
                if (placement == null || placement.frame.width < 1 || placement.frame.height < 1) return@forEach
                placed += placement.photo to EdgeStrips.Placed(item.profile.edges, placement.frame)
            }
        }
        val conflict = if (canvas != null) EdgeStrips.conflict(placed.map { it.second }, canvas) else 0.0
        val keepChroma = 1 - 0.7 * conflict

        val shared = EdgeStrips.sharedHue(placed.map { it.second.strips })
        val castChroma = max(if (shared == null) 0.0 else 0.012, sqrt(castA * castA + castB * castB))
        val castHue = shared ?: OkLab(0.5, castA, castB).hueDegrees
        val neutral = castChroma < 0.004
        // Pale tints of orange-red read as pink and of cyan as mint; real mats are warm paper or
        // blue-grey, so the light variant leans toward the nearer of those two hues.
        val hue = if (dark) castHue else paperHue(castHue)

        val lit: OkLab
        val base: OkLab
        val deep: OkLab
        val glow: OkLab
        val glowOpacity: Double
        if (dark) {
            val l = (shadows + 0.11).coerceIn(0.16, 0.25)
            val chroma = if (neutral) 0.0 else (0.45 * castChroma + 0.003).coerceIn(0.005, 0.020) * keepChroma
            lit = OkLab.lch(l + 0.03, chroma * 0.95, hue)
            base = OkLab.lch(l, chroma, hue)
            deep = OkLab.lch(max(0.09, l - 0.05), chroma * 1.1, hue)
            glow = OkLab.lch(l + 0.07, chroma * 0.9, hue)
            glowOpacity = 0.22
        } else {
            val l = (highlights + 0.02).coerceIn(0.935, 0.965)
            val chroma = if (neutral) 0.0 else (0.55 * castChroma + 0.004).coerceIn(0.006, 0.024) * keepChroma
            lit = OkLab.lch(min(0.985, l + 0.018), chroma * 0.7, hue)
            base = OkLab.lch(l, chroma, hue)
            deep = OkLab.lch(l - 0.035, chroma * 1.15, hue)
            glow = OkLab.lch(0.99, chroma * 0.3, hue)
            glowOpacity = 0.4
        }

        val light = if (placed.isEmpty()) null else CanvasBackdrop.SmartLight(
            dark = dark,
            reach = 0.28,
            strength = 0.55,
            harmony = 0.22,
            seam = 1.0,
            conflict = conflict,
            keyHue = if (neutral) null else castHue,
            sources = placed.take(16).map { (photo, item) ->
                CanvasBackdrop.SmartLight.Source(
                    photo = photo,
                    top = item.strips.top.map { it.srgb },
                    bottom = item.strips.bottom.map { it.srgb },
                    left = item.strips.left.map { it.srgb },
                    right = item.strips.right.map { it.srgb },
                )
            },
        )
        val backdrop = CanvasBackdrop(
            stops = listOf(lit.srgb, base.srgb, deep.srgb),
            angle = 62.0 * PI / 180.0,
            blobs = listOf(
                CanvasBackdrop.Glow(x = 0.2, y = 0.04, radius = 1.0, color = glow.srgb, opacity = glowOpacity),
            ),
            light = light,
        )
        return BackdropResult(color = base.srgb, backdrop = backdrop)
    }

    /** Pulls a light mat's hue 65 % toward warm paper (78°) or blue-grey (240°) when within 80°. */
    fun paperHue(hue: Double): Double {
        var best = hue
        var bestDistance = Double.POSITIVE_INFINITY
        for (anchor in doubleArrayOf(78.0, 240.0)) {
            var delta = (anchor - hue) % 360.0
            if (delta > 180.0) delta -= 360.0
            if (delta < -180.0) delta += 360.0
            if (abs(delta) > 80.0 || abs(delta) >= bestDistance) continue
            bestDistance = abs(delta)
            best = hue + 0.65 * delta
        }
        return (best + 360.0) % 360.0
    }

    /** Lightness at which the cumulative histogram reaches [fraction] (bucket-interpolated). */
    fun percentile(fraction: Double, histogram: DoubleArray): Double {
        val total = histogram.sum()
        if (total <= 0.0) return 0.5
        val target = fraction * total
        var running = 0.0
        for ((index, share) in histogram.withIndex()) {
            if (running + share >= target && share > 0.0) {
                val within = (target - running) / share
                return (index + within) / histogram.size
            }
            running += share
        }
        return 1.0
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
        var labL = 0.0
        var labA = 0.0
        var labB = 0.0
        val lightness = DoubleArray(LIGHTNESS_BINS)
        val cast = CastAccumulator()

        for (argb in pixels) {
            val alpha = ((argb ushr 24) and 0xFF) / 255.0
            if (alpha <= 0.05) continue
            val r = ((argb ushr 16) and 0xFF) / 255.0
            val g = ((argb ushr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0

            pixelCount += alpha
            val lab = OkLab.fromSrgb(r, g, b)
            lightness[(lab.l * LIGHTNESS_BINS).toInt().coerceIn(0, LIGHTNESS_BINS - 1)] += alpha
            cast.add(lab, alpha)
            labL += lab.l * alpha
            labA += lab.a * alpha
            labB += lab.b * alpha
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
            lightness = lightness.map { it / pixelCount },
            castA = cast.a,
            castB = cast.b,
            castWeight = cast.weight / pixelCount,
            edges = EdgeStrips.uniform(OkLab(labL / pixelCount, labA / pixelCount, labB / pixelCount)),
        )
    }

    /**
     * Mean OKLab a/b of the mid-tones: deep shadows and clipped highlights carry no reliable
     * colour, and saturated accents fall off as 1 / (1 + (C / 0.05)²).
     */
    private class CastAccumulator {
        private var sumA = 0.0
        private var sumB = 0.0
        var weight = 0.0
            private set

        fun add(lab: OkLab, alpha: Double) {
            val midtone = smoothstep(0.12, 0.30, lab.l) * (1.0 - smoothstep(0.92, 0.99, lab.l))
            val calm = 1.0 / (1.0 + (lab.chroma / 0.05).pow(2))
            val w = alpha * midtone * calm
            sumA += lab.a * w
            sumB += lab.b * w
            weight += w
        }

        val a: Double get() = if (weight > 0.0) sumA / weight else 0.0
        val b: Double get() = if (weight > 0.0) sumB / weight else 0.0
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
