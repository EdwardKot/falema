import SwiftUI

struct PhotoAlignmentControls: View {
    let composition: Composition
    let editing: WorkspaceEditing
    let assets: [URL: PhotoAsset]
    @Environment(\.undoManager) private var undo

    var body: some View {
        let page = editing.page
        let state = composition.snapshot
        let selected = page.placements(in: state, assets: assets).filter {
            editing.selectedSlots.contains($0.id) && $0.image != nil
        }
        HStack(spacing: WorkspaceTokens.gap) {
            Button {
                if editing.selectedSlots.count == page.slots.filter({ $0.assetID != nil }).count {
                    editing.slotID = nil
                } else {
                    editing.selectAllPlacedPhotos()
                }
            } label: {
                Text(editing.selectedSlots.count >= 2 ? "取消多选" : "全选照片")
                    .frame(maxWidth: .infinity)
            }
            .disabled(!page.slots.contains { $0.assetID != nil })

            Menu {
                ForEach(PhotoAlignment.allCases.filter { !$0.distributes }, id: \.self) { action in
                    command(action, selected: selected, canvas: state.canvas, page: page)
                }
                Divider()
                ForEach(PhotoAlignment.allCases.filter(\.distributes), id: \.self) { action in
                    command(action, selected: selected, canvas: state.canvas, page: page)
                }
            } label: {
                Label("对齐与分布", systemImage: "align.horizontal.left")
                    .frame(maxWidth: .infinity)
            }
            .disabled(selected.count < 2)
        }
        .controlSize(.small)
    }

    private func command(
        _ action: PhotoAlignment, selected: [PageLayout.Placement], canvas: PixelSize, page: CollagePage
    ) -> some View {
        let frames = action.frames(for: selected, canvas: canvas)
        return Button(action.title) {
            if let frames {
                composition.applyFrames(frames, page: page, action: action.title, undo: undo)
            }
        }
        .disabled(frames == nil)
    }
}
