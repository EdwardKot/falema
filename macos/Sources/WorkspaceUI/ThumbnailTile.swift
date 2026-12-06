import SwiftUI

struct ThumbnailTile: View {
    let asset: PhotoAsset
    let images: PreviewImages
    let count: Int
    let locations: [StagedPhotoUsage.Location]
    let selected: Bool
    var isDragging: Bool = false
    let select: () -> Void
    let place: () -> Void
    let showPage: (UUID) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hovering = false

    var body: some View {
        Button(action: select) {
            GeometryReader { proxy in
                thumbnail(in: proxy.size)
            }
            .aspectRatio(4 / 3, contentMode: .fit)
        }
        .buttonStyle(.plain)
        .onHover { hovering = $0 }
        .simultaneousGesture(TapGesture(count: 2).onEnded { place() })
        .contextMenu {
            Button("放入当前拼图", action: place)
            if !locations.isEmpty {
                Divider()
                ForEach(locations) { location in
                    Button(pageTitle(location)) { showPage(location.id) }
                }
            }
        }
        .help(tooltip)
        .accessibilityLabel(asset.name)
        .accessibilityValue(count == 0 ? "未使用" : "已使用 \(count) 次")
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func thumbnail(in size: CGSize) -> some View {
        let ratio = CGFloat(asset.size.width) / CGFloat(asset.size.height)
        let width = min(size.width, size.height * ratio)
        return AssetImageView(request: PreviewRequest(asset: asset, pixels: 360), images: images)
            .frame(width: width, height: width / ratio)
            .clipShape(RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous))
            .thumbnailHairlineBorder(cornerRadius: WorkspaceTokens.thumbRadius, highlighted: hovering && !selected)
            .overlay {
                if selected {
                    RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius + 2, style: .continuous)
                        .strokeBorder(Color.accentColor, lineWidth: 2)
                        .padding(-3)
                }
            }
            .overlay(alignment: .topTrailing) {
                if count > 0 { UsageBadge(count: count).offset(x: 4, y: -4) }
            }
            .opacity(isDragging ? 0.45 : 1.0)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: isDragging)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: hovering)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
    }

    private var tooltip: String {
        guard !locations.isEmpty else { return asset.name }
        let pages = locations.map { String($0.number) }.joined(separator: "、")
        return "\(asset.name)\n待渲染第 \(pages) 张"
    }

    private func pageTitle(_ location: StagedPhotoUsage.Location) -> String {
        let label = "打开待渲染第 \(location.number) 张"
        return location.count == 1 ? label : "\(label)（使用 \(location.count) 次）"
    }
}
