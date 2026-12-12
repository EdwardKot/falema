package local.collage.workspace.colorassist

import local.collage.workspace.imaging.SmartLightField
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A photo's edge "LED strip" for 智能填充: the outer 16 % band of each side, cut into segments (one
 * per 8 px of a 96 px thumbnail), averaged in OKLab with the rim weighted most. Vivid accents and
 * clipped highlights are down-weighted and neighbouring segments blended [1, 2, 1], so the subject in
 * the middle never reaches the background. Same as macOS `EdgeStrips.swift`.
 */
data class EdgeStrips(
    val top: List<OkLab>,
    val bottom: List<OkLab>,
    val left: List<OkLab>,
    val right: List<OkLab>,
) {
    /** Average edge colour, used to measure how much two neighbouring photos clash. */
    val mean: OkLab
        get() {
            val all = top + bottom + left + right
            if (all.isEmpty()) return OkLab(0.5, 0.0, 0.0)
            return OkLab(all.sumOf { it.l } / all.size, all.sumOf { it.a } / all.size, all.sumOf { it.b } / all.size)
        }

    data class Placed(val strips: EdgeStrips, val frame: RectD)

    companion object {
        const val THUMBNAIL_LONG_SIDE = 96

        /** Same 5° bins and minimum per-photo support as EdgeStrips.swift. */
        fun sharedHue(photos: List<EdgeStrips>): Double? {
            if (photos.size < 2) return null
            val support = DoubleArray(72) { 1.0 }
            for (photo in photos) {
                val samples = photo.top + photo.bottom + photo.left + photo.right
                if (samples.isEmpty()) return null
                val scores = DoubleArray(72)
                for (lab in samples) {
                    if (lab.chroma <= 0.015) continue
                    val weight = min(1.0, (lab.chroma - 0.015) / 0.05)
                    val hue = lab.hueDegrees
                    for (i in scores.indices) {
                        val delta = kotlin.math.abs(hue - i * 5)
                        scores[i] += weight * max(0.0, 1 - min(delta, 360 - delta) / 30)
                    }
                }
                for (i in support.indices) support[i] = min(support[i], scores[i] / samples.size)
            }
            val best = support.indices.maxBy { support[it] }
            return if (support[best] >= 0.12) best * 5.0 else null
        }

        fun uniform(lab: OkLab): EdgeStrips {
            val strip = List(4) { lab }
            return EdgeStrips(strip, strip, strip, strip)
        }

        /** Thumbnail size (long side [THUMBNAIL_LONG_SIDE]) that keeps the photo's aspect. */
        fun thumbnailSize(width: Int, height: Int): Pair<Int, Int> {
            val aspect = width.toDouble() / max(1, height)
            return if (width >= height) {
                THUMBNAIL_LONG_SIDE to max(8, (THUMBNAIL_LONG_SIDE / aspect).roundToInt())
            } else {
                max(8, (THUMBNAIL_LONG_SIDE * aspect).roundToInt()) to THUMBNAIL_LONG_SIDE
            }
        }

        /** Segments ARGB pixels of an aspect-correct thumbnail (row-major, top row first). */
        fun sample(pixels: IntArray, width: Int, height: Int): EdgeStrips {
            val labs = Array(width * height) { i ->
                val argb = pixels[i]
                SmartLightField.lab(
                    ((argb ushr 16) and 0xFF) / 255.0,
                    ((argb ushr 8) and 0xFF) / 255.0,
                    (argb and 0xFF) / 255.0,
                )
            }
            val depth = max(2, (min(width, height) * 0.16).roundToInt())
            val across = max(4, (width / 8.0).roundToInt())
            val down = max(4, (height / 8.0).roundToInt())

            fun segment(xs: IntRange, ys: IntRange, rim: (Int, Int) -> Int): OkLab {
                var l = 0.0
                var a = 0.0
                var b = 0.0
                var weight = 0.0
                for (y in ys) {
                    for (x in xs) {
                        val lab = labs[y * width + x]
                        val chroma = sqrt(lab[1] * lab[1] + lab[2] * lab[2])
                        val w = (1.15 - rim(x, y).toDouble() / depth) /
                            (1 + (chroma / 0.16).pow(2)) *
                            (1 - 0.5 * SmartLightField.smoothstep(0.95, 1.0, lab[0]))
                        if (w <= 0) continue
                        l += lab[0] * w
                        a += lab[1] * w
                        b += lab[2] * w
                        weight += w
                    }
                }
                return if (weight > 0) OkLab(l / weight, a / weight, b / weight) else OkLab(0.5, 0.0, 0.0)
            }

            fun bounds(k: Int, count: Int, length: Int): IntRange {
                val start = k * length / count
                return start until max(start + 1, (k + 1) * length / count)
            }

            val top = ArrayList<OkLab>()
            val bottom = ArrayList<OkLab>()
            val left = ArrayList<OkLab>()
            val right = ArrayList<OkLab>()
            for (k in 0 until across) {
                val xs = bounds(k, across, width)
                top += segment(xs, 0 until depth) { _, y -> y }
                bottom += segment(xs, (height - depth) until height) { _, y -> height - 1 - y }
            }
            for (k in 0 until down) {
                val ys = bounds(k, down, height)
                left += segment(0 until depth, ys) { x, _ -> x }
                right += segment((width - depth) until width, ys) { x, _ -> width - 1 - x }
            }
            return EdgeStrips(smoothed(top), smoothed(bottom), smoothed(left), smoothed(right))
        }

        private fun smoothed(strip: List<OkLab>): List<OkLab> = strip.indices.map { i ->
            val p = strip[max(0, i - 1)]
            val c = strip[i]
            val q = strip[min(strip.size - 1, i + 1)]
            OkLab((p.l + 2 * c.l + q.l) / 4, (p.a + 2 * c.a + q.a) / 4, (p.b + 2 * c.b + q.b) / 4)
        }

        /**
         * 0..1 clash between the edges of photos whose frames sit near each other (gap under 35 % of
         * the canvas's shorter side): OKLab Δab of their mean edge colours through smoothstep(0.03, 0.11).
         */
        fun conflict(placed: List<Placed>, canvas: PixelSize): Double {
            val near = 0.35 * min(canvas.width, canvas.height)
            var worst = 0.0
            for (i in placed.indices) {
                for (j in i + 1 until placed.size) {
                    val a = placed[i].frame
                    val b = placed[j].frame
                    val gapX = max(0.0, max(a.minX, b.minX) - min(a.maxX, b.maxX))
                    val gapY = max(0.0, max(a.minY, b.minY) - min(a.maxY, b.maxY))
                    if (sqrt(gapX * gapX + gapY * gapY) > near) continue
                    val p = placed[i].strips.mean
                    val q = placed[j].strips.mean
                    val dab = sqrt((p.a - q.a) * (p.a - q.a) + (p.b - q.b) * (p.b - q.b))
                    worst = max(worst, SmartLightField.smoothstep(0.03, 0.11, dab))
                }
            }
            return worst
        }
    }
}
