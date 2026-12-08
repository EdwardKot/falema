import SwiftUI

struct PageTemplateControls: View {
    let composition: Composition
    let editing: WorkspaceEditing
    let assets: [URL: PhotoAsset]
    let templates: PageTemplateLibrary?
    @Environment(\.undoManager) private var undo

    var body: some View {
        let page = editing.page
        let placedCount = page.slots.compactMap(\.assetID).count
        InspectorSection(title: "版式") {
            HStack(spacing: WorkspaceTokens.unit) {
                Button {
                    composition.addSlot(page: page.id, undo: undo)
                } label: {
                    Image(systemName: "plus")
                }
                .buttonStyle(.borderless)
                .help("添加照片位")
                .accessibilityLabel("添加照片位")
                .disabled(page.slots.count >= page.template.slotLimit)

                Button {
                    if let id = editing.selectedAddress?.slot { composition.removeSlot(id, page: page.id, undo: undo) }
                } label: {
                    Image(systemName: "minus")
                }
                .buttonStyle(.borderless)
                .help("删除所选照片位")
                .accessibilityLabel("删除所选照片位")
                .disabled(editing.selectedSlots.count != 1 || editing.selectedAddress == nil || page.slots.count <= page.template.initialCount)

                if let templates {
                    SavedPageTemplateControls(library: templates, composition: composition, editing: editing, assets: assets)
                        .controlSize(.small)
                }
            }
        } content: {
            HStack(spacing: WorkspaceTokens.unit + 1) {
                ForEach(PageTemplate.allCases, id: \.self) { template in
                    let isSelected = page.template == template
                    let isDisabled = placedCount > template.slotLimit
                    SelectableTile(selected: isSelected, disabled: isDisabled) {
                        composition.setTemplate(template, page: page.id, undo: undo)
                    } content: {
                        VStack(spacing: 3) {
                            Image(systemName: symbol(for: template))
                                .font(.callout)
                                .foregroundStyle(isSelected ? Color.accentColor : .primary)
                            Text(shortTitle(for: template))
                                .font(.caption2.weight(isSelected ? .medium : .regular))
                                .foregroundStyle(isSelected ? .primary : .secondary)
                                .lineLimit(1)
                        }
                        .padding(.vertical, 6)
                    }
                    .help(template.rawValue)
                    .accessibilityLabel(template.rawValue)
                    .accessibilityAddTraits(isSelected ? .isSelected : [])
                }
            }

            if page.template == .single, let asset = page.slots.first?.assetID.flatMap({ assets[$0] }) {
                Button {
                    composition.fitCanvas(to: asset.size, undo: undo)
                } label: {
                    Label("画布适应照片", systemImage: "arrow.up.left.and.arrow.down.right")
                        .frame(maxWidth: .infinity)
                }
                .controlSize(.small)
            }

            if page.template == .free {
                freeLayoutControls(page: page)
            }
        }
    }

    @ViewBuilder
    private func freeLayoutControls(page: CollagePage) -> some View {
        let singleSelected = editing.selectedSlots.count == 1 ? editing.selectedAddress?.slot : nil
        let hasPlaced = page.slots.contains { $0.assetID != nil }
        if let id = singleSelected {
            HStack(spacing: WorkspaceTokens.unit + 2) {
                Button {
                    resize(id, by: 1 / 1.12)
                } label: {
                    Image(systemName: "minus.magnifyingglass")
                        .frame(maxWidth: .infinity)
                }
                .help("缩小所选照片")
                .accessibilityLabel("缩小所选照片")

                Button {
                    resize(id, by: 1.12)
                } label: {
                    Image(systemName: "plus.magnifyingglass")
                        .frame(maxWidth: .infinity)
                }
                .help("放大所选照片")
                .accessibilityLabel("放大所选照片")

                Button {
                    composition.moveLayer(id, on: page, toFront: true, undo: undo)
                } label: {
                    Image(systemName: "square.3.layers.3d.top.filled")
                        .frame(maxWidth: .infinity)
                }
                .disabled(page.slots.last?.id == id)
                .help("置顶")
                .accessibilityLabel("置顶")

                Button {
                    composition.moveLayer(id, on: page, toFront: false, undo: undo)
                } label: {
                    Image(systemName: "square.3.layers.3d.bottom.filled")
                        .frame(maxWidth: .infinity)
                }
                .disabled(page.slots.first?.id == id)
                .help("置底")
                .accessibilityLabel("置底")
            }
            .controlSize(.small)
        }
        if hasPlaced {
            PhotoAlignmentControls(composition: composition, editing: editing, assets: assets)
        }
    }

    private func symbol(for template: PageTemplate) -> String {
        switch template {
        case .stacked: "rectangle.split.1x2"
        case .single: "rectangle"
        case .staggered: "rectangle.2.swap"
        case .grid: "square.grid.2x2"
        case .free: "rectangle.on.rectangle.angled"
        }
    }

    private func shortTitle(for template: PageTemplate) -> String {
        switch template {
        case .stacked: "上下"
        case .single: "单张"
        case .staggered: "错落"
        case .grid: "网格"
        case .free: "自由"
        }
    }

    private func resize(_ id: UUID, by factor: CGFloat) {
        let state = composition.snapshot
        let page = editing.page
        guard let placement = page.placements(in: state, assets: assets).first(where: { $0.id == id }) else { return }
        let base = placement.image ?? placement.slot
        let bounds = CGRect(x: 0, y: 0, width: state.canvas.width, height: state.canvas.height)
        let scaled = FreePhotoResize.scaleCentered(photo: base, by: factor, in: bounds)
        composition.position(FreePhotoFrame(rect: scaled, canvas: state.canvas), page: page, slot: id, undo: undo)
    }
}
