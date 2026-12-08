import SwiftUI

struct PhotoDragPreview: View {
    let session: PhotoDragSession
    let library: AssetLibrary
    let images: PreviewImages

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var lifted = false

    var body: some View {
        if session.activePhoto != nil {
            GeometryReader { proxy in
                if let sample = session.active, sample.photo.showsFloatingPreview, let asset = library.assets[sample.photo.asset] {
                    let frame = proxy.frame(in: .global)
                    let ratio = CGFloat(asset.size.width) / CGFloat(asset.size.height)
                    let width = min(116, 84 * ratio)
                    let height = width / ratio
                    AssetImageView(request: PreviewRequest(asset: asset, pixels: 360), images: images)
                        .frame(width: width, height: height)
                        .dragLiftElevation(cornerRadius: WorkspaceTokens.thumbRadius)
                        .scaleEffect(lifted ? 1.02 : 0.94)
                        .opacity(0.95)
                        .position(
                            x: sample.point.x - frame.minX + width / 2 + WorkspaceTokens.gap,
                            y: sample.point.y - frame.minY + height / 2 + WorkspaceTokens.gap
                        )
                        .onAppear {
                            withAnimation(WorkspaceMotion.snappy(reduceMotion: reduceMotion)) {
                                lifted = true
                            }
                        }
                        .onDisappear { lifted = false }
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}
