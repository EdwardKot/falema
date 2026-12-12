import Foundation
import Observation

@MainActor @Observable
final class WorkspaceEditing {
    private let composition: Composition
    private let library: AssetLibrary
    let dragSession = PhotoDragSession()
    private var pageID: UUID?
    private var slotSelection: [UUID] = []

    var slotID: UUID? {
        get { slotSelection.last }
        set { slotSelection = newValue.map { [$0] } ?? [] }
    }

    var selectedSlots: Set<UUID> {
        Set(slotSelection).intersection(page.slots.map(\.id))
    }

    func selectSlot(_ id: UUID, extending: Bool) {
        guard extending, page.template == .free else {
            slotID = id
            return
        }
        if slotSelection.contains(id) {
            slotSelection.removeAll { $0 == id }
        } else {
            slotSelection.append(id)
        }
    }

    func selectAllPlacedPhotos() {
        slotSelection = page.slots.filter { $0.assetID != nil }.map(\.id)
    }
    var assetID: URL?
    var pickingColor = false
    /// Short confirmation shown in the canvas status capsule, cleared after a moment.
    private(set) var notice: String?
    @ObservationIgnored private var noticeTask: Task<Void, Never>?

    func flash(_ text: String) {
        noticeTask?.cancel()
        notice = text
        noticeTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2.5))
            guard !Task.isCancelled else { return }
            self?.notice = nil
        }
    }
    private var pairingExplanation: (page: CollagePage, text: String)?
    private var retainedPhoto: (address: SlotAddress, photo: URL)?
    private(set) var randomRequestID = UUID()

    var pairReason: String? {
        guard let explanation = pairingExplanation, explanation.page == page else { return nil }
        return explanation.text
    }

    var keptSlot: UUID? {
        guard let retainedPhoto, retainedPhoto.address.page == page.id,
              composition.snapshot.asset(at: retainedPhoto.address) == retainedPhoto.photo else { return nil }
        return retainedPhoto.address.slot
    }

    var canRetain: Bool {
        keptSlot != nil || selectedAddress.flatMap { composition.snapshot.asset(at: $0) } != nil
    }

    var canRandomize: Bool {
        let locked = page.slots.first { $0.id == keptSlot }?.assetID
        let available = library.visibleAssets.filter { $0.id != locked }.count
        let needed = page.slots.count - (locked == nil ? 0 : 1)
        return needed > 0 && available >= needed
    }

    init(composition: Composition, library: AssetLibrary) {
        self.composition = composition
        self.library = library
    }

    var page: CollagePage {
        pageID.flatMap { composition.snapshot.page($0) } ?? composition.snapshot.draft
    }

    var isDraft: Bool { page.id == composition.snapshot.draft.id }

    var selectedAddress: SlotAddress? {
        guard let slotID, page.slots.contains(where: { $0.id == slotID }) else { return nil }
        return SlotAddress(page: page.id, slot: slotID)
    }

    var canStage: Bool {
        isDraft && page.isComplete
            && page.slots.compactMap(\.assetID).allSatisfy { library.assets[$0] != nil }
    }

    func choosePage(_ id: UUID?) {
        if id != pageID { cancelFill() }
        pageID = id
        pickingColor = false
        slotID = nil
        resetPairing()
        dragSession.clear()
    }

    func stage(undo: UndoManager?) {
        guard canStage else { return }
        if isFilling {
            stageAfterFill = true
            return
        }
        composition.stageDraft(undo: undo)
        choosePage(nil)
    }

    // Window-owned so collapsing the inspector cannot discard an accepted stage action.
    private(set) var fillTask: Task<Void, Never>?
    private(set) var stageAfterFill = false
    var isFilling: Bool { fillTask != nil }

    func cancelFill() {
        fillTask?.cancel()
        fillTask = nil
        stageAfterFill = false
    }

    func startFill(from source: CollagePage, undo: UndoManager?,
                   generate: @escaping @MainActor () async -> ColorAssist.BackdropResult?) {
        guard page == source, !isFilling else { return }
        let snapshot = composition.snapshot
        fillTask = Task { [weak self, weak undo] in
            let result = await generate()
            guard !Task.isCancelled, let self else { return }
            let shouldStage = stageAfterFill
            fillTask = nil
            stageAfterFill = false
            let current = composition.snapshot
            guard page == source, current.canvas == snapshot.canvas,
                  current.arrangement == snapshot.arrangement, current.background == snapshot.background else {
                if shouldStage { flash("画布已更改，未加入待渲染") }
                return
            }
            guard let result else {
                flash(shouldStage ? "智能填充失败，未加入待渲染" : "无法读取画布上的照片")
                return
            }
            let background = PhotoBackground(color: result.color, backdrop: result.backdrop)
            applyPhotoBackground(background, from: source, undo: undo)
            if shouldStage {
                guard page.photoBackground == background, canStage else {
                    flash("未能加入待渲染，请检查照片")
                    return
                }
                stage(undo: undo)
            }
        }
    }

    func clearCanvas(undo: UndoManager?) {
        resetPairing()
        dragSession.clear()
        composition.clearPage(page.id, undo: undo)
    }

    func removeSelectedPhotos(undo: UndoManager?) {
        let targets = Set(page.slots.filter { selectedSlots.contains($0.id) && $0.assetID != nil }.map(\.id))
        guard !targets.isEmpty else { return }
        composition.removePhotos(in: targets, page: page.id, undo: undo)
    }

    func nudgeSelectedPhotos(dx: CGFloat, dy: CGFloat, undo: UndoManager?) {
        let current = page
        guard current.template == .free, !selectedSlots.isEmpty else { return }
        let snapshot = composition.snapshot
        let canvas = snapshot.canvas
        let bounds = CGRect(x: 0, y: 0, width: canvas.width, height: canvas.height)
        let placements = current.placements(in: snapshot, assets: library.assets)
        var updates: [UUID: FreePhotoFrame] = [:]
        for placement in placements where selectedSlots.contains(placement.id) {
            let base = placement.image ?? placement.slot
            let nudged = FreePhotoResize.nudge(photo: base, by: CGSize(width: dx, height: dy), in: bounds)
            if nudged != base {
                updates[placement.id] = FreePhotoFrame(rect: nudged, canvas: canvas)
            }
        }
        guard !updates.isEmpty else { return }
        composition.applyFrames(updates, page: current, action: "微调照片位置", undo: undo)
    }

    /// Applies a background computed asynchronously from `sourcePage`'s photos, unless the user
    /// has since moved to another page or changed that page (its photos or its background).
    func applyPhotoBackground(_ background: PhotoBackground, from sourcePage: CollagePage, undo: UndoManager?) {
        guard page == sourcePage else { return }
        composition.setPhotoBackground(background, page: sourcePage.id, undo: undo)
    }

    func placeAsset(_ asset: URL, slot: UUID? = nil, undo: UndoManager?) {
        guard library.assets[asset] != nil,
              let target = slot ?? selectedAddress?.slot
                  ?? page.slots.first(where: { $0.assetID == nil })?.id ?? page.slots.first?.id else { return }
        composition.place(asset, page: page.id, slot: target, undo: undo)
        slotID = nil
    }

    func receive(_ drag: PhotoDrag, page expected: CollagePage, slot: UUID, undo: UndoManager?) {
        guard composition.snapshot.page(expected.id) == expected, library.assets[drag.asset] != nil,
              expected.slots.contains(where: { $0.id == slot }) else { return }
        let target = SlotAddress(page: expected.id, slot: slot)
        switch drag.origin {
        case let .slot(pageID, slotID):
            composition.swap(SlotAddress(page: pageID, slot: slotID), target, photo: drag.asset, undo: undo)
        case .library:
            guard library.visibleAssets.contains(where: { $0.id == drag.asset }) else { return }
            if expected.id == page.id {
                placeAsset(drag.asset, slot: slot, undo: undo)
            } else {
                composition.place(drag.asset, page: expected.id, slot: slot, undo: undo)
            }
        }
    }

    func randomize(undo: UndoManager?) {
        randomRequestID = UUID()
        let current = page
        let previous = Dictionary(uniqueKeysWithValues: current.slots.compactMap { slot in
            slot.assetID.map { (slot.id, $0) }
        })
        guard let photos = RandomPairing.propose(
            slots: current.slots, keeping: keptSlot, candidates: library.visibleAssets.map(\.id),
            usage: composition.usage, excluding: previous
        ) else { return }
        applyPair(photos, to: current, reason: nil, undo: undo)
    }

    func applyPair(_ photos: [UUID: URL], to expected: CollagePage, reason: String?, undo: UndoManager?) {
        guard expected == page, photos.values.allSatisfy({ library.assets[$0] != nil }) else { return }
        if reason != nil && photos.values.contains(where: { composition.usage[$0, default: 0] > 0 }) { return }
        composition.applyPair(photos, to: page.id, action: reason == nil ? "随机配图" : "智能配对", undo: undo)
        pairingExplanation = reason.map { (page, $0) }
    }

    func toggleKeep() {
        if keptSlot != nil {
            retainedPhoto = nil
        } else if let address = selectedAddress, let photo = composition.snapshot.asset(at: address) {
            retainedPhoto = (address, photo)
        }
    }

    func resetPairing() {
        retainedPhoto = nil
        pairingExplanation = nil
        randomRequestID = UUID()
    }
}
