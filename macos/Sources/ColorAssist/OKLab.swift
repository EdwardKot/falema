import Foundation

/// Perceptually uniform OKLab / OKLCh helpers (Björn Ottosson, 2020).
/// Soft backdrops are designed and interpolated here so gradients never pass through muddy
/// sRGB midtones and equal lightness steps look equal across hues.
struct OKLab: Equatable, Sendable {
    var l: Double
    var a: Double
    var b: Double

    var chroma: Double { (a * a + b * b).squareRoot() }

    /// Hue in degrees, 0..<360.
    var hueDegrees: Double {
        let degrees = atan2(b, a) * 180 / .pi
        return degrees < 0 ? degrees + 360 : degrees
    }

    init(l: Double, a: Double, b: Double) {
        self.l = l
        self.a = a
        self.b = b
    }

    init(lightness: Double, chroma: Double, hueDegrees: Double) {
        let radians = hueDegrees * .pi / 180
        self.init(l: lightness, a: chroma * cos(radians), b: chroma * sin(radians))
    }

    init(_ color: BackgroundColor) {
        let r = Self.linear(color.red)
        let g = Self.linear(color.green)
        let bl = Self.linear(color.blue)
        let lc = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * bl)
        let mc = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * bl)
        let sc = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * bl)
        self.init(
            l: 0.2104542553 * lc + 0.7936177850 * mc - 0.0040720468 * sc,
            a: 1.9779984951 * lc - 2.4285922050 * mc + 0.4505937099 * sc,
            b: 0.0259040371 * lc + 0.7827717662 * mc - 0.8086757660 * sc
        )
    }

    /// Gamut-mapped sRGB: chroma is reduced (hue and lightness kept) until the color fits.
    var srgb: BackgroundColor {
        var chromaScale = 1.0
        for _ in 0..<24 {
            let candidate = OKLab(l: l, a: a * chromaScale, b: b * chromaScale).unclampedLinear
            if candidate.min() >= -0.0005 && candidate.max() <= 1.0005 {
                return Self.encode(candidate)
            }
            chromaScale *= 0.85
        }
        return Self.encode(OKLab(l: l, a: 0, b: 0).unclampedLinear)
    }

    func mixed(with other: OKLab, _ t: Double) -> OKLab {
        OKLab(l: l + (other.l - l) * t, a: a + (other.a - a) * t, b: b + (other.b - b) * t)
    }

    private var unclampedLinear: SIMD3<Double> {
        let lc = l + 0.3963377774 * a + 0.2158037573 * b
        let mc = l - 0.1055613458 * a - 0.0638541728 * b
        let sc = l - 0.0894841775 * a - 1.2914855480 * b
        let l3 = lc * lc * lc
        let m3 = mc * mc * mc
        let s3 = sc * sc * sc
        return SIMD3(
            4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
            -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
            -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3
        )
    }

    private static func encode(_ linearRGB: SIMD3<Double>) -> BackgroundColor {
        BackgroundColor(
            red: gamma(min(1, max(0, linearRGB.x))),
            green: gamma(min(1, max(0, linearRGB.y))),
            blue: gamma(min(1, max(0, linearRGB.z)))
        )
    }

    private static func linear(_ srgb: Double) -> Double {
        srgb <= 0.04045 ? srgb / 12.92 : pow((srgb + 0.055) / 1.055, 2.4)
    }

    private static func gamma(_ linear: Double) -> Double {
        linear <= 0.0031308 ? 12.92 * linear : 1.055 * pow(linear, 1 / 2.4) - 0.055
    }
}
