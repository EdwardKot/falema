import Foundation

/// Data-driven soft gradient backdrop ("Backdrops are data, not code").
/// Generated locally by ColorAssist from placed photos and rendered identically across live
/// preview, thumbnails, SDR export and HDR export. It is deliberately texture-free: a smooth
/// OKLab gradient plus at most a few very soft light glows, nothing procedural or noisy.
///
/// v0.0.17 specs also carried silk flow-field, vignette, grain and seed fields; synthesized
/// decoding ignores those keys, so such projects open and render as clean gradients.
struct CanvasBackdrop: Codable, Equatable, Hashable, Sendable {
    /// A soft radial light pool. Position is normalized to the canvas (top-left origin);
    /// radius is measured in units of the canvas's shorter side.
    struct MeshBlob: Codable, Equatable, Hashable, Sendable {
        var x: Double
        var y: Double
        var radius: Double
        var color: BackgroundColor
        var opacity: Double

        var isValid: Bool {
            x.isFinite && y.isFinite && radius.isFinite && opacity.isFinite
                && (-0.5...1.5).contains(x)
                && (-0.5...1.5).contains(y)
                && (0.05...2.0).contains(radius)
                && (0...1).contains(opacity)
                && color.isValid
        }
    }

    /// Ordered gradient stops from the lit corner to the deep corner.
    var stops: [BackgroundColor]
    /// Gradient direction in radians, in top-left pixel space (0 = left → right, π/2 = top → bottom).
    var angle: Double
    /// Soft radial light glows layered over the gradient.
    var blobs: [MeshBlob]

    var isValid: Bool {
        stops.count >= 2 && stops.count <= 6
            && stops.allSatisfy(\.isValid)
            && angle.isFinite
            && blobs.count <= 8 && blobs.allSatisfy(\.isValid)
    }
}
