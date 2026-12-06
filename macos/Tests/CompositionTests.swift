import Foundation
import Testing
@testable import CollageWorkspace

struct CompositionTests {
    @MainActor @Test func stagingCountsPhotosAndUndoRestoresTheDraft() throws {
        let model = Composition()
        let undo = UndoManager()
        undo.groupsByEvent = false
        let photo = URL(fileURLWithPath: "/sample.jpg")
        let page = model.snapshot.draft
        for slot in page.slots { model.place(photo, page: page.id, slot: slot.id, undo: nil) }
        #expect(model.usage.isEmpty)
        #expect(RenderBatch(snapshot: model.snapshot, assets: [:]).pages.isEmpty)

        undo.beginUndoGrouping()
        model.stageDraft(undo: undo)
        undo.endUndoGrouping()
        #expect(model.usage[photo] == 2)
        #expect(model.snapshot.stagedPages.first?.id == page.id)
        #expect(model.snapshot.draft.id != page.id)
        undo.undo()
        #expect(model.usage.isEmpty)
        #expect(model.snapshot.draft.id == page.id)
        undo.redo()
        #expect(model.usage[photo] == 2)
        model.setPreset(.moments, undo: nil)
        #expect(model.snapshot.stagedPages.first?.slots.map(\.assetID) == [photo, photo])
        #expect(model.snapshot.canvas == PublicationPreset.moments.canvas)
    }

    @MainActor @Test func crossPageSwapAndReplaceKeepUsageInSync() throws {
        let model = Composition()
        let undo = UndoManager()
        undo.groupsByEvent = false
        let photos = (1...4).map { URL(fileURLWithPath: "/photo-\($0).jpg") }
        for pair in [photos[0...1], photos[2...3]] {
            let draft = model.snapshot.draft
            for (slot, photo) in zip(draft.slots, pair) {
                model.place(photo, page: draft.id, slot: slot.id, undo: nil)
            }
            model.stageDraft(undo: nil)
        }
        let first = model.snapshot.stagedPages[0]
        let second = model.snapshot.stagedPages[1]
        let source = SlotAddress(page: first.id, slot: first.slots[1].id)
        let target = SlotAddress(page: second.id, slot: second.slots[0].id)

        undo.beginUndoGrouping()
        model.swap(source, target, photo: photos[1], undo: undo)
        undo.endUndoGrouping()
        let reworked = [[photos[0], photos[2]], [photos[1], photos[3]]]
        #expect(model.snapshot.stagedPages.map { $0.slots.compactMap(\.assetID) } == reworked)
        #expect(model.usage == Dictionary(uniqueKeysWithValues: photos.map { ($0, 1) }))
        undo.undo()
        #expect(model.snapshot.stagedPages == [first, second])
        undo.redo()
        #expect(model.snapshot.stagedPages.map { $0.slots.compactMap(\.assetID) } == reworked)

        // A marked slot whose content has changed can no longer be the source.
        let reordered = model.snapshot.stagedPages
        model.swap(source, target, photo: photos[1], undo: nil)
        #expect(model.snapshot.stagedPages == reordered)

        undo.beginUndoGrouping()
        model.place(photos[0], page: source.page, slot: source.slot, undo: undo)
        undo.endUndoGrouping()
        #expect(model.usage[photos[0]] == 2)
        #expect(model.usage[photos[2]] == nil)
        undo.undo()
        #expect(model.usage == Dictionary(uniqueKeysWithValues: photos.map { ($0, 1) }))
    }

    @MainActor @Test func reviewedBatchNumbersFollowQueueAndBlockIncompletePages() throws {
        let model = Composition()
        let undo = UndoManager()
        undo.groupsByEvent = false
        let url = URL(fileURLWithPath: "/photo.jpg")
        let asset = PhotoAsset(url: url, folder: url.deletingLastPathComponent(), version: nil,
                               size: PixelSize(width: 4, height: 3))
        for _ in 0..<2 {
            let draft = model.snapshot.draft
            for slot in draft.slots { model.place(url, page: draft.id, slot: slot.id, undo: nil) }
            model.stageDraft(undo: nil)
        }
        let first = model.snapshot.stagedPages[0]
        let second = model.snapshot.stagedPages[1]
        model.movePage(second.id, offset: -1, undo: nil)
        let reviewed = RenderBatch(snapshot: model.snapshot, assets: [url: asset])
        #expect(reviewed.pages.map(\.page.id) == [second.id, first.id])
        #expect(reviewed.pages.map(\.fileName) == ["01.jpg", "02.jpg"])
        #expect(reviewed.blockingIssue == nil)
        #expect(RenderBatch(snapshot: model.snapshot, assets: [:]).blockingIssue?.page == second.id)

        undo.beginUndoGrouping()
        model.deletePage(second.id, undo: undo)
        undo.endUndoGrouping()
        #expect(model.usage[url] == 2)
        undo.undo()
        #expect(model.usage[url] == 4)
        model.place(nil, page: second.id, slot: second.slots[0].id, undo: nil)
        #expect(RenderBatch(snapshot: model.snapshot, assets: [url: asset]).blockingIssue?.page == second.id)
        #expect(reviewed.blockingIssue == nil)
    }

    @Test func randomKeepsOneAndPrefersUnused() throws {
        let photos = ["a", "b", "c"].map { URL(fileURLWithPath: "/\($0).jpg") }
        let keep = PhotoSlot(assetID: photos[0])
        let target = PhotoSlot()
        let suggestion = try #require(RandomPairing.propose(
            slots: [keep, target], keeping: keep.id, candidates: photos, usage: [photos[1]: 1]
        ))
        #expect(suggestion == [target.id: photos[2]])
    }
}
