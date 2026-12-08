import SwiftUI

struct PageThumbnail: View {
    let page: CollagePage
    let batch: RenderBatch
    let placements: [PageLayout.Placement]
    let images: PreviewImages
    let scale: CGFloat
    let imagePixels: Int

    var body: some View {
        let state = batch.snapshot
        ZStack(alignment: .topLeading) {
            CanvasBackgroundView(
                color: state.background(for: page),
                backdrop: state.backdrop(for: page),
                canvasSize: state.canvas,
                lightFrames: state.backdrop(for: page)?.lightFrames(page: page, placements: placements) ?? [],
                material: state.material,
                strength: state.textureStrength,
                canvasScale: scale
            )
            ForEach(Array(placements.enumerated()), id: \.element.id) { index, placement in
                let reference = page.slots[index].assetID
                let rect = placement.image ?? placement.guide
                Group {
                    if let asset = reference.flatMap({ batch.assets[$0] }), placement.image != nil {
                        AssetImageView(request: PreviewRequest(asset: asset, pixels: imagePixels), images: images)
                    } else {
                        Rectangle().fill(.primary.opacity(0.06))
                            .overlay { Rectangle().strokeBorder(.primary.opacity(0.2), style: StrokeStyle(dash: [3, 3])) }
                    }
                }
                .frame(width: rect.width * scale, height: rect.height * scale)
                .offset(x: rect.minX * scale, y: rect.minY * scale)
            }
        }
        .frame(width: CGFloat(state.canvas.width) * scale, height: CGFloat(state.canvas.height) * scale)
        .clipShape(RoundedRectangle(cornerRadius: WorkspaceTokens.microRadius, style: .continuous))
        .accessibilityHidden(true)
    }
}
