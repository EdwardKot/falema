import SwiftUI

struct AssetImageView: View {
    let request: PreviewRequest
    let images: PreviewImages
    var fallbackPixels: Int? = nil

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var loadedRequest: PreviewRequest?
    @State private var loadedImage: CGImage?
    @State private var failed = false

    var body: some View {
        let syncHit = images.cachedImage(for: request)
        let resolvedImage = syncHit ?? (loadedRequest == request ? loadedImage : nil)
        let fallbackImage = resolvedImage == nil
            ? fallbackPixels.flatMap { images.cachedImage(for: PreviewRequest(asset: request.asset, pixels: $0)) }
            : nil

        ZStack {
            if let image = resolvedImage ?? fallbackImage {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .interpolation(.high)
            } else if loadedRequest == request, failed {
                Color.clear.overlay {
                    Image(systemName: "photo.badge.exclamationmark")
                        .foregroundStyle(.secondary)
                }
                .accessibilityLabel("照片无法载入")
            } else {
                Color.secondary.opacity(0.08)
            }
        }
        .animation(syncHit == nil && fallbackImage == nil ? WorkspaceMotion.gentle(reduceMotion: reduceMotion) : nil, value: loadedRequest)
        .task(id: request) {
            if let cached = images.cachedImage(for: request) {
                loadedImage = cached
                failed = false
                loadedRequest = request
                return
            }
            let result = await images.image(for: request)
            guard !Task.isCancelled else { return }
            loadedImage = result
            failed = result == nil
            loadedRequest = request
        }
    }
}
