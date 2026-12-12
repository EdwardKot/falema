import CoreGraphics
import Foundation

/// A photo's edge "LED strip" for 智能填充: the outer 16 % band of each side, cut into segments
/// (one per 8 px of a 96 px thumbnail), averaged in OKLab with the rim weighted most. Vivid accents
/// and clipped highlights are down-weighted, and neighbouring segments are blended [1, 2, 1].
/// The subject in the middle never reaches the background.
struct EdgeStrips: Sendable, Equatable {
    var top: [OKLab]
    var bottom: [OKLab]
    var left: [OKLab]
    var right: [OKLab]

    /// Average edge colour, used to measure how much two neighbouring photos clash.
    var mean: OKLab {
        let all = top + bottom + left + right
        guard !all.isEmpty else { return OKLab(l: 0.5, a: 0, b: 0) }
        let n = Double(all.count)
        return OKLab(
            l: all.reduce(0) { $0 + $1.l } / n,
            a: all.reduce(0) { $0 + $1.a } / n,
            b: all.reduce(0) { $0 + $1.b } / n
        )
    }

    /// Prefer a hue present along every photo's rim. Ignore isolated accents and grey noise.
    static func sharedHue(_ photos: [EdgeStrips]) -> Double? {
        guard photos.count > 1 else { return nil }
        var support = Array(repeating: 1.0, count: 72)
        for photo in photos {
            let samples = photo.top + photo.bottom + photo.left + photo.right
            guard !samples.isEmpty else { return nil }
            var scores = Array(repeating: 0.0, count: 72)
            for lab in samples where lab.chroma > 0.015 {
                let weight = min(1, (lab.chroma - 0.015) / 0.05)
                let hue = lab.hueDegrees
                for i in scores.indices {
                    let delta = abs(hue - Double(i * 5))
                    scores[i] += weight * max(0, 1 - min(delta, 360 - delta) / 30)
                }
            }
            for i in support.indices { support[i] = min(support[i], scores[i] / Double(samples.count)) }
        }
        guard let best = support.indices.max(by: { support[$0] < support[$1] }), support[best] >= 0.12 else { return nil }
        return Double(best * 5)
    }

    static func uniform(_ lab: OKLab) -> EdgeStrips {
        let strip = Array(repeating: lab, count: 4)
        return EdgeStrips(top: strip, bottom: strip, left: strip, right: strip)
    }

    static let thumbnailLongSide = 96

    static func sample(_ image: CGImage) -> EdgeStrips? {
        let long = thumbnailLongSide
        let landscape = image.width >= image.height
        let aspect = Double(image.width) / Double(max(1, image.height))
        let width = max(8, landscape ? long : Int((Double(long) * aspect).rounded()))
        let height = max(8, landscape ? Int((Double(long) / aspect).rounded()) : long)
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              ), let data = context.data else { return nil }
        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        let bytes = data.assumingMemoryBound(to: UInt8.self)
        var labs = [SIMD3<Double>](repeating: .zero, count: width * height)
        for i in 0..<(width * height) {
            let p = i * 4
            let alpha = max(1, Double(bytes[p + 3])) / 255
            labs[i] = SmartLightField.lab(
                min(1, Double(bytes[p]) / 255 / alpha),
                min(1, Double(bytes[p + 1]) / 255 / alpha),
                min(1, Double(bytes[p + 2]) / 255 / alpha)
            )
        }
        return strips(labs: labs, width: width, height: height)
    }

    /// Segments the OKLab pixels of an aspect-correct thumbnail (row-major, top row first).
    static func strips(labs: [SIMD3<Double>], width: Int, height: Int) -> EdgeStrips {
        let depth = max(2, Int((Double(min(width, height)) * 0.16).rounded()))
        let across = max(4, Int((Double(width) / 8).rounded()))
        let down = max(4, Int((Double(height) / 8).rounded()))

        func segment(_ xs: Range<Int>, _ ys: Range<Int>, rim: (Int, Int) -> Int) -> OKLab {
            var sum = SIMD3<Double>.zero
            var weight = 0.0
            for y in ys {
                for x in xs {
                    let lab = labs[y * width + x]
                    let chroma = (lab.y * lab.y + lab.z * lab.z).squareRoot()
                    let w = (1.15 - Double(rim(x, y)) / Double(depth))
                        / (1 + pow(chroma / 0.16, 2))
                        * (1 - 0.5 * SmartLightField.smoothstep(0.95, 1.0, lab.x))
                    guard w > 0 else { continue }
                    sum += lab * w
                    weight += w
                }
            }
            let mean = weight > 0 ? sum / weight : SIMD3(0.5, 0, 0)
            return OKLab(l: mean.x, a: mean.y, b: mean.z)
        }

        func bounds(_ k: Int, _ count: Int, _ length: Int) -> Range<Int> {
            let start = k * length / count
            return start..<max(start + 1, (k + 1) * length / count)
        }

        var top: [OKLab] = [], bottom: [OKLab] = [], left: [OKLab] = [], right: [OKLab] = []
        for k in 0..<across {
            let xs = bounds(k, across, width)
            top.append(segment(xs, 0..<depth) { _, y in y })
            bottom.append(segment(xs, (height - depth)..<height) { _, y in height - 1 - y })
        }
        for k in 0..<down {
            let ys = bounds(k, down, height)
            left.append(segment(0..<depth, ys) { x, _ in x })
            right.append(segment((width - depth)..<width, ys) { x, _ in width - 1 - x })
        }
        return EdgeStrips(top: smoothed(top), bottom: smoothed(bottom), left: smoothed(left), right: smoothed(right))
    }

    private static func smoothed(_ strip: [OKLab]) -> [OKLab] {
        strip.indices.map { i in
            let p = strip[max(0, i - 1)], c = strip[i], q = strip[min(strip.count - 1, i + 1)]
            return OKLab(l: (p.l + 2 * c.l + q.l) / 4, a: (p.a + 2 * c.a + q.a) / 4, b: (p.b + 2 * c.b + q.b) / 4)
        }
    }

    /// 0...1 clash between the edges of photos whose frames sit near each other (gap under 35 % of
    /// the canvas's shorter side): OKLab Δab of their mean edge colours through smoothstep(0.03, 0.11).
    static func conflict(_ placed: [(strips: EdgeStrips, frame: CGRect)], canvas: PixelSize) -> Double {
        let near = 0.35 * Double(min(canvas.width, canvas.height))
        var worst = 0.0
        for i in placed.indices {
            for j in placed.indices where j > i {
                let a = placed[i].frame, b = placed[j].frame
                let gapX = max(0, max(a.minX, b.minX) - min(a.maxX, b.maxX))
                let gapY = max(0, max(a.minY, b.minY) - min(a.maxY, b.maxY))
                guard (gapX * gapX + gapY * gapY).squareRoot() <= near else { continue }
                let p = placed[i].strips.mean, q = placed[j].strips.mean
                let dab = ((p.a - q.a) * (p.a - q.a) + (p.b - q.b) * (p.b - q.b)).squareRoot()
                worst = max(worst, SmartLightField.smoothstep(0.03, 0.11, dab))
            }
        }
        return worst
    }
}
