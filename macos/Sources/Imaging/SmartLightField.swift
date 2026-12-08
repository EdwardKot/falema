import CoreGraphics
import Foundation

/// 智能填充's edge light (design: `design/smart-fill/README.md`), shared by preview, thumbnails and export.
///
/// Built once per backdrop, frame set and canvas size: each photo's edge strip becomes a glowing
/// plate behind its frame, blurred at two scales as a normalized convolution (a tight blur keeps
/// colour local to the nearest edge, a wide one carries the light's reach). The result is a coarse
/// grid that `shade` interpolates over the already drawn gallery mat:
/// - dark: light added to the wall in linear light, so it stays luminous instead of turning brown;
/// - light: colour reflected onto paper, only ever a shade darker, plus a faint lift shadow.
/// Where clashing lights meet they both recede and the mat shows through.
///
/// Mirrors Android `SmartLightField.kt`; keep the two in step.
struct SmartLightField {
    static let gridLong = 200
    static let gain = 0.5

    let dark: Bool
    let canvasWidth: Double
    let canvasHeight: Double
    let gridWidth: Int
    let gridHeight: Int
    /// dark: linear RGB to add; light: target OKLab premultiplied by `k`, and `k`.
    private let g0: [Float]
    private let g1: [Float]
    private let g2: [Float]
    private let g3: [Float]
    private let shadowFrames: [CGRect]
    private let shadowRadius: Double
    private let shadowOffset: Double

    init?(spec: CanvasBackdrop, frames: [CGRect?], canvas: PixelSize) {
        guard let light = spec.light, light.isValid, canvas.width > 0, canvas.height > 0 else { return nil }
        let width = Double(canvas.width)
        let height = Double(canvas.height)
        var active: [(strips: Strips, frame: CGRect)] = []
        for (source, frame) in zip(light.sources, frames) {
            guard let frame, frame.width >= 1, frame.height >= 1 else { continue }
            active.append((Strips(source), frame))
        }
        guard !active.isEmpty else { return nil }

        let scale = Double(Self.gridLong) / max(width, height)
        let gw = max(8, Int((width * scale).rounded()))
        let gh = max(8, Int((height * scale).rounded()))
        let sx = Double(gw) / width
        let sy = Double(gh) / height
        let count = gw * gh
        let shortSide = min(width, height)
        let sigma = light.reach * Double(min(gw, gh))

        var matL = [Double](repeating: 0, count: count)
        for y in 0..<gh {
            for x in 0..<gw {
                let color = Self.matColor(spec, width: width, height: height, x: (Double(x) + 0.5) / sx, y: (Double(y) + 0.5) / sy)
                matL[y * gw + x] = Self.lab(color.red, color.green, color.blue).x
            }
        }

        // Emission plates, blurred at two scales.
        var plates: [[[Float]]] = []
        for item in active {
            var plate = [[Float]](repeating: [Float](repeating: 0, count: count), count: 4)
            let rx = item.frame.minX * sx, ry = item.frame.minY * sy
            let rw = item.frame.width * sx, rh = item.frame.height * sy
            let y0 = max(0, Int(floor(ry))), y1 = min(gh, Int(ceil(ry + rh)))
            let x0 = max(0, Int(floor(rx))), x1 = min(gw, Int(ceil(rx + rw)))
            if y0 < y1 && x0 < x1 {
                for y in y0..<y1 {
                    let cy = max(0, min(Double(y + 1), ry + rh) - max(Double(y), ry))
                    for x in x0..<x1 {
                        let cover = cy * max(0, min(Double(x + 1), rx + rw) - max(Double(x), rx))
                        guard cover > 0 else { continue }
                        let e = item.strips.emission(u: (Double(x) + 0.5 - rx) / rw, v: (Double(y) + 0.5 - ry) / rh)
                        let i = y * gw + x
                        plate[0][i] = Float(e.x * cover)
                        plate[1][i] = Float(e.y * cover)
                        plate[2][i] = Float(e.z * cover)
                        plate[3][i] = Float(cover)
                    }
                }
            }
            var near = plate
            for channel in 0..<4 {
                Self.gaussianBlur(&near[channel], width: gw, height: gh, sigma: sigma * 0.35)
                Self.gaussianBlur(&plate[channel], width: gw, height: gh, sigma: sigma)
            }
            // Rewrite the wide plate's colour with the local one where the tight blur still reaches.
            for i in 0..<count {
                let t = Self.smoothstep(0.002, 0.06, Double(near[3][i]))
                guard t > 0, plate[3][i] >= 1e-6 else { continue }
                let ratio = plate[3][i] / near[3][i]
                for channel in 0..<3 {
                    plate[channel][i] += (near[channel][i] * ratio - plate[channel][i]) * Float(t)
                }
            }
            plates.append(plate)
        }

        let harmony = light.harmony * (1 - light.conflict)
        let sharp = 1 + 3 * light.conflict * light.seam
        var g0 = [Float](repeating: 0, count: count)
        var g1 = g0, g2 = g0, g3 = g0
        var intensity = [Double](repeating: 0, count: plates.count)
        var tones = [SIMD3<Double>](repeating: .zero, count: plates.count)
        for p in 0..<count {
            var miss = 1.0, weightSum = 0.0
            var target = SIMD3<Double>.zero
            var added = SIMD3<Double>.zero
            for k in plates.indices {
                let coverage = Double(plates[k][3][p])
                guard coverage >= 1e-4 else { intensity[k] = 0; continue }
                intensity[k] = pow(min(1, 2 * coverage), 0.85)
                let field = SIMD3(Double(plates[k][0][p]), Double(plates[k][1][p]), Double(plates[k][2][p])) / coverage
                tones[k] = Self.tone(field, matL: matL[p], dark: light.dark, key: light.keyHue, harmony: harmony)
                if light.dark {
                    added += Self.linear(lab: tones[k]) * intensity[k]
                } else {
                    let w = pow(intensity[k], sharp)
                    weightSum += w
                    target += tones[k] * w
                }
                miss *= 1 - intensity[k]
            }
            guard miss <= 0.9999 else { continue }
            var keep = 1.0
            for a in plates.indices {
                for b in plates.indices where b > a && intensity[a] > 0 && intensity[b] > 0 {
                    let overlap = 2 * min(intensity[a], intensity[b]) / (intensity[a] + intensity[b])
                    let d = tones[a] - tones[b]
                    let local = Self.smoothstep(0.025, 0.09, (d.y * d.y + d.z * d.z).squareRoot() + 0.6 * abs(d.x))
                    keep *= 1 - light.seam * local * pow(overlap, 1.5) * 0.92
                }
            }
            if light.dark {
                let k = Self.gain * light.strength * keep
                g0[p] = Float(added.x * k); g1[p] = Float(added.y * k); g2[p] = Float(added.z * k)
            } else if weightSum > 0 {
                let k = light.strength * (1 - miss) * keep
                let t = target / weightSum * k
                g0[p] = Float(t.x); g1[p] = Float(t.y); g2[p] = Float(t.z); g3[p] = Float(k)
            }
        }

        self.dark = light.dark
        self.canvasWidth = width
        self.canvasHeight = height
        self.gridWidth = gw
        self.gridHeight = gh
        self.g0 = g0
        self.g1 = g1
        self.g2 = g2
        self.g3 = g3
        self.shadowFrames = light.dark ? [] : active.map(\.frame)
        self.shadowRadius = 0.016 * shortSide
        self.shadowOffset = 0.005 * shortSide
    }

    /// The mat colour `color` (sRGB) at canvas point (x, y) with the light applied.
    func shade(_ color: SIMD3<Double>, x: Double, y: Double) -> SIMD3<Double> {
        let fx = min(max(x * Double(gridWidth) / canvasWidth - 0.5, 0), Double(gridWidth - 1))
        let fy = min(max(y * Double(gridHeight) / canvasHeight - 0.5, 0), Double(gridHeight - 1))
        let x0 = Int(fx), y0 = Int(fy)
        let x1 = min(gridWidth - 1, x0 + 1), y1 = min(gridHeight - 1, y0 + 1)
        let tx = Float(fx - Double(x0)), ty = Float(fy - Double(y0))
        let a = y0 * gridWidth + x0, b = y0 * gridWidth + x1, c = y1 * gridWidth + x0, d = y1 * gridWidth + x1
        func sample(_ g: [Float]) -> Double {
            let top = g[a] + (g[b] - g[a]) * tx
            let bottom = g[c] + (g[d] - g[c]) * tx
            return Double(top + (bottom - top) * ty)
        }
        if dark {
            let added = SIMD3(sample(g0), sample(g1), sample(g2))
            var lin = SIMD3(Self.linear(color.x), Self.linear(color.y), Self.linear(color.z)) + added
            for j in 0..<3 where lin[j] > 0.5 {
                lin[j] = 0.5 + 0.5 * tanh((lin[j] - 0.5) / 0.5)
            }
            return SIMD3(Self.gamma(lin.x), Self.gamma(lin.y), Self.gamma(lin.z))
        }
        let k = sample(g3)
        var out = color
        if k > 0 {
            let mat = Self.lab(color.x, color.y, color.z)
            let lab = mat * (1 - k) + SIMD3(sample(g0), sample(g1), sample(g2))
            let lin = Self.linear(lab: lab)
            out = SIMD3(Self.gamma(lin.x), Self.gamma(lin.y), Self.gamma(lin.z))
        }
        if !shadowFrames.isEmpty {
            var nearest = Double.infinity
            for frame in shadowFrames {
                let dx = max(frame.minX - x, 0, x - frame.maxX)
                let dy = max(frame.minY + shadowOffset - y, 0, y - (frame.maxY + shadowOffset))
                nearest = min(nearest, (dx * dx + dy * dy).squareRoot())
            }
            let r = nearest / shadowRadius
            out *= 1 - 0.07 * exp(-r * r)
        }
        return out
    }

    /// Shades an RGBX8888 buffer (top row first) that holds the mat at `width × height`.
    func apply(to data: UnsafeMutablePointer<UInt8>, width: Int, height: Int, bytesPerRow: Int) {
        let kx = canvasWidth / Double(width)
        let ky = canvasHeight / Double(height)
        for y in 0..<height {
            let row = data + y * bytesPerRow
            for x in 0..<width {
                let p = row + x * 4
                let color = SIMD3(Double(p[0]), Double(p[1]), Double(p[2])) / 255
                let out = shade(color, x: (Double(x) + 0.5) * kx, y: (Double(y) + 0.5) * ky)
                for j in 0..<3 {
                    // ±1 LSB triangular dither: invisible, but keeps long soft falloffs free of banding.
                    let value = out[j] * 255 + Self.dither(x, y, j)
                    p[j] = UInt8(min(255, max(0, value.rounded())))
                }
            }
        }
    }

    // MARK: - Tone

    static func tone(_ field: SIMD3<Double>, matL: Double, dark: Bool, key: Double?, harmony: Double) -> SIMD3<Double> {
        let l = field.x
        let chroma = (field.y * field.y + field.z * field.z).squareRoot()
        var hue = atan2(field.z, field.y) * 180 / .pi
        if let key, harmony > 0 { hue += angleDelta(from: hue, to: key) * harmony }
        let lt: Double
        let ct: Double
        if dark {
            // The colour of the light itself: brighter edges emit more; colourless white light
            // only washes a dark wall grey, so it is damped.
            lt = (0.3 + 0.45 * smoothstep(0.05, 0.85, l)) * (0.6 + 0.4 * smoothstep(0.012, 0.06, chroma))
            ct = min(0.13, chroma * 1.35)
        } else {
            // Pale magenta to red reads as pink on paper; lean it toward apricot like the mat does.
            let delta = angleDelta(from: hue, to: 62)
            hue += delta * 0.6 * smoothstep(110, 40, abs(delta))
            lt = max(matL - 0.09, matL - 0.012 - 0.06 * (1 - smoothstep(0.25, 0.92, l)))
            ct = 0.042 * tanh(chroma / 0.042)
        }
        let radians = hue * .pi / 180
        return SIMD3(lt, ct * cos(radians), ct * sin(radians))
    }

    // MARK: - Mat (analytic twin of the drawn gradient, for the light's tone mapping)

    static func matColor(_ spec: CanvasBackdrop, width: Double, height: Double, x: Double, y: Double) -> BackgroundColor {
        let dx = cos(spec.angle), dy = sin(spec.angle)
        let half = (abs(width * dx) + abs(height * dy)) / 2
        let t = min(1, max(0, ((x - width / 2) * dx + (y - height / 2) * dy) / (2 * half) + 0.5))
        let labs = spec.stops.map(OKLab.init)
        let scaled = t * Double(labs.count - 1)
        let lower = min(labs.count - 2, Int(scaled))
        let local = scaled - Double(lower)
        let eased = local * local * local * (local * (local * 6 - 15) + 10)
        var color = labs[lower].mixed(with: labs[lower + 1], eased).srgb
        let shortSide = min(width, height)
        for blob in spec.blobs where blob.opacity > 0 {
            let dxB = x - blob.x * width, dyB = y - blob.y * height
            let r = (dxB * dxB + dyB * dyB).squareRoot() / (blob.radius * shortSide)
            guard r < 1 else { continue }
            let alpha = blob.opacity * exp(-4.2 * r * r) * (1 - r * r)
            color = BackgroundColor(
                red: color.red * (1 - alpha) + blob.color.red * alpha,
                green: color.green * (1 - alpha) + blob.color.green * alpha,
                blue: color.blue * (1 - alpha) + blob.color.blue * alpha
            )
        }
        return color
    }

    // MARK: - Edge strips

    private struct Strips {
        let top: [SIMD3<Double>]
        let bottom: [SIMD3<Double>]
        let left: [SIMD3<Double>]
        let right: [SIMD3<Double>]

        init(_ source: CanvasBackdrop.SmartLight.Source) {
            func convert(_ colors: [BackgroundColor]) -> [SIMD3<Double>] {
                colors.map { SmartLightField.lab($0.red, $0.green, $0.blue) }
            }
            top = convert(source.top)
            bottom = convert(source.bottom)
            left = convert(source.left)
            right = convert(source.right)
        }

        /// Colour behind the photo at normalized (u, v): inverse-cubic blend of the four strips.
        func emission(u: Double, v: Double) -> SIMD3<Double> {
            let wl = 1 / pow(u + 0.04, 3), wr = 1 / pow(1 - u + 0.04, 3)
            let wt = 1 / pow(v + 0.04, 3), wb = 1 / pow(1 - v + 0.04, 3)
            let sum = Self.sample(left, v) * wl + Self.sample(right, v) * wr
                + Self.sample(top, u) * wt + Self.sample(bottom, u) * wb
            return sum / (wl + wr + wt + wb)
        }

        static func sample(_ strip: [SIMD3<Double>], _ t: Double) -> SIMD3<Double> {
            let position = min(1, max(0, t)) * Double(strip.count) - 0.5
            let i0 = max(0, min(strip.count - 1, Int(floor(position))))
            let i1 = min(strip.count - 1, i0 + 1)
            let f = min(1, max(0, position - Double(i0)))
            return strip[i0] + (strip[i1] - strip[i0]) * f
        }
    }

    // MARK: - Blur (zero-padded, three box passes ≈ Gaussian)

    static func gaussianBlur(_ values: inout [Float], width: Int, height: Int, sigma: Double) {
        guard sigma > 0.3 else { return }
        var scratch = [Float](repeating: 0, count: values.count)
        for size in boxSizes(sigma: sigma) {
            let radius = (size - 1) / 2
            guard radius > 0 else { continue }
            boxHorizontal(values, into: &scratch, width: width, height: height, radius: radius)
            boxVertical(scratch, into: &values, width: width, height: height, radius: radius)
        }
    }

    static func boxSizes(sigma: Double, passes: Int = 3) -> [Int] {
        let n = Double(passes)
        let ideal = (12 * sigma * sigma / n + 1).squareRoot()
        var lower = Int(floor(ideal))
        if lower % 2 == 0 { lower -= 1 }
        lower = max(1, lower)
        let upper = lower + 2
        let l = Double(lower)
        let m = Int(((12 * sigma * sigma - n * l * l - 4 * n * l - 3 * n) / (-4 * l - 4)).rounded())
        return (0..<passes).map { $0 < m ? lower : upper }
    }

    private static func boxHorizontal(_ source: [Float], into target: inout [Float], width: Int, height: Int, radius: Int) {
        let scale = 1 / Float(2 * radius + 1)
        source.withUnsafeBufferPointer { src in
            target.withUnsafeMutableBufferPointer { dst in
                for y in 0..<height {
                    let row = y * width
                    var acc: Float = 0
                    for j in 0...min(radius, width - 1) { acc += src[row + j] }
                    for x in 0..<width {
                        dst[row + x] = acc * scale
                        if x + radius + 1 < width { acc += src[row + x + radius + 1] }
                        if x - radius >= 0 { acc -= src[row + x - radius] }
                    }
                }
            }
        }
    }

    private static func boxVertical(_ source: [Float], into target: inout [Float], width: Int, height: Int, radius: Int) {
        let scale = 1 / Float(2 * radius + 1)
        source.withUnsafeBufferPointer { src in
            target.withUnsafeMutableBufferPointer { dst in
                for x in 0..<width {
                    var acc: Float = 0
                    for j in 0...min(radius, height - 1) { acc += src[j * width + x] }
                    for y in 0..<height {
                        dst[y * width + x] = acc * scale
                        if y + radius + 1 < height { acc += src[(y + radius + 1) * width + x] }
                        if y - radius >= 0 { acc -= src[(y - radius) * width + x] }
                    }
                }
            }
        }
    }

    // MARK: - Colour math (clamped, no gamut mapping; identical on Android)

    static func linear(_ c: Double) -> Double {
        c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4)
    }

    static func gamma(_ c: Double) -> Double {
        let v = min(1, max(0, c))
        return v <= 0.0031308 ? 12.92 * v : 1.055 * pow(v, 1 / 2.4) - 0.055
    }

    static func lab(_ r: Double, _ g: Double, _ b: Double) -> SIMD3<Double> {
        let lr = linear(r), lg = linear(g), lb = linear(b)
        let l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
        let m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
        let s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
        return SIMD3(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        )
    }

    static func linear(lab: SIMD3<Double>) -> SIMD3<Double> {
        let l = lab.x + 0.3963377774 * lab.y + 0.2158037573 * lab.z
        let m = lab.x - 0.1055613458 * lab.y - 0.0638541728 * lab.z
        let s = lab.x - 0.0894841775 * lab.y - 1.2914855480 * lab.z
        let l3 = l * l * l, m3 = m * m * m, s3 = s * s * s
        return SIMD3(
            min(1, max(0, 4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3)),
            min(1, max(0, -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3)),
            min(1, max(0, -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3))
        )
    }

    static func smoothstep(_ edge0: Double, _ edge1: Double, _ x: Double) -> Double {
        let t = min(1, max(0, (x - edge0) / (edge1 - edge0)))
        return t * t * (3 - 2 * t)
    }

    static func angleDelta(from: Double, to: Double) -> Double {
        var d = (to - from).truncatingRemainder(dividingBy: 360)
        if d > 180 { d -= 360 }
        if d < -180 { d += 360 }
        return d
    }

    /// Deterministic triangular noise in −0.9...0.9 LSB (same hash on Android).
    static func dither(_ x: Int, _ y: Int, _ channel: Int) -> Double {
        (unit(hash(x, y, channel)) + unit(hash(x, y, channel + 3)) - 1) * 0.9
    }

    private static func unit(_ h: UInt32) -> Double { Double(h) / 4_294_967_296 }

    static func hash(_ x: Int, _ y: Int, _ c: Int) -> UInt32 {
        var h = (UInt32(truncatingIfNeeded: x) &* 0x9E37_79B1)
            ^ (UInt32(truncatingIfNeeded: y) &* 0x85EB_CA77)
            ^ (UInt32(truncatingIfNeeded: c) &* 0xC2B2_AE3D)
        h ^= h >> 16
        h = h &* 0x7FEB_352D
        h ^= h >> 15
        h = h &* 0x846C_A68B
        h ^= h >> 16
        return h
    }
}
