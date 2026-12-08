import SwiftUI

struct CanvasBackgroundView: View {
    let color: BackgroundColor
    var backdrop: CanvasBackdrop? = nil
    var canvasSize: PixelSize = PixelSize(width: 1440, height: 1920)
    /// Frames of the backdrop's light sources (see `CanvasBackdrop.lightFrames`).
    var lightFrames: [CGRect?] = []
    let material: CanvasMaterial
    let strength: Double
    /// Display-point scale relative to output canvas pixels so tiled paper grain
    /// renders at the same physical density in preview as in the exported JPEG.
    var canvasScale: CGFloat = 1

    var body: some View {
        Group {
            if let backdrop,
               let image = BackdropRenderer.image(
                for: backdrop,
                canvasSize: canvasSize,
                maxPixels: BackdropRenderer.previewMaxPixels,
                lightFrames: lightFrames
               ) {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .interpolation(.high)
            } else {
                color.swiftUIColor
            }
        }
        .overlay {
            if strength > 0, let grain = CanvasPaper.texture(for: material) {
                let imageScale = 1.0 / max(0.05, min(2.0, canvasScale))
                Image(decorative: grain, scale: imageScale)
                    .resizable(resizingMode: .tile)
                    .opacity(strength)
            }
        }
        .accessibilityHidden(true)
    }
}
