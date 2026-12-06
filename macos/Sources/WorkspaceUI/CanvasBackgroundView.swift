import SwiftUI

struct CanvasBackgroundView: View {
    let color: BackgroundColor
    let material: CanvasMaterial
    let strength: Double
    /// Display-point scale relative to output canvas pixels so tiled paper grain
    /// renders at the same physical density in preview as in the exported JPEG.
    var canvasScale: CGFloat = 1

    var body: some View {
        color.swiftUIColor.overlay {
            if strength > 0, let grain = CanvasPaper.texture(for: material) {
                let imageScale = 1.0 / max(0.15, min(2.0, canvasScale))
                Image(decorative: grain, scale: imageScale)
                    .resizable(resizingMode: .tile)
                    .opacity(strength)
            }
        }
        .accessibilityHidden(true)
    }
}
