import Foundation

extension Composition {
    func applyFrames(_ frames: [UUID: FreePhotoFrame], page: CollagePage, action: String, undo: UndoManager?) {
        guard page.template == .free, snapshot.page(page.id) == page, !frames.isEmpty,
              frames.values.allSatisfy(\.isValid),
              Set(frames.keys).isSubset(of: Set(page.slots.map(\.id))) else { return }
        edit(action, undo: undo) {
            $0.updatePage(page.id) { target in
                for index in target.slots.indices {
                    if let frame = frames[target.slots[index].id] {
                        target.slots[index].freeFrame = frame
                    }
                }
            }
        }
    }

    func applyPageTemplate(_ template: PageTemplateDefinition, to page: CollagePage, undo: UndoManager?) {
        guard snapshot.page(page.id) == page, template.isValid,
              page.slots.lazy.compactMap(\.assetID).count <= template.frames.count else { return }
        let slots = page.slots.dropLast(max(0, page.slots.count - template.frames.count))
        let fitsInPlace = slots.compactMap(\.assetID).count == page.slots.compactMap(\.assetID).count
        let reusable = fitsInPlace ? Array(slots) : page.slots.filter { $0.assetID != nil }
        edit("应用版式模板", undo: undo) {
            $0.updatePage(page.id) { target in
                target.template = template.layout
                target.slots = template.frames.enumerated().map { index, frame in
                    var slot = reusable.indices.contains(index) ? reusable[index] : PhotoSlot()
                    slot.freeFrame = frame
                    return slot
                }
            }
        }
    }
}
