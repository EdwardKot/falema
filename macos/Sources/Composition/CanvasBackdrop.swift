import CoreGraphics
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

    /// 智能填充's position-aware light (Ambilight-like): each photo's edge colours spill into the
    /// margin around it. Only colours are stored; the photo frames are resolved at render time from
    /// the page's current layout, so margins and gaps can change without sampling again.
    struct SmartLight: Codable, Equatable, Hashable, Sendable {
        /// One photo's edge "LED strip": segment colours along each side, top-left to bottom-right.
        struct Source: Codable, Equatable, Hashable, Sendable {
            /// Identity of the photo the strip was sampled from (its asset URL string). A source whose
            /// photo is no longer on the page is skipped rather than lighting the wrong frame.
            var photo: String
            var top: [BackgroundColor]
            var bottom: [BackgroundColor]
            var left: [BackgroundColor]
            var right: [BackgroundColor]

            var isValid: Bool {
                [top, bottom, left, right].allSatisfy { (2...32).contains($0.count) && $0.allSatisfy(\.isValid) }
            }
        }

        /// Light added to a dark wall, or colour reflected onto light paper.
        var dark: Bool
        /// Light falloff sigma in units of the canvas's shorter side.
        var reach: Double
        var strength: Double
        /// How far light hues lean toward `keyHue` when the photos agree (scaled by `1 - conflict`).
        var harmony: Double
        /// How strongly clashing lights recede where they meet, letting the mat show through.
        var seam: Double
        /// 0...1 colour clash between neighbouring photos' edges, measured when generated.
        var conflict: Double
        /// The set's grade hue in OKLab degrees; nil for neutral sets.
        var keyHue: Double?
        var sources: [Source]

        var isValid: Bool {
            [reach, strength, harmony, seam, conflict].allSatisfy(\.isFinite)
                && (0.02...0.5).contains(reach) && (0...1).contains(strength)
                && (0...1).contains(harmony) && (0...1).contains(seam) && (0...1).contains(conflict)
                && (keyHue?.isFinite ?? true)
                && sources.count <= 16 && sources.allSatisfy(\.isValid)
        }
    }

    /// Ordered gradient stops from the lit corner to the deep corner.
    var stops: [BackgroundColor]
    /// Gradient direction in radians, in top-left pixel space (0 = left → right, π/2 = top → bottom).
    var angle: Double
    /// Soft radial light glows layered over the gradient.
    var blobs: [MeshBlob]
    /// Edge light over the gradient (智能填充); nil for a plain gallery mat and for older projects.
    var light: SmartLight? = nil

    var isValid: Bool {
        stops.count >= 2 && stops.count <= 6
            && stops.allSatisfy(\.isValid)
            && angle.isFinite
            && blobs.count <= 8 && blobs.allSatisfy(\.isValid)
            && light?.isValid != false
    }

    /// Each light source's photo frame on `page` (canvas pixels, top-left origin), matched by photo
    /// identity; nil where that photo is no longer placed.
    func lightFrames(page: CollagePage, placements: [PageLayout.Placement]) -> [CGRect?] {
        guard let light else { return [] }
        var frames: [String: CGRect] = [:]
        for (slot, placement) in zip(page.slots, placements) {
            guard let id = slot.assetID, let image = placement.image else { continue }
            frames[id.absoluteString] = image
        }
        return light.sources.map { frames[$0.photo] }
    }
}
