package local.collage.workspace.colorassist

import local.collage.workspace.composition.BackgroundColor
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Perceptually uniform OKLab / OKLCh (Björn Ottosson, 2020), mirroring macOS `OKLab.swift`.
 * Soft backdrops are designed and interpolated here so gradients never pass through muddy sRGB
 * midtones and equal lightness steps look equal across hues.
 */
data class OkLab(val l: Double, val a: Double, val b: Double) {
    val chroma: Double
        get() = sqrt(a * a + b * b)

    /** Hue in degrees, 0 until 360. */
    val hueDegrees: Double
        get() {
            val degrees = atan2(b, a) * 180.0 / PI
            return if (degrees < 0) degrees + 360.0 else degrees
        }

    fun mixed(other: OkLab, t: Double): OkLab =
        OkLab(l + (other.l - l) * t, a + (other.a - a) * t, b + (other.b - b) * t)

    /** Gamut-mapped sRGB: chroma is reduced (hue and lightness kept) until the colour fits. */
    val srgb: BackgroundColor
        get() {
            var chromaScale = 1.0
            repeat(24) {
                val candidate = OkLab(l, a * chromaScale, b * chromaScale).unclampedLinear()
                if (candidate.min() >= -0.0005 && candidate.max() <= 1.0005) return encode(candidate)
                chromaScale *= 0.85
            }
            return encode(OkLab(l, 0.0, 0.0).unclampedLinear())
        }

    private fun unclampedLinear(): DoubleArray {
        val lc = l + 0.3963377774 * a + 0.2158037573 * b
        val mc = l - 0.1055613458 * a - 0.0638541728 * b
        val sc = l - 0.0894841775 * a - 1.2914855480 * b
        val l3 = lc * lc * lc
        val m3 = mc * mc * mc
        val s3 = sc * sc * sc
        return doubleArrayOf(
            4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
            -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
            -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3,
        )
    }

    companion object {
        fun lch(lightness: Double, chroma: Double, hueDegrees: Double): OkLab {
            val radians = hueDegrees * PI / 180.0
            return OkLab(lightness, chroma * cos(radians), chroma * sin(radians))
        }

        fun of(color: BackgroundColor): OkLab = fromSrgb(color.red, color.green, color.blue)

        fun fromSrgb(red: Double, green: Double, blue: Double): OkLab {
            val r = linear(red)
            val g = linear(green)
            val bl = linear(blue)
            val lc = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * bl)
            val mc = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * bl)
            val sc = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * bl)
            return OkLab(
                l = 0.2104542553 * lc + 0.7936177850 * mc - 0.0040720468 * sc,
                a = 1.9779984951 * lc - 2.4285922050 * mc + 0.4505937099 * sc,
                b = 0.0259040371 * lc + 0.7827717662 * mc - 0.8086757660 * sc,
            )
        }

        private fun encode(linearRgb: DoubleArray): BackgroundColor = BackgroundColor(
            red = gamma(linearRgb[0].coerceIn(0.0, 1.0)),
            green = gamma(linearRgb[1].coerceIn(0.0, 1.0)),
            blue = gamma(linearRgb[2].coerceIn(0.0, 1.0)),
        )

        private fun linear(srgb: Double): Double =
            if (srgb <= 0.04045) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)

        private fun gamma(linear: Double): Double =
            if (linear <= 0.0031308) 12.92 * linear else 1.055 * linear.pow(1.0 / 2.4) - 0.055
    }
}
