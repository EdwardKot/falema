import SwiftUI

struct AssetImageView: View {
    let request: PreviewRequest
    let images: PreviewImages

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var displayed: PreviewRequest?
    @State private var image: CGImage?
    @State private var failed = false

    var body: some View {
        ZStack {
            if displayed == request, let image {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .interpolation(.high)
                    .transition(.opacity)
            } else if displayed == request, failed {
                Color.clear.overlay {
                    Image(systemName: "photo.badge.exclamationmark")
                        .foregroundStyle(.secondary)
                }
                .accessibilityLabel("照片无法载入")
            } else {
                Color.secondary.opacity(0.08)
            }
        }
        .animation(WorkspaceMotion.gentle(reduceMotion: reduceMotion), value: displayed)
        .task(id: request) {
            let result = await images.image(for: request)
            guard !Task.isCancelled else { return }
            image = result
            failed = result == nil
            displayed = request
        }
    }
}
