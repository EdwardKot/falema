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

    /// Rearranges `page` to the template. An imported template's `canvas` also sets the canvas
    /// proportion and base background, all as one undoable step.
    func applyPageTemplate(
        _ template: PageTemplateDefinition, canvas look: TemplateCanvas? = nil, to page: CollagePage, undo: UndoManager?
    ) {
        guard snapshot.page(page.id) == page, template.isValid, look?.isValid != false,
              page.slots.lazy.compactMap(\.assetID).count <= template.frames.count else { return }
        let slots = page.slots.dropLast(max(0, page.slots.count - template.frames.count))
        let fitsInPlace = slots.compactMap(\.assetID).count == page.slots.compactMap(\.assetID).count
        let reusable = fitsInPlace ? Array(slots) : page.slots.filter { $0.assetID != nil }
        edit(look == nil ? "应用版式模板" : "应用版式", undo: undo) {
            if let look { $0.applyCanvas(look) }
            $0.updatePage(page.id) { target in
                if look?.background != nil { target.photoBackground = nil }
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

extension CompositionSnapshot {
    /// Switches to the template's proportion (keeping the current long edge) unless the canvas
    /// already has it, then takes its background and paper.
    mutating func applyCanvas(_ look: TemplateCanvas) {
        let target = look.aspect.ratio
        let current = Double(canvas.width) / Double(canvas.height)
        if abs(current - target) / target > 0.005 {
            let long = Double(max(canvas.width, canvas.height))
            let size = target >= 1
                ? PixelSize(width: Int(long), height: Int((long / target).rounded()))
                : PixelSize(width: Int((long * target).rounded()), height: Int(long))
            preset = .custom
            canvas = size.clamped
        }
        if let color = look.background { background = color }
        if let material = look.material {
            self.material = material
            let strength = min(1, max(0, look.paperStrength ?? 1))
            paperStrength = strength == 1 ? nil : strength
        }
    }
}
