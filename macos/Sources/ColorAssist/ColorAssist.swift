import CoreGraphics
import Foundation

/// Extracts an area-weighted dominant hue across placed photos and maps it into a soft,
/// gallery-style tinted background so multi-photo palettes stay harmonious instead of graying out.
actor ColorAssist {
    struct Contribution: Equatable, Sendable {
        let asset: PhotoAsset
        let area: Double
    }

    struct HueBin: Sendable {
        var weight: Double = 0
        var sinSum: Double = 0
        var cosSum: Double = 0
        var satSum: Double = 0
        var valSum: Double = 0
    }

    struct BackdropResult: Equatable, Sendable {
        let color: BackgroundColor
        let backdrop: CanvasBackdrop
    }

    struct PhotoProfile: Sendable {
        static let binCount = 24
        let bins: [HueBin]
        let pixelCount: Double
        let chromaticWeight: Double
        let meanValue: Double
        let meanLuminance: Double
        let meanLinearRGB: SIMD3<Double>
    }

    private let images: PreviewImages
    private var profiles: [PhotoAsset: PhotoProfile] = [:]

    init(images: PreviewImages) { self.images = images }

    func mutedAverage(of assets: [PhotoAsset]) async -> BackgroundColor? {
        await mutedAverage(weighted: assets.map { Contribution(asset: $0, area: 1) })
    }

    func mutedAverage(weighted contributions: [Contribution]) async -> BackgroundColor? {
        guard !contributions.isEmpty else { return nil }
        var items: [(profile: PhotoProfile, area: Double)] = []
        items.reserveCapacity(contributions.count)
        for item in contributions {
            guard let profile = await profile(of: item.asset) else { return nil }
            let weight = item.area.isFinite && item.area > 0 ? item.area : 0
            items.append((profile, weight))
        }
        return Self.softBackground(from: items)
    }

    func adaptiveBackdrop(weighted contributions: [Contribution], flipped: Bool = false) async -> BackdropResult? {
        guard !contributions.isEmpty else { return nil }
        var items: [(profile: PhotoProfile, area: Double)] = []
        items.reserveCapacity(contributions.count)
        for item in contributions {
            guard let profile = await profile(of: item.asset) else { return nil }
            let weight = item.area.isFinite && item.area > 0 ? item.area : 0
            items.append((profile, weight))
        }
        return Self.adaptiveBackdrop(from: items, flipped: flipped)
    }

    /// Soft gradient backdrop generator (pure local, deterministic, texture-free):
    /// 1. Locks the most vivid coherent hue family across placed photos as the anchor.
    /// 2. Picks a gentle analogous companion: a real secondary hue in the photos pulls the far end
    ///    of the gradient at most 28° toward itself; otherwise a quiet 14° drift. Never a rainbow.
    /// 3. Chooses airy light for everyday photos and a deep mat for night / low-key photos;
    ///    `flipped` swaps that polarity so a second click offers the other mood.
    /// 4. Designs every color in OKLCh with very low chroma, so the result reads as a calm colour
    ///    with a breath of light rather than a pattern.
    nonisolated static func adaptiveBackdrop(
        from items: [(profile: PhotoProfile, area: Double)],
        flipped: Bool = false
    ) -> BackdropResult? {
        guard !items.isEmpty else { return nil }
        let totalArea = items.reduce(0.0) { $0 + ($1.area > 0 ? $1.area : 0) }
        let binCount = PhotoProfile.binCount
        var combined = Array(repeating: HueBin(), count: binCount)
        var avgValue = 0.0
        var avgChromaticDensity = 0.0

        for item in items {
            let weight = totalArea > 0
                ? (item.area > 0 ? item.area / totalArea : 0)
                : (1.0 / Double(items.count))
            let denom = max(1.0, item.profile.pixelCount)
            avgValue += weight * item.profile.meanValue
            avgChromaticDensity += weight * (item.profile.chromaticWeight / denom)
            for index in 0..<binCount {
                let source = item.profile.bins[index]
                let scale = weight / denom
                combined[index].weight += source.weight * scale
                combined[index].sinSum += source.sinSum * scale
                combined[index].cosSum += source.cosSum * scale
                combined[index].satSum += source.satSum * scale
                combined[index].valSum += source.valSum * scale
            }
        }

        // 1. Anchor: the strongest hue family, mildly favouring vivid clusters.
        var anchorIndex = 0
        var anchorScore = -1.0
        for index in 0..<binCount {
            let prev = combined[(index + binCount - 1) % binCount]
            let curr = combined[index]
            let next = combined[(index + 1) % binCount]
            let smoothedWeight = 0.20 * prev.weight + 0.60 * curr.weight + 0.20 * next.weight
            let clusterW = prev.weight + curr.weight + next.weight
            let clusterSat = clusterW > 0 ? (prev.satSum + curr.satSum + next.satSum) / clusterW : 0
            let score = smoothedWeight * (0.55 + 0.45 * clusterSat)
            if score > anchorScore {
                anchorScore = score
                anchorIndex = index
            }
        }

        var clusterWeight = 0.0
        var sinSum = 0.0
        var cosSum = 0.0
        var satSum = 0.0
        for offset in -1...1 {
            let bin = combined[(anchorIndex + offset + binCount) % binCount]
            clusterWeight += bin.weight
            sinSum += bin.sinSum
            cosSum += bin.cosSum
            satSum += bin.satSum
        }

        // 3. Polarity: everyday photos sit on airy light; night / low-key photos on a deep mat.
        let daylight = smoothstep(edge0: 0.22, edge1: 0.38, x: avgValue)
        let dark = (daylight < 0.5) != flipped
        let anchorSat = clusterWeight > 0 ? satSum / clusterWeight : 0
        let isMonochrome = avgChromaticDensity < 0.012 || clusterWeight <= 0 || anchorSat < 0.08

        let anchorHue: Double
        let farHue: Double
        let chroma: Double
        if isMonochrome {
            // Neutral gallery mat: warm paper in light, cool graphite in dark.
            anchorHue = dark ? 255 : 75
            farHue = anchorHue
            chroma = dark ? 0.010 : 0.008
        } else {
            let anchor = wrapHue(atan2(sinSum, cosSum) / (2 * .pi))
            // RGB-HSB hue to OKLCh hue keeps lightness/chroma design perceptual.
            let anchorRGB = hsbToSRGB(hue: anchor, saturation: 0.6, brightness: 0.8)
            anchorHue = OKLab(BackgroundColor(red: anchorRGB.x, green: anchorRGB.y, blue: anchorRGB.z)).hueDegrees

            // 2. Analogous companion from a real secondary hue family when the photos have one.
            var bestDelta: Double?
            var bestScore = 0.0
            for index in 0..<binCount {
                let distance = min(abs(index - anchorIndex), binCount - abs(index - anchorIndex))
                guard distance >= 2 else { continue }
                let bin = combined[index]
                guard bin.weight >= clusterWeight * 0.15 else { continue }
                let binSat = bin.weight > 0 ? bin.satSum / bin.weight : 0
                let score = bin.weight * (0.4 + 0.6 * binSat)
                guard score > bestScore else { continue }
                let binRGB = hsbToSRGB(hue: wrapHue(atan2(bin.sinSum, bin.cosSum) / (2 * .pi)), saturation: 0.6, brightness: 0.8)
                let binHue = OKLab(BackgroundColor(red: binRGB.x, green: binRGB.y, blue: binRGB.z)).hueDegrees
                bestScore = score
                bestDelta = signedHueDeltaDegrees(from: anchorHue / 360, to: binHue / 360)
            }
            let drift = bestDelta.map { min(28, max(-28, $0 * 0.4)) } ?? 14
            farHue = anchorHue + drift
            chroma = dark
                ? min(0.058, max(0.030, 0.024 + 0.046 * anchorSat))
                : min(0.040, max(0.016, 0.012 + 0.036 * anchorSat))
        }

        let lit: OKLab
        let base: OKLab
        let deep: OKLab
        let glow: OKLab
        let pool: OKLab
        let glowOpacity: Double
        let poolOpacity: Double
        if dark {
            let l = 0.30 + 0.04 * min(1, max(0, avgValue - 0.2))
            lit = OKLab(lightness: l + 0.055, chroma: chroma * 0.85, hueDegrees: anchorHue - 6)
            base = OKLab(lightness: l, chroma: chroma, hueDegrees: anchorHue)
            deep = OKLab(lightness: l - 0.075, chroma: chroma * 1.05, hueDegrees: farHue)
            glow = OKLab(lightness: l + 0.13, chroma: chroma * 1.1, hueDegrees: anchorHue - 4)
            pool = OKLab(lightness: l - 0.02, chroma: chroma * 1.2, hueDegrees: farHue)
            glowOpacity = 0.30
            poolOpacity = 0.22
        } else {
            let l = 0.925 + 0.02 * min(1, max(0, avgValue - 0.5))
            lit = OKLab(lightness: min(0.985, l + 0.035), chroma: chroma * 0.6, hueDegrees: anchorHue - 6)
            base = OKLab(lightness: l, chroma: chroma, hueDegrees: anchorHue)
            deep = OKLab(lightness: l - 0.045, chroma: chroma * 1.25, hueDegrees: farHue)
            glow = OKLab(lightness: 0.99, chroma: chroma * 0.35, hueDegrees: anchorHue)
            pool = OKLab(lightness: l - 0.06, chroma: chroma * 1.35, hueDegrees: farHue)
            glowOpacity = 0.55
            poolOpacity = 0.20
        }

        let backdrop = CanvasBackdrop(
            stops: [lit.srgb, base.srgb, deep.srgb],
            angle: 52 * .pi / 180,
            blobs: [
                CanvasBackdrop.MeshBlob(x: 0.16, y: 0.08, radius: 1.05, color: glow.srgb, opacity: glowOpacity),
                CanvasBackdrop.MeshBlob(x: 0.92, y: 0.96, radius: 0.85, color: pool.srgb, opacity: poolOpacity),
            ]
        )
        return BackdropResult(color: base.srgb, backdrop: backdrop)
    }

    nonisolated static func softBackground(from items: [(profile: PhotoProfile, area: Double)]) -> BackgroundColor? {
        guard !items.isEmpty else { return nil }
        let totalArea = items.reduce(0.0) { $0 + ($1.area > 0 ? $1.area : 0) }
        let binCount = PhotoProfile.binCount
        var combined = Array(repeating: HueBin(), count: binCount)
        var avgValue = 0.0
        var avgChromaticDensity = 0.0

        for item in items {
            let weight = totalArea > 0
                ? (item.area > 0 ? item.area / totalArea : 0)
                : (1.0 / Double(items.count))
            let denom = max(1.0, item.profile.pixelCount)
            avgValue += weight * item.profile.meanValue
            avgChromaticDensity += weight * (item.profile.chromaticWeight / denom)
            for index in 0..<binCount {
                let source = item.profile.bins[index]
                let scale = weight / denom
                combined[index].weight += source.weight * scale
                combined[index].sinSum += source.sinSum * scale
                combined[index].cosSum += source.cosSum * scale
                combined[index].satSum += source.satSum * scale
                combined[index].valSum += source.valSum * scale
            }
        }

        // Smooth circular hue histogram to pick the strongest coherent color family.
        var peakIndex = 0
        var peakScore = -1.0
        for index in 0..<binCount {
            let prev = combined[(index + binCount - 1) % binCount].weight
            let curr = combined[index].weight
            let next = combined[(index + 1) % binCount].weight
            let score = 0.20 * prev + 0.60 * curr + 0.20 * next
            if score > peakScore {
                peakScore = score
                peakIndex = index
            }
        }

        var clusterWeight = 0.0
        var sinSum = 0.0
        var cosSum = 0.0
        var satSum = 0.0
        for offset in -1...1 {
            let bin = combined[(peakIndex + offset + binCount) % binCount]
            clusterWeight += bin.weight
            sinSum += bin.sinSum
            cosSum += bin.cosSum
            satSum += bin.satSum
        }

        let daylight = smoothstep(edge0: 0.22, edge1: 0.38, x: avgValue)

        // Genuinely monochrome photos get a clean neutral gallery mat (warm paper or deep charcoal).
        let dominantSat = clusterWeight > 0 ? satSum / clusterWeight : 0
        if avgChromaticDensity < 0.012 || clusterWeight <= 0 || dominantSat < 0.08 {
            let light = SIMD3<Double>(0.937, 0.925, 0.910)
            let dark = SIMD3<Double>(0.145, 0.145, 0.153)
            let mixed = dark + (light - dark) * daylight
            return BackgroundColor(red: mixed.x, green: mixed.y, blue: mixed.z)
        }

        var hue = atan2(sinSum, cosSum) / (2 * .pi)
        if hue < 0 { hue += 1 }

        // Soft editorial bias: airy tinted paper for normal/bright photos, rich deep mat for night/low-key.
        let lightVal = min(0.91, max(0.83, 0.82 + 0.09 * avgValue))
        let lightSat = min(0.26, max(0.15, 0.14 + 0.14 * dominantSat))
        let darkVal = min(0.30, max(0.20, 0.20 + 0.30 * avgValue))
        let darkSat = min(0.40, max(0.26, 0.25 + 0.18 * dominantSat))

        let targetVal = darkVal + (lightVal - darkVal) * daylight
        var targetSat = darkSat + (lightSat - darkSat) * daylight

        // Soften perceptually intense HSV greens slightly so botanical hues stay calm and refined.
        let hueDeg = hue * 360
        if hueDeg > 80 && hueDeg < 165 {
            let distance = abs(hueDeg - 122.5) / 42.5
            let greenFactor = 0.80 + 0.20 * min(1, max(0, distance))
            targetSat *= greenFactor
        }

        let rgb = hsbToSRGB(hue: hue, saturation: targetSat, brightness: targetVal)
        return BackgroundColor(red: rgb.x, green: rgb.y, blue: rgb.z)
    }

    func tone(of asset: PhotoAsset) async -> PhotoTone? {
        guard let profile = await profile(of: asset) else { return nil }
        return Self.tone(of: profile)
    }

    nonisolated static func tone(of profile: PhotoProfile) -> PhotoTone {
        let mean = profile.meanLinearRGB
        return PhotoTone(color: BackgroundColor(red: sRGB(mean.x), green: sRGB(mean.y), blue: sRGB(mean.z)))
    }

    /// The point uses top-left coordinates normalized to the displayed photo.
    func sample(_ asset: PhotoAsset, at point: CGPoint) async -> BackgroundColor? {
        guard let image = await images.image(for: PreviewRequest(asset: asset, pixels: 1440)),
              !Task.isCancelled else { return nil }
        let x = min(image.width - 1, max(0, Int(point.x * Double(image.width))))
        let y = min(image.height - 1, max(0, Int(point.y * Double(image.height))))
        guard let patch = image.cropping(to: CGRect(x: x, y: y, width: 1, height: 1)),
              let value = Self.averageLinear(patch) else { return nil }
        return BackgroundColor(red: Self.sRGB(value.x), green: Self.sRGB(value.y), blue: Self.sRGB(value.z))
    }

    private func profile(of asset: PhotoAsset) async -> PhotoProfile? {
        guard !Task.isCancelled else { return nil }
        if let cached = profiles[asset] { return cached }
        guard let image = await images.image(for: PreviewRequest(asset: asset, pixels: 96)),
              !Task.isCancelled, let analyzed = Self.analyze(image) else { return nil }
        if profiles.count >= 800 { profiles.removeAll(keepingCapacity: true) }
        profiles[asset] = analyzed
        return analyzed
    }

    nonisolated static func analyze(_ image: CGImage) -> PhotoProfile? {
        let side = 48
        guard let srgbSpace = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                data: nil, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: srgbSpace, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              ), let data = context.data else { return nil }

        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
        let bytes = data.assumingMemoryBound(to: UInt8.self)

        let binCount = PhotoProfile.binCount
        var bins = Array(repeating: HueBin(), count: binCount)
        var pixelCount = 0.0
        var chromaticWeight = 0.0
        var valueSum = 0.0
        var luminanceSum = 0.0
        var linearSum = SIMD3<Double>.zero

        for offset in stride(from: 0, to: side * side * 4, by: 4) {
            let alpha = Double(bytes[offset + 3]) / 255.0
            guard alpha > 0.05 else { continue }
            let r = min(1, Double(bytes[offset]) / (255.0 * alpha))
            let g = min(1, Double(bytes[offset + 1]) / (255.0 * alpha))
            let b = min(1, Double(bytes[offset + 2]) / (255.0 * alpha))

            pixelCount += alpha
            linearSum += SIMD3(linear(r), linear(g), linear(b)) * alpha
            luminanceSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) * alpha

            let (h, s, v) = srgbToHSB(r: r, g: g, b: b)
            valueSum += v * alpha

            // Weight chromatic pixels while suppressing near-black noise and blown highlights.
            let shadowGate = smoothstep(edge0: 0.08, edge1: 0.22, x: v)
            let highlightGate = 1.0 - 0.55 * smoothstep(edge0: 0.90, edge1: 0.99, x: v)
            if s >= 0.08 && shadowGate > 0 {
                let w = alpha * pow(s, 1.35) * shadowGate * highlightGate
                let index = min(binCount - 1, max(0, Int(h * Double(binCount))))
                let angle = h * 2 * .pi
                bins[index].weight += w
                bins[index].sinSum += sin(angle) * w
                bins[index].cosSum += cos(angle) * w
                bins[index].satSum += s * w
                bins[index].valSum += v * w
                chromaticWeight += w
            }
        }

        guard pixelCount > 0 else { return nil }
        return PhotoProfile(
            bins: bins,
            pixelCount: pixelCount,
            chromaticWeight: chromaticWeight,
            meanValue: valueSum / pixelCount,
            meanLuminance: luminanceSum / pixelCount,
            meanLinearRGB: linearSum / pixelCount
        )
    }

    nonisolated static func syntheticProfile(red: Double, green: Double, blue: Double) -> PhotoProfile {
        let (h, s, v) = srgbToHSB(r: red, g: green, b: blue)
        var bins = Array(repeating: HueBin(), count: PhotoProfile.binCount)
        var chromaticWeight = 0.0
        let shadowGate = smoothstep(edge0: 0.08, edge1: 0.22, x: v)
        let highlightGate = 1.0 - 0.55 * smoothstep(edge0: 0.90, edge1: 0.99, x: v)
        if s >= 0.08 && shadowGate > 0 {
            let w = pow(s, 1.35) * shadowGate * highlightGate
            let index = min(PhotoProfile.binCount - 1, max(0, Int(h * Double(PhotoProfile.binCount))))
            let angle = h * 2 * .pi
            bins[index] = HueBin(weight: w, sinSum: sin(angle) * w, cosSum: cos(angle) * w, satSum: s * w, valSum: v * w)
            chromaticWeight = w
        }
        return PhotoProfile(
            bins: bins,
            pixelCount: 1,
            chromaticWeight: chromaticWeight,
            meanValue: v,
            meanLuminance: 0.2126 * red + 0.7152 * green + 0.0722 * blue,
            meanLinearRGB: SIMD3(linear(red), linear(green), linear(blue))
        )
    }

    private static func averageLinear(_ image: CGImage) -> SIMD3<Double>? {
        let side = 16
        guard let space = CGColorSpace(name: CGColorSpace.linearSRGB),
              let context = CGContext(
                data: nil, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              ), let data = context.data else { return nil }

        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
        let bytes = data.assumingMemoryBound(to: UInt8.self)
        var total = SIMD3<Double>.zero
        var alpha: Double = 0
        for offset in stride(from: 0, to: side * side * 4, by: 4) {
            total += SIMD3(Double(bytes[offset]), Double(bytes[offset + 1]), Double(bytes[offset + 2]))
            alpha += Double(bytes[offset + 3])
        }
        return alpha > 0 ? total / alpha : nil
    }

    private nonisolated static func srgbToHSB(r: Double, g: Double, b: Double) -> (h: Double, s: Double, v: Double) {
        let maxC = max(r, max(g, b))
        let minC = min(r, min(g, b))
        let delta = maxC - minC
        let v = maxC
        let s = maxC > 0 ? delta / maxC : 0
        var h = 0.0
        if delta > 0 {
            if maxC == r {
                h = ((g - b) / delta).truncatingRemainder(dividingBy: 6)
            } else if maxC == g {
                h = (b - r) / delta + 2
            } else {
                h = (r - g) / delta + 4
            }
            h /= 6
            if h < 0 { h += 1 }
        }
        return (h, s, v)
    }

    private nonisolated static func hsbToSRGB(hue: Double, saturation: Double, brightness: Double) -> SIMD3<Double> {
        let h = (hue.truncatingRemainder(dividingBy: 1) + 1).truncatingRemainder(dividingBy: 1) * 6
        let c = brightness * saturation
        let x = c * (1 - abs(h.truncatingRemainder(dividingBy: 2) - 1))
        let m = brightness - c
        let rgb: SIMD3<Double>
        switch Int(h) {
        case 0: rgb = SIMD3(c, x, 0)
        case 1: rgb = SIMD3(x, c, 0)
        case 2: rgb = SIMD3(0, c, x)
        case 3: rgb = SIMD3(0, x, c)
        case 4: rgb = SIMD3(x, 0, c)
        default: rgb = SIMD3(c, 0, x)
        }
        return rgb + SIMD3(repeating: m)
    }

    private nonisolated static func smoothstep(edge0: Double, edge1: Double, x: Double) -> Double {
        let t = min(1, max(0, (x - edge0) / (edge1 - edge0)))
        return t * t * (3 - 2 * t)
    }

    private nonisolated static func linear(_ srgb: Double) -> Double {
        srgb <= 0.04045 ? srgb / 12.92 : pow((srgb + 0.055) / 1.055, 2.4)
    }

    private nonisolated static func sRGB(_ linear: Double) -> Double {
        linear <= 0.0031308 ? 12.92 * linear : 1.055 * pow(linear, 1 / 2.4) - 0.055
    }

    private nonisolated static func wrapHue(_ hue: Double) -> Double {
        let wrapped = hue.truncatingRemainder(dividingBy: 1.0)
        return wrapped < 0 ? wrapped + 1.0 : wrapped
    }

    private nonisolated static func signedHueDeltaDegrees(from a: Double, to b: Double) -> Double {
        var delta = (b - a) * 360.0
        while delta > 180.0 { delta -= 360.0 }
        while delta < -180.0 { delta += 360.0 }
        return delta
    }
}
