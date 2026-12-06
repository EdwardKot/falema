import Foundation

extension Composition {
    @discardableResult
    func setTemplate(_ template: PageTemplate, page id: UUID, undo: UndoManager?) -> Bool {
        guard let page = snapshot.page(id) else { return false }
        let occupied = page.slots.filter { $0.assetID != nil }
        guard occupied.count <= template.slotLimit else { return false }
        let current = page.placements(in: snapshot, assets: [:])
        edit("换版式", undo: undo) {
            $0.updatePage(id) { page in
                page.template = template
                if page.slots.count > template.slotLimit {
                    page.slots = occupied + page.slots.filter { $0.assetID == nil }.prefix(template.slotLimit - occupied.count)
                }
                while page.slots.count < template.initialCount { page.slots.append(PhotoSlot()) }
                if template == .free {
                    for index in page.slots.indices where page.slots[index].freeFrame == nil {
                        if let rect = current.first(where: { $0.id == page.slots[index].id })?.guide {
                            page.slots[index].freeFrame = FreePhotoFrame(rect: rect, canvas: snapshot.canvas)
                        }
                    }
                }
            }
        }
        return true
    }

    func addSlot(page id: UUID, undo: UndoManager?) {
        let size = snapshot.canvas
        edit("添加照片位", undo: undo) {
            $0.updatePage(id) { page in
                guard page.slots.count < page.template.slotLimit else { return }
                let frame = page.template == .free
                    ? Self.freeFrame(near: CGPoint(x: 0.62, y: 0.62), photo: PixelSize(width: 4, height: 3), canvas: size)
                    : nil
                page.slots.append(PhotoSlot(freeFrame: frame))
            }
        }
    }

    func placeInFreeSpace(_ asset: PhotoAsset, at point: CGPoint, page expected: CollagePage, undo: UndoManager?) {
        guard expected.template == .free, snapshot.page(expected.id) == expected else { return }
        let frame = Self.freeFrame(near: point, photo: asset.size, canvas: snapshot.canvas)
        edit("在画布放置照片", undo: undo) {
            $0.updatePage(expected.id) { page in
                if let empty = page.slots.firstIndex(where: { $0.assetID == nil }) {
                    page.slots[empty].assetID = asset.id
                    page.slots[empty].freeFrame = frame
                } else if page.slots.count < page.template.slotLimit {
                    page.slots.append(PhotoSlot(assetID: asset.id, freeFrame: frame))
                }
            }
        }
    }

    private static func freeFrame(near point: CGPoint, photo: PixelSize, canvas: PixelSize) -> FreePhotoFrame {
        let maxWidth = Double(canvas.width) * 0.46
        let maxHeight = Double(canvas.height) * 0.46
        let scale = min(maxWidth / Double(photo.width), maxHeight / Double(photo.height))
        let width = Double(photo.width) * scale
        let height = Double(photo.height) * scale
        let rect = CGRect(x: min(Double(canvas.width) - width, max(0, point.x * Double(canvas.width) - width / 2)),
                          y: min(Double(canvas.height) - height, max(0, point.y * Double(canvas.height) - height / 2)),
                          width: width, height: height)
        return FreePhotoFrame(rect: rect, canvas: canvas)
    }

    func removeSlot(_ slot: UUID, page id: UUID, undo: UndoManager?) {
        edit("删除照片位", undo: undo) {
            $0.updatePage(id) { page in
                guard page.slots.count > page.template.initialCount else { return }
                page.slots.removeAll { $0.id == slot }
            }
        }
    }

    func position(_ frame: FreePhotoFrame, page expected: CollagePage, slot id: UUID, undo: UndoManager?) {
        guard frame.isValid, expected.template == .free, snapshot.page(expected.id) == expected else { return }
        edit("移动或缩放照片", undo: undo) {
            $0.updatePage(expected.id) { page in
                if let index = page.slots.firstIndex(where: { $0.id == id }) {
                    page.slots[index].freeFrame = frame
                }
            }
        }
    }

    func moveLayer(_ id: UUID, on page: CollagePage, toFront: Bool, undo: UndoManager?) {
        guard page.template == .free, snapshot.page(page.id) == page else { return }
        let frames = page.placements(in: snapshot, assets: [:])
        let canvas = snapshot.canvas
        edit("调整照片叠放顺序", undo: undo) {
            $0.updatePage(page.id) { target in
                for index in target.slots.indices where target.slots[index].freeFrame == nil {
                    if let frame = frames.first(where: { $0.id == target.slots[index].id }) {
                        target.slots[index].freeFrame = FreePhotoFrame(rect: frame.slot, canvas: canvas)
                    }
                }
                guard let index = target.slots.firstIndex(where: { $0.id == id }) else { return }
                let slot = target.slots.remove(at: index)
                target.slots.insert(slot, at: toFront ? target.slots.count : 0)
            }
        }
    }

    func fitCanvas(to photo: PixelSize, undo: UndoManager?) {
        let scale = min(1, 6144.0 / Double(max(photo.width, photo.height)))
        edit("画布适应照片", undo: undo) { state in
            state.preset = .custom
            state.canvas = PixelSize(width: Int((Double(photo.width) * scale).rounded()),
                                     height: Int((Double(photo.height) * scale).rounded())).clamped
            state.arrangement = Arrangement(topInset: 0, bottomInset: 0, gap: 0)
        }
    }
}
