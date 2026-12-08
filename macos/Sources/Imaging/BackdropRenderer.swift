import CoreGraphics
import Foundation
import os

/// Renders a `CanvasBackdrop` as a clean, texture-free soft gradient:
/// 1. A linear gradient along `spec.angle`, its stops interpolated in OKLab so midtones stay clean.
/// 2. Soft radial light glows with a Gaussian-like falloff.
///
/// 3. 智能填充's edge light (`SmartLightField`) when the spec carries one and its photos are placed.
///
/// No noise, grain, flow field or vignette is ever drawn. Thread-safe and byte-bounded via `NSCache`,
/// so preview, thumbnails, SDR export and HDR export share identical pixels.
enum BackdropRenderer {
    static let previewMaxPixels = 480
    static let exportMaxPixels = 1536

    private final class CacheKey: NSObject, Sendable {
        let spec: CanvasBackdrop
        let width: Int
        let height: Int
        /// Light source frames rounded to whole canvas pixels (−1 for a missing photo).
        let frames: [Int]

        init(spec: CanvasBackdrop, width: Int, height: Int, frames: [Int]) {
            self.spec = spec
            self.width = width
            self.height = height
            self.frames = frames
        }

        override var hash: Int {
            var hasher = Hasher()
            hasher.combine(spec)
            hasher.combine(width)
            hasher.combine(height)
            hasher.combine(frames)
            return hasher.finalize()
        }

        override func isEqual(_ object: Any?) -> Bool {
            guard let other = object as? CacheKey else { return false }
            return width == other.width && height == other.height && frames == other.frames && spec == other.spec
        }
    }

    private struct CacheBox: @unchecked Sendable {
        let storage = NSCache<CacheKey, CGImage>()
        init() {
            storage.totalCostLimit = 32 * 1024 * 1024
        }
    }

    private static let cache = OSAllocatedUnfairLock(initialState: CacheBox())

    /// `lightFrames` are the photo frames of `spec.light`'s sources (canvas pixels, top-left origin),
    /// as `CanvasBackdrop.lightFrames(page:placements:)` resolves them; omit them for a plain mat.
    static func image(
        for spec: CanvasBackdrop, canvasSize: PixelSize, maxPixels: Int, lightFrames: [CGRect?] = []
    ) -> CGImage? {
        guard spec.isValid, canvasSize.width > 0, canvasSize.height > 0, maxPixels > 0 else { return nil }
        let target = targetSize(for: canvasSize, maxPixels: maxPixels)
        let frames = spec.light == nil ? [] : lightFrames.flatMap { frame -> [Int] in
            guard let frame else { return [-1] }
            return [frame.minX, frame.minY, frame.width, frame.height].map { Int($0.rounded()) }
        }
        let key = CacheKey(spec: spec, width: target.width, height: target.height, frames: frames)
        if let hit = cache.withLock({ $0.storage.object(forKey: key) }) {
            return hit
        }
        guard let rendered = render(
            spec: spec, width: target.width, height: target.height, canvas: canvasSize, lightFrames: lightFrames
        ) else { return nil }
        let cost = rendered.bytesPerRow * rendered.height
        cache.withLock { $0.storage.setObject(rendered, forKey: key, cost: cost) }
        return rendered
    }

    private static func targetSize(for canvas: PixelSize, maxPixels: Int) -> PixelSize {
        let longest = max(canvas.width, canvas.height)
        guard longest > maxPixels else { return canvas }
        let scale = Double(maxPixels) / Double(longest)
        return PixelSize(
            width: max(8, Int((Double(canvas.width) * scale).rounded())),
            height: max(8, Int((Double(canvas.height) * scale).rounded()))
        )
    }

    private static func render(
        spec: CanvasBackdrop, width: Int, height: Int, canvas: PixelSize, lightFrames: [CGRect?]
    ) -> CGImage? {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.noneSkipLast.rawValue
              ) else { return nil }
        draw(spec, in: context, size: CGSize(width: width, height: height), space: space)
        if let field = SmartLightField(spec: spec, frames: lightFrames, canvas: canvas), let data = context.data {
            field.apply(
                to: data.assumingMemoryBound(to: UInt8.self), width: width, height: height, bytesPerRow: context.bytesPerRow
            )
        }
        return context.makeImage()
    }

    private static func draw(_ spec: CanvasBackdrop, in context: CGContext, size: CGSize, space: CGColorSpace) {
        let width = size.width
        let height = size.height
        // Work in top-left coordinates like the spec; Core Graphics bitmaps are bottom-left.
        context.translateBy(x: 0, y: height)
        context.scaleBy(x: 1, y: -1)

        // 1. Linear OKLab gradient. Endpoints span the projected canvas so both corners land on the outer stops.
        let direction = CGPoint(x: cos(spec.angle), y: sin(spec.angle))
        let halfLength = (abs(width * direction.x) + abs(height * direction.y)) / 2
        let center = CGPoint(x: width / 2, y: height / 2)
        let start = CGPoint(x: center.x - direction.x * halfLength, y: center.y - direction.y * halfLength)
        let end = CGPoint(x: center.x + direction.x * halfLength, y: center.y + direction.y * halfLength)
        if let gradient = linearGradient(spec.stops, space: space) {
            context.drawLinearGradient(gradient, start: start, end: end, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        }

        // 2. Soft radial glows.
        let shortSide = min(width, height)
        for blob in spec.blobs where blob.opacity > 0 {
            guard let gradient = glowGradient(color: blob.color, opacity: blob.opacity, space: space) else { continue }
            let glowCenter = CGPoint(x: blob.x * width, y: blob.y * height)
            context.drawRadialGradient(
                gradient,
                startCenter: glowCenter, startRadius: 0,
                endCenter: glowCenter, endRadius: blob.radius * shortSide,
                options: []
            )
        }
    }

    private static func linearGradient(_ stops: [BackgroundColor], space: CGColorSpace) -> CGGradient? {
        guard stops.count >= 2 else { return nil }
        let labs = stops.map(OKLab.init)
        let samples = 32
        var components: [CGFloat] = []
        var locations: [CGFloat] = []
        components.reserveCapacity(samples * 4)
        for index in 0..<samples {
            let t = Double(index) / Double(samples - 1)
            let scaled = t * Double(labs.count - 1)
            let lower = min(labs.count - 2, Int(scaled))
            let local = scaled - Double(lower)
            // Smootherstep inside each segment so stop joins never show a visible crease.
            let eased = local * local * local * (local * (local * 6 - 15) + 10)
            let color = labs[lower].mixed(with: labs[lower + 1], eased).srgb
            components += [color.red, color.green, color.blue, 1]
            locations.append(t)
        }
        return CGGradient(colorSpace: space, colorComponents: components, locations: locations, count: samples)
    }

    private static func glowGradient(color: BackgroundColor, opacity: Double, space: CGColorSpace) -> CGGradient? {
        let samples = 16
        var components: [CGFloat] = []
        var locations: [CGFloat] = []
        for index in 0..<samples {
            let t = Double(index) / Double(samples - 1)
            // Gaussian-like falloff that reaches exactly zero at the rim.
            let falloff = exp(-4.2 * t * t) * (1 - t * t)
            components += [color.red, color.green, color.blue, opacity * falloff]
            locations.append(t)
        }
        return CGGradient(colorSpace: space, colorComponents: components, locations: locations, count: samples)
    }
}
