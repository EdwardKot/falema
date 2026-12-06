import SwiftUI

struct LibraryGrid: View {
    let assets: [PhotoAsset]
    let images: PreviewImages
    let usage: StagedPhotoUsage
    let dragSession: PhotoDragSession
    let place: (URL) -> Void
    let showPage: (UUID) -> Void
    @Binding var selection: URL?
    @FocusState private var focused: Bool

    var body: some View {
        GeometryReader { proxy in
            let contentWidth = max(0, proxy.size.width - WorkspaceTokens.sectionGap * 2)
            let columns = max(1, Int((contentWidth + WorkspaceTokens.gap) / (84 + WorkspaceTokens.gap)))
            let activeDrag = dragSession.active?.photo
            ScrollViewReader { reader in
                ScrollView {
                    LazyVGrid(
                        columns: Array(repeating: GridItem(.flexible(), spacing: WorkspaceTokens.gap), count: columns),
                        spacing: WorkspaceTokens.sectionGap
                    ) {
                        ForEach(assets) { asset in
                            let drag = PhotoDrag(asset: asset.id, origin: .library)
                            ThumbnailTile(
                                asset: asset, images: images, count: usage.counts[asset.id, default: 0],
                                locations: usage.locations[asset.id, default: []],
                                selected: selection == asset.id,
                                isDragging: activeDrag == drag,
                                select: {
                                    selection = asset.id
                                    focused = true
                                },
                                place: { place(asset.id) }, showPage: showPage
                            )
                            .photoDrag(drag, session: dragSession)
                        }
                    }
                    .padding(.horizontal, WorkspaceTokens.sectionGap)
                    .padding(.vertical, WorkspaceTokens.unit + 2)
                }
                .scrollEdgeEffectStyle(.soft, for: .vertical)
                .focusable()
                .focusEffectDisabled()
                .focused($focused)
                .accessibilityLabel("素材缩略图，方向键浏览，回车放入")
                .onMoveCommand { direction in
                    guard let next = nextAsset(direction, columns: columns) else { return }
                    selection = next
                    reader.scrollTo(next)
                }
                .onKeyPress(.return) {
                    guard let selection, assets.contains(where: { $0.id == selection }) else { return .ignored }
                    place(selection)
                    return .handled
                }
            }
        }
    }

    private func nextAsset(_ direction: MoveCommandDirection, columns: Int) -> URL? {
        guard !assets.isEmpty else { return nil }
        guard let index = assets.firstIndex(where: { $0.id == selection }) else { return assets.first?.id }
        let offset: Int
        switch direction {
        case .left: offset = -1
        case .right: offset = 1
        case .up: offset = -columns
        case .down: offset = columns
        @unknown default: return nil
        }
        let next = min(assets.count - 1, max(0, index + offset))
        return assets[next].id
    }
}
