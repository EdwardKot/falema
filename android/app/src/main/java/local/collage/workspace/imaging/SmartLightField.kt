package local.collage.workspace.imaging

import local.collage.workspace.colorassist.OkLab
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 智能填充's edge light (design: `design/smart-fill/README.md`), shared by preview, thumbnails and export.
 *
 * Built once per backdrop, frame set and canvas size: each photo's edge strip becomes a glowing plate
 * behind its frame, blurred at two scales as a normalized convolution (a tight blur keeps colour local
 * to the nearest edge, a wide one carries the light's reach). [shade] interpolates the coarse grid
 * over the already drawn gallery mat: dark adds light in linear light, light reflects colour onto
 * paper (a shade darker, plus a faint lift shadow). Clashing lights recede where they meet.
 *
 * Line-by-line twin of macOS `SmartLightField.swift`; both assert the same fixture.
 */
class SmartLightField private constructor(
    val dark: Boolean,
    val canvasWidth: Double,
    val canvasHeight: Double,
    val gridWidth: Int,
    val gridHeight: Int,
    private val g0: FloatArray,
    private val g1: FloatArray,
    private val g2: FloatArray,
    private val g3: FloatArray,
    private val shadowFrames: List<RectD>,
    private val shadowRadius: Double,
    private val shadowOffset: Double,
) {
    /** The mat colour (sRGB 0..1) at canvas point ([x], [y]) with the light applied. */
    fun shade(red: Double, green: Double, blue: Double, x: Double, y: Double): DoubleArray {
        val fx = (x * gridWidth / canvasWidth - 0.5).coerceIn(0.0, (gridWidth - 1).toDouble())
        val fy = (y * gridHeight / canvasHeight - 0.5).coerceIn(0.0, (gridHeight - 1).toDouble())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(gridWidth - 1, x0 + 1)
        val y1 = min(gridHeight - 1, y0 + 1)
        val tx = (fx - x0).toFloat()
        val ty = (fy - y0).toFloat()
        val a = y0 * gridWidth + x0
        val b = y0 * gridWidth + x1
        val c = y1 * gridWidth + x0
        val d = y1 * gridWidth + x1
        fun sample(g: FloatArray): Double {
            val top = g[a] + (g[b] - g[a]) * tx
            val bottom = g[c] + (g[d] - g[c]) * tx
            return (top + (bottom - top) * ty).toDouble()
        }
        if (dark) {
            val added = doubleArrayOf(sample(g0), sample(g1), sample(g2))
            val lin = doubleArrayOf(linear(red) + added[0], linear(green) + added[1], linear(blue) + added[2])
            for (j in 0 until 3) {
                if (lin[j] > 0.5) lin[j] = 0.5 + 0.5 * tanh((lin[j] - 0.5) / 0.5)
            }
            return doubleArrayOf(gamma(lin[0]), gamma(lin[1]), gamma(lin[2]))
        }
        val k = sample(g3)
        var out = doubleArrayOf(red, green, blue)
        if (k > 0) {
            val mat = lab(red, green, blue)
            val mixed = doubleArrayOf(
                mat[0] * (1 - k) + sample(g0),
                mat[1] * (1 - k) + sample(g1),
                mat[2] * (1 - k) + sample(g2),
            )
            val lin = linearFromLab(mixed)
            out = doubleArrayOf(gamma(lin[0]), gamma(lin[1]), gamma(lin[2]))
        }
        if (shadowFrames.isNotEmpty()) {
            var nearest = Double.POSITIVE_INFINITY
            for (frame in shadowFrames) {
                val dx = max(max(frame.minX - x, 0.0), x - frame.maxX)
                val dy = max(max(frame.minY + shadowOffset - y, 0.0), y - (frame.maxY + shadowOffset))
                nearest = min(nearest, sqrt(dx * dx + dy * dy))
            }
            val r = nearest / shadowRadius
            val shade = 1 - 0.07 * exp(-r * r)
            for (j in 0 until 3) out[j] *= shade
        }
        return out
    }

    /** Shades ARGB pixels (row-major, top row first) that hold the mat at [width] × [height]. */
    fun apply(pixels: IntArray, width: Int, height: Int) {
        val kx = canvasWidth / width
        val ky = canvasHeight / height
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                val argb = pixels[i]
                val out = shade(
                    ((argb ushr 16) and 0xFF) / 255.0,
                    ((argb ushr 8) and 0xFF) / 255.0,
                    (argb and 0xFF) / 255.0,
                    (x + 0.5) * kx,
                    (y + 0.5) * ky,
                )
                var packed = argb and 0xFF000000.toInt()
                for (j in 0 until 3) {
                    // ±1 LSB triangular dither: invisible, but keeps long soft falloffs free of banding.
                    val value = (out[j] * 255 + dither(x, y, j)).roundToInt().coerceIn(0, 255)
                    packed = packed or (value shl (16 - 8 * j))
                }
                pixels[i] = packed
            }
        }
    }

    private class Strips(source: CanvasBackdrop.SmartLight.Source) {
        val top = source.top.map { lab(it.red, it.green, it.blue) }
        val bottom = source.bottom.map { lab(it.red, it.green, it.blue) }
        val left = source.left.map { lab(it.red, it.green, it.blue) }
        val right = source.right.map { lab(it.red, it.green, it.blue) }

        /** Colour behind the photo at normalized (u, v): inverse-cubic blend of the four strips. */
        fun emission(u: Double, v: Double): DoubleArray {
            val wl = 1 / (u + 0.04).pow(3)
            val wr = 1 / (1 - u + 0.04).pow(3)
            val wt = 1 / (v + 0.04).pow(3)
            val wb = 1 / (1 - v + 0.04).pow(3)
            val l = sample(left, v)
            val r = sample(right, v)
            val t = sample(top, u)
            val b = sample(bottom, u)
            val sum = wl + wr + wt + wb
            return DoubleArray(3) { j -> (l[j] * wl + r[j] * wr + t[j] * wt + b[j] * wb) / sum }
        }

        private fun sample(strip: List<DoubleArray>, t: Double): DoubleArray {
            val position = t.coerceIn(0.0, 1.0) * strip.size - 0.5
            val i0 = floor(position).toInt().coerceIn(0, strip.size - 1)
            val i1 = min(strip.size - 1, i0 + 1)
            val f = (position - i0).coerceIn(0.0, 1.0)
            return DoubleArray(3) { j -> strip[i0][j] + (strip[i1][j] - strip[i0][j]) * f }
        }
    }

    companion object {
        const val GRID_LONG = 200
        const val GAIN = 0.5

        fun build(spec: CanvasBackdrop, frames: List<RectD?>, canvas: PixelSize): SmartLightField? {
            val light = spec.light ?: return null
            if (!light.isValid || canvas.width <= 0 || canvas.height <= 0) return null
            val width = canvas.width.toDouble()
            val height = canvas.height.toDouble()
            val active = light.sources.zip(frames).mapNotNull { (source, frame) ->
                if (frame == null || frame.width < 1 || frame.height < 1) null else Strips(source) to frame
            }
            if (active.isEmpty()) return null

            val scale = GRID_LONG / max(width, height)
            val gw = max(8, (width * scale).roundToInt())
            val gh = max(8, (height * scale).roundToInt())
            val sx = gw / width
            val sy = gh / height
            val count = gw * gh
            val shortSide = min(width, height)
            val sigma = light.reach * min(gw, gh)

            val matL = DoubleArray(count)
            for (y in 0 until gh) {
                for (x in 0 until gw) {
                    val color = matColor(spec, width, height, (x + 0.5) / sx, (y + 0.5) / sy)
                    matL[y * gw + x] = lab(color.red, color.green, color.blue)[0]
                }
            }

            val plates = active.map { (strips, frame) ->
                val plate = Array(4) { FloatArray(count) }
                val rx = frame.minX * sx
                val ry = frame.minY * sy
                val rw = frame.width * sx
                val rh = frame.height * sy
                val y0 = max(0, floor(ry).toInt())
                val y1 = min(gh, ceil(ry + rh).toInt())
                val x0 = max(0, floor(rx).toInt())
                val x1 = min(gw, ceil(rx + rw).toInt())
                for (y in y0 until y1) {
                    val cy = max(0.0, min((y + 1).toDouble(), ry + rh) - max(y.toDouble(), ry))
                    for (x in x0 until x1) {
                        val cover = cy * max(0.0, min((x + 1).toDouble(), rx + rw) - max(x.toDouble(), rx))
                        if (cover <= 0) continue
                        val e = strips.emission((x + 0.5 - rx) / rw, (y + 0.5 - ry) / rh)
                        val i = y * gw + x
                        plate[0][i] = (e[0] * cover).toFloat()
                        plate[1][i] = (e[1] * cover).toFloat()
                        plate[2][i] = (e[2] * cover).toFloat()
                        plate[3][i] = cover.toFloat()
                    }
                }
                val near = Array(4) { plate[it].copyOf() }
                for (channel in 0 until 4) {
                    gaussianBlur(near[channel], gw, gh, sigma * 0.35)
                    gaussianBlur(plate[channel], gw, gh, sigma)
                }
                // Rewrite the wide plate's colour with the local one where the tight blur still reaches.
                for (i in 0 until count) {
                    val t = smoothstep(0.002, 0.06, near[3][i].toDouble())
                    if (t <= 0 || plate[3][i] < 1e-6f) continue
                    val ratio = plate[3][i] / near[3][i]
                    for (channel in 0 until 3) {
                        plate[channel][i] += (near[channel][i] * ratio - plate[channel][i]) * t.toFloat()
                    }
                }
                plate
            }

            val harmony = light.harmony * (1 - light.conflict)
            val sharp = 1 + 3 * light.conflict * light.seam
            val g0 = FloatArray(count)
            val g1 = FloatArray(count)
            val g2 = FloatArray(count)
            val g3 = FloatArray(count)
            val intensity = DoubleArray(plates.size)
            val tones = Array(plates.size) { DoubleArray(3) }
            for (p in 0 until count) {
                var miss = 1.0
                var weightSum = 0.0
                val target = DoubleArray(3)
                val added = DoubleArray(3)
                for (k in plates.indices) {
                    val coverage = plates[k][3][p].toDouble()
                    if (coverage < 1e-4) {
                        intensity[k] = 0.0
                        continue
                    }
                    intensity[k] = min(1.0, 2 * coverage).pow(0.85)
                    val field = DoubleArray(3) { plates[k][it][p] / coverage }
                    tones[k] = tone(field, matL[p], light.dark, light.keyHue, harmony)
                    if (light.dark) {
                        val lin = linearFromLab(tones[k])
                        for (j in 0 until 3) added[j] += lin[j] * intensity[k]
                    } else {
                        val w = intensity[k].pow(sharp)
                        weightSum += w
                        for (j in 0 until 3) target[j] += tones[k][j] * w
                    }
                    miss *= 1 - intensity[k]
                }
                if (miss > 0.9999) continue
                var keep = 1.0
                for (a in plates.indices) {
                    for (b in a + 1 until plates.size) {
                        if (intensity[a] <= 0 || intensity[b] <= 0) continue
                        val overlap = 2 * min(intensity[a], intensity[b]) / (intensity[a] + intensity[b])
                        val dl = tones[a][0] - tones[b][0]
                        val da = tones[a][1] - tones[b][1]
                        val db = tones[a][2] - tones[b][2]
                        val local = smoothstep(0.025, 0.09, sqrt(da * da + db * db) + 0.6 * abs(dl))
                        keep *= 1 - light.seam * local * overlap.pow(1.5) * 0.92
                    }
                }
                if (light.dark) {
                    val k = GAIN * light.strength * keep
                    g0[p] = (added[0] * k).toFloat()
                    g1[p] = (added[1] * k).toFloat()
                    g2[p] = (added[2] * k).toFloat()
                } else if (weightSum > 0) {
                    val k = light.strength * (1 - miss) * keep
                    g0[p] = (target[0] / weightSum * k).toFloat()
                    g1[p] = (target[1] / weightSum * k).toFloat()
                    g2[p] = (target[2] / weightSum * k).toFloat()
                    g3[p] = k.toFloat()
                }
            }

            return SmartLightField(
                dark = light.dark,
                canvasWidth = width,
                canvasHeight = height,
                gridWidth = gw,
                gridHeight = gh,
                g0 = g0,
                g1 = g1,
                g2 = g2,
                g3 = g3,
                shadowFrames = if (light.dark) emptyList() else active.map { it.second },
                shadowRadius = 0.016 * shortSide,
                shadowOffset = 0.005 * shortSide,
            )
        }

        fun tone(field: DoubleArray, matL: Double, dark: Boolean, key: Double?, harmony: Double): DoubleArray {
            val l = field[0]
            val chroma = sqrt(field[1] * field[1] + field[2] * field[2])
            var hue = atan2(field[2], field[1]) * 180 / Math.PI
            if (key != null && harmony > 0) hue += angleDelta(hue, key) * harmony
            val lt: Double
            val ct: Double
            if (dark) {
                // The colour of the light itself; colourless white light only washes a dark wall grey.
                lt = (0.3 + 0.45 * smoothstep(0.05, 0.85, l)) * (0.6 + 0.4 * smoothstep(0.012, 0.06, chroma))
                ct = min(0.13, chroma * 1.35)
            } else {
                // Pale magenta to red reads as pink on paper; lean it toward apricot like the mat does.
                val delta = angleDelta(hue, 62.0)
                hue += delta * 0.6 * smoothstep(110.0, 40.0, abs(delta))
                lt = max(matL - 0.09, matL - 0.012 - 0.06 * (1 - smoothstep(0.25, 0.92, l)))
                ct = 0.042 * tanh(chroma / 0.042)
            }
            val radians = hue * Math.PI / 180
            return doubleArrayOf(lt, ct * cos(radians), ct * sin(radians))
        }

        /** Analytic twin of the drawn gradient, used for the light's tone mapping. */
        fun matColor(spec: CanvasBackdrop, width: Double, height: Double, x: Double, y: Double): BackgroundColor {
            val dx = cos(spec.angle)
            val dy = sin(spec.angle)
            val half = (abs(width * dx) + abs(height * dy)) / 2
            val t = (((x - width / 2) * dx + (y - height / 2) * dy) / (2 * half) + 0.5).coerceIn(0.0, 1.0)
            val labs = spec.stops.map(OkLab::of)
            val scaled = t * (labs.size - 1)
            val lower = min(labs.size - 2, scaled.toInt())
            val local = scaled - lower
            val eased = local * local * local * (local * (local * 6 - 15) + 10)
            var color = labs[lower].mixed(labs[lower + 1], eased).srgb
            val shortSide = min(width, height)
            for (blob in spec.blobs) {
                if (blob.opacity <= 0) continue
                val bx = x - blob.x * width
                val by = y - blob.y * height
                val r = sqrt(bx * bx + by * by) / (blob.radius * shortSide)
                if (r >= 1) continue
                val alpha = blob.opacity * exp(-4.2 * r * r) * (1 - r * r)
                color = BackgroundColor(
                    color.red * (1 - alpha) + blob.color.red * alpha,
                    color.green * (1 - alpha) + blob.color.green * alpha,
                    color.blue * (1 - alpha) + blob.color.blue * alpha,
                )
            }
            return color
        }

        // Blur: zero-padded, three box passes ≈ Gaussian.

        fun gaussianBlur(values: FloatArray, width: Int, height: Int, sigma: Double) {
            if (sigma <= 0.3) return
            val scratch = FloatArray(values.size)
            for (size in boxSizes(sigma)) {
                val radius = (size - 1) / 2
                if (radius <= 0) continue
                boxHorizontal(values, scratch, width, height, radius)
                boxVertical(scratch, values, width, height, radius)
            }
        }

        fun boxSizes(sigma: Double, passes: Int = 3): List<Int> {
            val n = passes.toDouble()
            val ideal = sqrt(12 * sigma * sigma / n + 1)
            var lower = floor(ideal).toInt()
            if (lower % 2 == 0) lower -= 1
            lower = max(1, lower)
            val upper = lower + 2
            val l = lower.toDouble()
            val m = ((12 * sigma * sigma - n * l * l - 4 * n * l - 3 * n) / (-4 * l - 4)).roundToInt()
            return List(passes) { if (it < m) lower else upper }
        }

        private fun boxHorizontal(src: FloatArray, dst: FloatArray, width: Int, height: Int, radius: Int) {
            val scale = 1f / (2 * radius + 1)
            for (y in 0 until height) {
                val row = y * width
                var acc = 0f
                for (j in 0..min(radius, width - 1)) acc += src[row + j]
                for (x in 0 until width) {
                    dst[row + x] = acc * scale
                    if (x + radius + 1 < width) acc += src[row + x + radius + 1]
                    if (x - radius >= 0) acc -= src[row + x - radius]
                }
            }
        }

        private fun boxVertical(src: FloatArray, dst: FloatArray, width: Int, height: Int, radius: Int) {
            val scale = 1f / (2 * radius + 1)
            for (x in 0 until width) {
                var acc = 0f
                for (j in 0..min(radius, height - 1)) acc += src[j * width + x]
                for (y in 0 until height) {
                    dst[y * width + x] = acc * scale
                    if (y + radius + 1 < height) acc += src[(y + radius + 1) * width + x]
                    if (y - radius >= 0) acc -= src[(y - radius) * width + x]
                }
            }
        }

        // Colour math (clamped, no gamut mapping; identical on macOS).

        fun linear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

        fun gamma(c: Double): Double {
            val v = c.coerceIn(0.0, 1.0)
            return if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
        }

        fun lab(r: Double, g: Double, b: Double): DoubleArray {
            val lr = linear(r)
            val lg = linear(g)
            val lb = linear(b)
            val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
            val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
            val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
            return doubleArrayOf(
                0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
            )
        }

        fun linearFromLab(lab: DoubleArray): DoubleArray {
            val l = lab[0] + 0.3963377774 * lab[1] + 0.2158037573 * lab[2]
            val m = lab[0] - 0.1055613458 * lab[1] - 0.0638541728 * lab[2]
            val s = lab[0] - 0.0894841775 * lab[1] - 1.2914855480 * lab[2]
            val l3 = l * l * l
            val m3 = m * m * m
            val s3 = s * s * s
            return doubleArrayOf(
                (4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3).coerceIn(0.0, 1.0),
                (-1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3).coerceIn(0.0, 1.0),
                (-0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3).coerceIn(0.0, 1.0),
            )
        }

        fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
            return t * t * (3 - 2 * t)
        }

        fun angleDelta(from: Double, to: Double): Double {
            var d = (to - from) % 360.0
            if (d > 180) d -= 360.0
            if (d < -180) d += 360.0
            return d
        }

        /** Deterministic triangular noise in −0.9..0.9 LSB (same hash on macOS). */
        fun dither(x: Int, y: Int, channel: Int): Double =
            (unit(hash(x, y, channel)) + unit(hash(x, y, channel + 3)) - 1) * 0.9

        private fun unit(h: Int): Double = (h.toLong() and 0xFFFFFFFFL).toDouble() / 4_294_967_296.0

        fun hash(x: Int, y: Int, c: Int): Int {
            var h = (x * 0x9E3779B1.toInt()) xor (y * 0x85EBCA77.toInt()) xor (c * 0xC2B2AE3D.toInt())
            h = h xor (h ushr 16)
            h *= 0x7FEB352D
            h = h xor (h ushr 15)
            h *= 0x846CA68B.toInt()
            h = h xor (h ushr 16)
            return h
        }
    }
}
