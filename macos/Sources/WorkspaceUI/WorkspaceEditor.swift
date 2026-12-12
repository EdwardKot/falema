import SwiftUI

struct WorkspaceEditor: View {
    let composition: Composition
    let library: AssetLibrary
    let images: PreviewImages
    let editing: WorkspaceEditing
    let colors: ColorAssist
    let pairing: PhotoPairing?
    @State private var sampling: Task<Void, Never>?
    @Environment(\.undoManager) private var undo
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let page = editing.page
        VStack(spacing: 0) {
            CanvasPane(
                page: page, snapshot: composition.snapshot, assets: library.assets,
                images: images, dragSession: editing.dragSession,
                selectedSlots: editing.selectedSlots, keptSlot: editing.keptSlot,
                select: {
                    editing.selectSlot($0, extending: !NSEvent.modifierFlags.intersection([.shift, .command]).isEmpty)
                },
                place: { slot in
                    if let id = editing.assetID { editing.placeAsset(id, slot: slot, undo: undo) }
                },
                drop: { editing.receive($0, page: page, slot: $1, undo: undo) },
                remove: { composition.place(nil, page: page.id, slot: $0, undo: undo) },
                removeSelected: { editing.removeSelectedPhotos(undo: undo) },
                nudgeSelected: { editing.nudgeSelectedPhotos(dx: $0, dy: $1, undo: undo) },
                clear: { editing.clearCanvas(undo: undo) },
                move: { slot, frame in
                    composition.position(frame, page: page, slot: slot, undo: undo)
                    if !editing.selectedSlots.contains(slot) { editing.slotID = slot }
                },
                freeDrop: { photo, point in
                    guard let asset = library.visibleAssets.first(where: { $0.id == photo.asset }) else { return }
                    composition.placeInFreeSpace(asset, at: point, page: page, undo: undo)
                },
                pickingColor: editing.pickingColor, sample: sample
            )
            .overlay(alignment: .bottom) {
                floatingStatusCapsule
            }
            Rectangle()
                .fill(Color(nsColor: .separatorColor))
                .frame(height: 0.5)
            footer
        }
        .background(WorkspaceTokens.panel)
        .onDisappear { sampling?.cancel() }
    }

    @ViewBuilder
    private var floatingStatusCapsule: some View {
        let text: String? = if editing.pickingColor {
            "点击照片取色 · Esc 退出"
        } else {
            editing.notice ?? editing.pairReason
        }
        Group {
            if let text {
                HStack(spacing: WorkspaceTokens.unit + 2) {
                    Image(systemName: editing.pickingColor ? "eyedropper" : editing.notice != nil ? "info.circle" : "sparkles")
                        .font(.caption)
                        .foregroundStyle(Color.accentColor)
                    Text(text)
                        .font(.caption)
                        .foregroundStyle(.primary)
                        .lineLimit(2)
                }
                .padding(.horizontal, WorkspaceTokens.sectionGap)
                .padding(.vertical, WorkspaceTokens.unit + 2)
                .glassEffect(.regular, in: .capsule)
                .padding(.horizontal, WorkspaceTokens.inset)
                .padding(.bottom, 10)
                .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(WorkspaceMotion.interactive(reduceMotion: reduceMotion), value: text)
        .allowsHitTesting(false)
    }

    private func sample(_ photo: PhotoAsset, point: CGPoint) {
        sampling?.cancel()
        let source = editing.page
        editing.pickingColor = false
        sampling = Task {
            guard let color = await colors.sample(photo, at: point), !Task.isCancelled else { return }
            editing.applyPhotoBackground(PhotoBackground(color: color), from: source, undo: undo)
        }
    }

    private var footer: some View {
        HStack(spacing: WorkspaceTokens.gap) {
            pageLabel
                .lineLimit(1)
            Spacer(minLength: WorkspaceTokens.gap)
            Button("随机配图", systemImage: "shuffle") {
                editing.randomize(undo: undo)
            }
            .disabled(!editing.canRandomize)
            .accessibilityIdentifier("randomPair")
            if let pairing {
                PairSuggestionControl(pairing: pairing, library: library, composition: composition, editing: editing)
            }
            let pinned = editing.keptSlot != nil
            let lockLabel = pinned ? "取消保留照片" : "保留所选照片"
            Button {
                editing.toggleKeep()
            } label: {
                Image(systemName: pinned ? "pin.fill" : "pin")
                    .foregroundStyle(pinned ? Color.accentColor : .primary)
            }
            .help(lockLabel)
            .accessibilityLabel(lockLabel)
            .disabled(!editing.canRetain || editing.page.slots.count < 2)
            stageControl
        }
        .padding(.horizontal, WorkspaceTokens.inset)
        .frame(height: WorkspaceTokens.bottomBarHeight)
        .background(.bar)
    }

    private var pageLabel: some View {
        let stagedIndex = composition.snapshot.stagedPages.firstIndex(where: { $0.id == editing.page.id })
        return HStack(spacing: WorkspaceTokens.unit + 2) {
            Circle()
                .fill(stagedIndex == nil ? Color.secondary.opacity(0.45) : Color.accentColor)
                .frame(width: 7, height: 7)
            Group {
                if let number = stagedIndex {
                    Text("待渲染 · 第 \(number + 1) 张")
                        .monospacedDigit()
                } else {
                    Text("新拼图")
                }
            }
            .font(.callout.weight(.medium))
            .foregroundStyle(stagedIndex == nil ? .secondary : .primary)
            .accessibilityIdentifier("editingPage")
        }
    }

    @ViewBuilder private var stageControl: some View {
        if editing.isDraft {
            Button(editing.stageAfterFill ? "填充后加入" : "加入待渲染", systemImage: editing.stageAfterFill ? "hourglass" : "plus") { editing.stage(undo: undo) }
                .buttonStyle(.borderedProminent)
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(!editing.canStage || editing.stageAfterFill)
                .accessibilityIdentifier("stageDraft")
        } else {
            Button("新拼图", systemImage: "plus") { editing.choosePage(nil) }
                .accessibilityIdentifier("newDraft")
        }
    }
}
