import SwiftUI

struct CanvasSlot: View {
    let asset: PhotoAsset?
    let hasReference: Bool
    let images: PreviewImages
    let rect: CGRect?
    let guide: CGRect
    let size: CGSize
    let title: String
    let selected: Bool
    var pinned: Bool = false
    var isLightCanvas: Bool = true
    var tightSelectionFrame: Bool = false
    let drag: PhotoDrag?
    let dragSession: PhotoDragSession
    let select: () -> Void
    let place: () -> Void
    let remove: () -> Void
    let clear: () -> Void
    let canClear: Bool
    let targeted: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Group {
            if let drag {
                button.photoDrag(drag, session: dragSession)
            } else {
                button
            }
        }
        .contextMenu {
            Button("放入选中素材", action: place)
            if hasReference { Button("移除照片", action: remove) }
            Button("清空画布", role: .destructive, action: clear).disabled(!canClear)
        }
    }

    private var button: some View {
        Button(action: select) {
            ZStack {
                Rectangle().fill(.clear)
                if let asset, let rect {
                    AssetImageView(
                        request: PreviewRequest(asset: asset, pixels: 1440),
                        images: images,
                        fallbackPixels: PreviewImages.thumbnailMaxPixels
                    )
                        .frame(width: rect.width, height: rect.height)
                        .overlay(alignment: .topTrailing) {
                            if pinned {
                                Image(systemName: "pin.fill")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(Color.accentColor)
                                    .padding(5)
                                    .background(.ultraThinMaterial, in: .circle)
                                    .overlay(Circle().strokeBorder(.primary.opacity(0.14), lineWidth: 0.5))
                                    .padding(6)
                                    .transition(.scale(scale: 0.8).combined(with: .opacity))
                                    .accessibilityLabel("已保留照片")
                            }
                        }
                        .overlay {
                            if selected || targeted {
                                photoSelectionBorder
                            }
                        }
                        .position(x: rect.midX, y: rect.midY)
                } else {
                    let shape = RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                    let fillColor: Color = if targeted {
                        Color.accentColor.opacity(0.12)
                    } else if isLightCanvas {
                        Color.black.opacity(0.035)
                    } else {
                        Color.white.opacity(0.075)
                    }
                    let strokeColor = isLightCanvas ? Color.black.opacity(0.22) : Color.white.opacity(0.28)
                    let labelColor = isLightCanvas ? Color.black.opacity(0.52) : Color.white.opacity(0.72)
                    ZStack {
                        shape.fill(fillColor)
                        if targeted || selected {
                            shape.strokeBorder(Color.accentColor, lineWidth: targeted ? 2.25 : 1.5)
                        } else {
                            shape.strokeBorder(strokeColor, style: StrokeStyle(lineWidth: 1, dash: [5, 4]))
                        }
                        if guide.width >= 56, guide.height >= 28 {
                            Label(hasReference ? "照片缺失" : title, systemImage: hasReference ? "photo.badge.exclamationmark" : "photo")
                                .foregroundStyle(targeted ? Color.accentColor : labelColor)
                                .font(.callout)
                                .lineLimit(1)
                        }
                    }
                    .frame(width: guide.width, height: guide.height)
                    .position(x: guide.midX, y: guide.midY)
                }
            }
            .frame(width: size.width, height: size.height)
            .contentShape(Rectangle())
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: targeted)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: pinned)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityValue(asset?.name ?? (hasReference ? "照片缺失" : "空槽位"))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private var photoSelectionBorder: some View {
        Rectangle()
            .strokeBorder(Color.accentColor, lineWidth: targeted ? 2.5 : 1.5)
            .background(targeted ? Color.accentColor.opacity(0.12) : Color.clear)
            .allowsHitTesting(false)
    }
}
