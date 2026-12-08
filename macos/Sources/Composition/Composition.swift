import Foundation
import Observation

@MainActor @Observable
final class Composition {
    private(set) var snapshot = CompositionSnapshot()
    private(set) var stagedUsage = StagedPhotoUsage()
    var usage: [URL: Int] { stagedUsage.counts }

    enum Adjustment: Equatable {
        case spacing, paper
        var title: String { self == .spacing ? "调整间距" : "调整纸纹强度" }
    }

    @ObservationIgnored private var adjustment: (kind: Adjustment, start: CompositionSnapshot)?

    func setPreset(_ preset: PublicationPreset, undo: UndoManager?) {
        guard preset != snapshot.preset else { return }
        edit("换预设", undo: undo) {
            $0.preset = preset
            guard preset != .custom else { return }
            $0.canvas = preset.canvas
            $0.arrangement = preset.arrangement
        }
    }

    func setCanvasWidth(_ width: Int, undo: UndoManager?) {
        edit("调整输出尺寸", undo: undo) {
            $0.canvas = $0.preset == .custom
                ? PixelSize(width: width, height: $0.canvas.height).clamped : $0.preset.canvas(width: width)
        }
    }

    func setCanvasHeight(_ height: Int, undo: UndoManager?) {
        guard snapshot.preset == .custom else { return }
        edit("调整输出尺寸", undo: undo) {
            $0.canvas = PixelSize(width: $0.canvas.width, height: height).clamped
        }
    }

    func applyPreset(_ preset: CustomPreset, undo: UndoManager?) {
        edit("应用自定义预设", undo: undo) {
            $0.preset = .custom
            $0.canvas = preset.canvas.clamped
            $0.arrangement = preset.arrangement
            $0.background = preset.background
            $0.material = preset.material ?? .plain
            $0.paperStrength = preset.paperStrength
        }
    }

    func clearPage(_ id: UUID, undo: UndoManager?) {
        edit("清空画布", undo: undo) {
            $0.updatePage(id) { page in
                for index in page.slots.indices { page.slots[index].assetID = nil }
            }
        }
    }

    func clearStaging(undo: UndoManager?) {
        edit("清空待渲染", undo: undo) { $0.stagedPages.removeAll() }
    }

    func setPreservesHDR(_ value: Bool, undo: UndoManager?) {
        edit("设置 HDR 输出", undo: undo) { $0.preservesHDR = value }
    }

    func setMaterial(_ material: CanvasMaterial, undo: UndoManager?) {
        edit("画布材质", undo: undo) { $0.material = material }
    }

    func setTextureStrength(_ value: Double, undo: UndoManager?) {
        guard value.isFinite else { return }
        var next = snapshot
        let strength = min(1, max(0, value))
        next.paperStrength = strength == 1 ? nil : strength
        restore(next, name: Adjustment.paper.title, undo: adjustment == nil ? undo : nil)
    }

    /// Sets the base background and drops `page`'s photo-derived one, so the choice shows at once.
    func setBackground(_ color: BackgroundColor, page: UUID, undo: UndoManager?) {
        guard color.isValid else { return }
        edit("背景色", undo: undo) {
            $0.background = color
            $0.updatePage(page) { $0.photoBackground = nil }
        }
    }

    /// Gives one page a background derived from its own photos (eyedropper or 智能填充).
    func setPhotoBackground(_ background: PhotoBackground, page: UUID, undo: UndoManager?) {
        guard background.isValid, snapshot.page(page)?.hasPhotos == true else { return }
        edit(background.backdrop == nil ? "取色背景" : "智能填充", undo: undo) {
            $0.updatePage(page) { $0.photoBackground = background }
        }
    }

    func setSpacing(_ key: WritableKeyPath<Arrangement, Double>, pixels: Double, undo: UndoManager?) {
        let length = min(PageLayout.maxSpacing, max(0, pixels / Double(snapshot.canvas.height)))
        var next = snapshot
        next.arrangement[keyPath: key] = length
        restore(next, name: Adjustment.spacing.title, undo: adjustment == nil ? undo : nil)
    }

    func spacingGesture(_ editing: Bool, undo: UndoManager?) {
        adjust(.spacing, editing: editing, undo: undo)
    }

    func adjust(_ kind: Adjustment, editing: Bool, undo: UndoManager?) {
        if editing, adjustment?.kind != kind {
            finishAdjustment(undo: undo)
            adjustment = (kind, snapshot)
        } else if !editing, adjustment?.kind == kind {
            finishAdjustment(undo: undo)
        }
    }

    private func finishAdjustment(undo: UndoManager?) {
        guard let previous = adjustment else { return }
        adjustment = nil
        if previous.start != snapshot {
            register(previous.start, name: previous.kind.title, undo: undo)
        }
    }

    func installProject(_ project: CompositionSnapshot, undo: UndoManager?) {
        adjustment = nil
        undo?.removeAllActions(withTarget: self)
        restore(project, name: "打开工程", undo: nil)
    }

    func relink(_ missing: URL, to replacement: URL, undo: UndoManager?) {
        relink([missing: replacement], undo: undo)
    }

    func relink(_ replacements: [URL: URL], undo: UndoManager?) {
        edit("重新定位照片", undo: undo) { $0.replaceAssetReferences(replacements) }
    }

    func stageDraft(undo: UndoManager?) {
        guard snapshot.draft.isComplete else { return }
        edit("加入待渲染", undo: undo) {
            $0.stagedPages.append($0.draft)
            $0.draft = CollagePage(slots: $0.draft.slots.map { PhotoSlot(freeFrame: $0.freeFrame) },
                                   template: $0.draft.template)
        }
    }

    func deletePage(_ id: UUID, undo: UndoManager?) {
        edit("删除拼图", undo: undo) { $0.stagedPages.removeAll { $0.id == id } }
    }

    func movePage(_ id: UUID, offset: Int, undo: UndoManager?) {
        guard let index = snapshot.stagedPages.firstIndex(where: { $0.id == id }),
              snapshot.stagedPages.indices.contains(index + offset) else { return }
        edit("调整渲染顺序", undo: undo) { state in
            let page = state.stagedPages.remove(at: index)
            state.stagedPages.insert(page, at: index + offset)
        }
    }

    func place(_ assetID: URL?, page: UUID, slot: UUID, undo: UndoManager?) {
        edit(assetID == nil ? "移除照片" : "放置照片", undo: undo) {
            $0.setAsset(assetID, at: SlotAddress(page: page, slot: slot))
        }
    }

    func removePhotos(in slots: Set<UUID>, page: UUID, undo: UndoManager?) {
        guard !slots.isEmpty else { return }
        edit("移除照片", undo: undo) { state in
            state.updatePage(page) { target in
                for index in target.slots.indices where slots.contains(target.slots[index].id) {
                    target.slots[index].assetID = nil
                }
            }
        }
    }

    func swap(_ source: SlotAddress, _ destination: SlotAddress, photo: URL, undo: UndoManager?) {
        guard source != destination, snapshot.asset(at: source) == photo,
              snapshot.page(destination.page)?.slots.contains(where: { $0.id == destination.slot }) == true
        else { return }
        let other = snapshot.asset(at: destination)
        edit("交换照片", undo: undo) {
            $0.setAsset(other, at: source)
            $0.setAsset(photo, at: destination)
        }
    }

    /// A new set of photos starts on the base background, never on the previous set's colours.
    func applyPair(_ photos: [UUID: URL], to page: UUID, action: String, undo: UndoManager?) {
        edit(action, undo: undo) {
            $0.updatePage(page) { target in
                target.photoBackground = nil
                for index in target.slots.indices {
                    if let asset = photos[target.slots[index].id] { target.slots[index].assetID = asset }
                }
            }
        }
    }

    func edit(_ name: String, undo: UndoManager?, change: (inout CompositionSnapshot) -> Void) {
        finishAdjustment(undo: undo)
        var next = snapshot
        change(&next)
        restore(next, name: name, undo: undo)
    }

    private func restore(_ next: CompositionSnapshot, name: String, undo: UndoManager?) {
        guard next != snapshot else { return }
        register(snapshot, name: name, undo: undo)
        if next.stagedPages != snapshot.stagedPages {
            stagedUsage = StagedPhotoUsage(pages: next.stagedPages)
        }
        snapshot = next
    }

    private func register(_ previous: CompositionSnapshot, name: String, undo: UndoManager?) {
        undo?.registerUndo(withTarget: self) { [weak undo] owner in
            MainActor.assumeIsolated { owner.restore(previous, name: name, undo: undo) }
        }
        undo?.setActionName(name)
    }
}
