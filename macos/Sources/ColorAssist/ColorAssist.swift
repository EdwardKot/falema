import CoreGraphics
import Foundation

/// Local colour analysis of placed photos: the tone-on-tone gallery mat (`adaptiveBackdrop`),
/// the muted solid fallback, per-photo tone and the eyedropper.
actor ColorAssist {
    struct Contribution: Equatable, Sendable {
        let asset: PhotoAsset
        let area: Double
        /// The photo's frame on the canvas (pixels, top-left origin); with it 智能填充 adds edge light.
        var frame: CGRect? = nil
    }

    /// Where one analysed photo sits, so its edge light can be anchored to it.
    struct LightPlacement: Sendable {
        let photo: String
        let frame: CGRect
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
        /// OKLab lightness histogram (`lightnessBins` buckets over 0...1), normalized to sum 1.
        let lightness: [Double]
        /// The grade's colour cast: mean OKLab a/b of mid-tone pixels, with vivid accents
        /// strongly down-weighted so a red chair or a street lamp cannot steer it.
        let castA: Double
        let castB: Double
        /// How much of the photo counted toward the cast (0...1), so a small all-red photo weighs little.
        let castWeight: Double
        /// Edge strips for 智能填充's light.
        let edges: EdgeStrips

        static let lightnessBins = 32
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

    func adaptiveBackdrop(
        weighted contributions: [Contribution], canvas: PixelSize? = nil
    ) async -> BackdropResult? {
        guard !contributions.isEmpty else { return nil }
        var items: [(profile: PhotoProfile, area: Double)] = []
        items.reserveCapacity(contributions.count)
        for item in contributions {
            guard let profile = await profile(of: item.asset) else { return nil }
            let weight = item.area.isFinite && item.area > 0 ? item.area : 0
            items.append((profile, weight))
        }
        let placements = contributions.map { item in
            item.frame.map { LightPlacement(photo: item.asset.id.absoluteString, frame: $0) }
        }
        return Self.adaptiveBackdrop(from: items, placements: placements, canvas: canvas)
    }

    /// Tone-on-tone gallery mat (pure local, deterministic, texture-free).
    ///
    /// A good mat recedes: it shares the photographs' grade instead of repeating their loudest
    /// accent, and it sits outside their tonal range instead of in the muddy middle.
    /// 1. Hue and strength come from the grade's colour cast (mid-tones, accents down-weighted),
    ///    so teal-graded streets get slate, golden hour gets warm paper, black-and-white gets neutral.
    /// 2. Light mat sits just above the photos' highlights; dark mat sits just above their shadows,
    ///    never a lit brown frame around a night scene. Low-key sets default dark.
    /// 3. One hue only, very low chroma, a gentle light fall-off and one soft glow: no hue shifts.
    /// 4. 智能填充: with `placements` (aligned with `items`) and `canvas`, each placed photo's edge
    ///    colours spill into the margin around it as light (`CanvasBackdrop.SmartLight`). The more
    ///    neighbouring photos clash, the more neutral the mat (−70 % chroma at full clash).
    nonisolated static func adaptiveBackdrop(
        from items: [(profile: PhotoProfile, area: Double)],
        placements: [LightPlacement?] = [],
        canvas: PixelSize? = nil
    ) -> BackdropResult? {
        guard !items.isEmpty else { return nil }
        let totalArea = items.reduce(0.0) { $0 + ($1.area > 0 ? $1.area : 0) }
        var histogram = Array(repeating: 0.0, count: PhotoProfile.lightnessBins)
        var sumA = 0.0
        var sumB = 0.0
        var castWeight = 0.0
        for item in items {
            let weight = totalArea > 0 ? max(0, item.area) / totalArea : 1.0 / Double(items.count)
            for (index, share) in item.profile.lightness.enumerated() where index < histogram.count {
                histogram[index] += share * weight
            }
            let castShare = weight * item.profile.castWeight
            sumA += item.profile.castA * castShare
            sumB += item.profile.castB * castShare
            castWeight += castShare
        }
        let castA = castWeight > 0 ? sumA / castWeight : 0
        let castB = castWeight > 0 ? sumB / castWeight : 0

        let shadows = percentile(0.10, of: histogram)
        let median = percentile(0.50, of: histogram)
        let highlights = percentile(0.92, of: histogram)
        let dark = median < 0.32

        var placed: [(strips: EdgeStrips, photo: String, frame: CGRect)] = []
        if let canvas, canvas.width > 0, canvas.height > 0 {
            for (item, placement) in zip(items, placements) {
                guard let placement, placement.frame.width >= 1, placement.frame.height >= 1 else { continue }
                placed.append((item.profile.edges, placement.photo, placement.frame))
            }
        }
        let conflict = canvas.map { canvas in
            EdgeStrips.conflict(placed.map { ($0.strips, $0.frame) }, canvas: canvas)
        } ?? 0
        let keepChroma = 1 - 0.7 * conflict

        let shared = EdgeStrips.sharedHue(placed.map { $0.strips })
        let castChroma = max(shared == nil ? 0 : 0.012, (castA * castA + castB * castB).squareRoot())
        let castHue = shared ?? OKLab(l: 0.5, a: castA, b: castB).hueDegrees
        let neutral = castChroma < 0.004
        // Pale tints of orange-red read as pink and of cyan as mint; real mats are warm paper or
        // blue-grey, so the light variant leans toward the nearer of those two hues.
        let hue = dark ? castHue : paperHue(castHue)

        let lit: OKLab
        let base: OKLab
        let deep: OKLab
        let glow: OKLab
        let glowOpacity: Double
        if dark {
            let l = min(0.25, max(0.16, shadows + 0.11))
            let chroma = neutral ? 0 : min(0.020, max(0.005, 0.45 * castChroma + 0.003)) * keepChroma
            lit = OKLab(lightness: l + 0.03, chroma: chroma * 0.95, hueDegrees: hue)
            base = OKLab(lightness: l, chroma: chroma, hueDegrees: hue)
            deep = OKLab(lightness: max(0.09, l - 0.05), chroma: chroma * 1.1, hueDegrees: hue)
            glow = OKLab(lightness: l + 0.07, chroma: chroma * 0.9, hueDegrees: hue)
            glowOpacity = 0.22
        } else {
            let l = min(0.965, max(0.935, highlights + 0.02))
            let chroma = neutral ? 0 : min(0.024, max(0.006, 0.55 * castChroma + 0.004)) * keepChroma
            lit = OKLab(lightness: min(0.985, l + 0.018), chroma: chroma * 0.7, hueDegrees: hue)
            base = OKLab(lightness: l, chroma: chroma, hueDegrees: hue)
            deep = OKLab(lightness: l - 0.035, chroma: chroma * 1.15, hueDegrees: hue)
            glow = OKLab(lightness: 0.99, chroma: chroma * 0.3, hueDegrees: hue)
            glowOpacity = 0.4
        }

        let light: CanvasBackdrop.SmartLight? = placed.isEmpty ? nil : CanvasBackdrop.SmartLight(
            dark: dark,
            reach: 0.28,
            strength: 0.55,
            harmony: 0.22,
            seam: 1.0,
            conflict: conflict,
            keyHue: neutral ? nil : castHue,
            sources: placed.prefix(16).map { item in
                CanvasBackdrop.SmartLight.Source(
                    photo: item.photo,
                    top: item.strips.top.map(\.srgb),
                    bottom: item.strips.bottom.map(\.srgb),
                    left: item.strips.left.map(\.srgb),
                    right: item.strips.right.map(\.srgb)
                )
            }
        )
        let backdrop = CanvasBackdrop(
            stops: [lit.srgb, base.srgb, deep.srgb],
            angle: 62 * .pi / 180,
            blobs: [CanvasBackdrop.MeshBlob(x: 0.2, y: 0.04, radius: 1.0, color: glow.srgb, opacity: glowOpacity)],
            light: light
        )
        return BackdropResult(color: base.srgb, backdrop: backdrop)
    }

    nonisolated static func paperHue(_ hue: Double) -> Double {
        var best = hue
        var bestDistance = Double.infinity
        for anchor in [78.0, 240.0] {
            var delta = (anchor - hue).truncatingRemainder(dividingBy: 360)
            if delta > 180 { delta -= 360 }
            if delta < -180 { delta += 360 }
            guard abs(delta) <= 80, abs(delta) < bestDistance else { continue }
            bestDistance = abs(delta)
            best = hue + 0.65 * delta
        }
        return (best + 360).truncatingRemainder(dividingBy: 360)
    }

    /// Lightness at which the cumulative histogram reaches `fraction` (bucket-interpolated).
    nonisolated static func percentile(_ fraction: Double, of histogram: [Double]) -> Double {
        let total = histogram.reduce(0, +)
        guard total > 0 else { return 0.5 }
        let target = fraction * total
        var running = 0.0
        for (index, share) in histogram.enumerated() {
            if running + share >= target, share > 0 {
                let within = (target - running) / share
                return (Double(index) + within) / Double(histogram.count)
            }
            running += share
        }
        return 1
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
        var lightness = Array(repeating: 0.0, count: PhotoProfile.lightnessBins)
        var cast = CastAccumulator()

        for offset in stride(from: 0, to: side * side * 4, by: 4) {
            let alpha = Double(bytes[offset + 3]) / 255.0
            guard alpha > 0.05 else { continue }
            let r = min(1, Double(bytes[offset]) / (255.0 * alpha))
            let g = min(1, Double(bytes[offset + 1]) / (255.0 * alpha))
            let b = min(1, Double(bytes[offset + 2]) / (255.0 * alpha))

            pixelCount += alpha
            linearSum += SIMD3(linear(r), linear(g), linear(b)) * alpha
            luminanceSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) * alpha
            let lab = OKLab(BackgroundColor(red: r, green: g, blue: b))
            lightness[min(PhotoProfile.lightnessBins - 1, max(0, Int(lab.l * Double(PhotoProfile.lightnessBins))))] += alpha
            cast.add(lab, weight: alpha)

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
            meanLinearRGB: linearSum / pixelCount,
            lightness: lightness.map { $0 / pixelCount },
            castA: cast.a,
            castB: cast.b,
            castWeight: cast.weight / pixelCount,
            edges: EdgeStrips.sample(image) ?? .uniform(OKLab(l: 0.5, a: cast.a, b: cast.b))
        )
    }

    /// Mean OKLab a/b of the mid-tones: deep shadows and clipped highlights carry no reliable
    /// colour, and saturated accents fall off as 1 / (1 + (C / 0.05)²).
    private struct CastAccumulator {
        private var sumA = 0.0
        private var sumB = 0.0
        private(set) var weight = 0.0

        mutating func add(_ lab: OKLab, weight alpha: Double) {
            let midtone = ColorAssist.smoothstep(edge0: 0.12, edge1: 0.30, x: lab.l)
                * (1 - ColorAssist.smoothstep(edge0: 0.92, edge1: 0.99, x: lab.l))
            let calm = 1 / (1 + pow(lab.chroma / 0.05, 2))
            let w = alpha * midtone * calm
            sumA += lab.a * w
            sumB += lab.b * w
            weight += w
        }

        var a: Double { weight > 0 ? sumA / weight : 0 }
        var b: Double { weight > 0 ? sumB / weight : 0 }
    }

    nonisolated static func syntheticProfile(red: Double, green: Double, blue: Double) -> PhotoProfile {
        let (h, s, v) = srgbToHSB(r: red, g: green, b: blue)
        let lab = OKLab(BackgroundColor(red: red, green: green, blue: blue))
        var cast = CastAccumulator()
        cast.add(lab, weight: 1)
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
            meanLinearRGB: SIMD3(linear(red), linear(green), linear(blue)),
            lightness: {
                var bins = Array(repeating: 0.0, count: PhotoProfile.lightnessBins)
                bins[min(PhotoProfile.lightnessBins - 1, Int(lab.l * Double(PhotoProfile.lightnessBins)))] = 1
                return bins
            }(),
            castA: cast.a,
            castB: cast.b,
            castWeight: cast.weight,
            edges: .uniform(lab)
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

    nonisolated static func smoothstep(edge0: Double, edge1: Double, x: Double) -> Double {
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
