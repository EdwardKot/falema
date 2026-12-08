import Foundation
import Testing
@testable import CollageWorkspace

struct CreativeExtensionTests {
    @MainActor @Test func aligningAndDistributingUncroppedPhotosPreservesSizesAndSupportsUndo() throws {
        let model = Composition()
        let id = model.snapshot.draft.id
        #expect(model.setTemplate(.free, page: id, undo: nil))
        model.addSlot(page: id, undo: nil)

        let canvas = model.snapshot.canvas
        let photoSizes = [PixelSize(width: 4, height: 3), PixelSize(width: 3, height: 4), PixelSize(width: 3, height: 2)]
        let rects = [
            CGRect(x: 70, y: 120, width: 280, height: 240),
            CGRect(x: 390, y: 320, width: 240, height: 240),
            CGRect(x: 1000, y: 500, width: 270, height: 240)
        ]
        let assets = Dictionary(uniqueKeysWithValues: photoSizes.enumerated().map { index, size in
            let url = URL(fileURLWithPath: "/sample/\(index).jpg")
            return (url, PhotoAsset(url: url, folder: url.deletingLastPathComponent(), version: nil, size: size))
        })
        for (index, slot) in model.snapshot.draft.slots.enumerated() {
            model.place(URL(fileURLWithPath: "/sample/\(index).jpg"), page: id, slot: slot.id, undo: nil)
            model.position(FreePhotoFrame(rect: rects[index], canvas: canvas), page: model.snapshot.draft,
                           slot: slot.id, undo: nil)
        }
        let original = model.snapshot.draft
        let first = original.placements(in: model.snapshot, assets: assets)
        let undo = UndoManager()
        undo.groupsByEvent = false
        let align = try #require(PhotoAlignment.top.frames(for: first, canvas: canvas))
        undo.beginUndoGrouping()
        model.applyFrames(align, page: original, action: "顶对齐", undo: undo)
        undo.endUndoGrouping()
        let aligned = model.snapshot.draft.placements(in: model.snapshot, assets: assets)
        let top = try #require(aligned[0].image?.minY)
        #expect(aligned.allSatisfy { abs(($0.image?.minY ?? -1) - top) < 0.0001 })

        let gaps = try #require(PhotoAlignment.horizontalGaps.frames(for: aligned, canvas: canvas))
        undo.beginUndoGrouping()
        model.applyFrames(gaps, page: model.snapshot.draft, action: "水平等距", undo: undo)
        undo.endUndoGrouping()
        let after = model.snapshot.draft.placements(in: model.snapshot, assets: assets).compactMap(\.image)
        #expect(after.count == 3)
        #expect(abs((after[1].minX - after[0].maxX) - (after[2].minX - after[1].maxX)) < 0.0001)
        for (before, updated) in zip(first.compactMap(\.image), after) {
            #expect(abs(before.width - updated.width) < 0.0001)
            #expect(abs(before.height - updated.height) < 0.0001)
        }
        undo.undo()
        undo.undo()
        #expect(model.snapshot.draft == original)
    }

    @MainActor @Test func reusableTemplatesPersistGeometryWithoutReferencesAndCannotDropPhotos() throws {
        let suite = UUID().uuidString
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let library = PageTemplateLibrary(defaults: defaults)
        let source = Composition()
        let id = source.snapshot.draft.id
        #expect(source.setTemplate(.free, page: id, undo: nil))
        source.addSlot(page: id, undo: nil)
        try library.save("故事三张", page: source.snapshot.draft, snapshot: source.snapshot)
        let stored = try #require(PageTemplateLibrary(defaults: defaults).templates.first)

        let target = Composition()
        let original = target.snapshot.draft
        let references = (1...2).map { URL(fileURLWithPath: "/test-\($0).jpg") }
        for (slot, photo) in zip(original.slots, references) { target.place(photo, page: original.id, slot: slot.id, undo: nil) }
        target.applyPageTemplate(stored.definition, to: target.snapshot.draft, undo: nil)
        let applied = target.snapshot.draft
        #expect(applied.slots.compactMap(\.assetID) == references)
        #expect(applied.slots.prefix(2).map(\.id) == original.slots.map(\.id))
        #expect(applied.slots.map(\.freeFrame) == stored.definition.frames)
        target.applyPageTemplate(PageTemplateDefinition(layout: .single, frames: [nil]), to: applied, undo: nil)
        #expect(target.snapshot.draft == applied)

        target.place(references[0], page: applied.id, slot: applied.slots[2].id, undo: nil)
        target.stageDraft(undo: nil)
        #expect(target.snapshot.draft.slots.allSatisfy { $0.assetID == nil })
        #expect(target.snapshot.draft.slots.map(\.freeFrame) == stored.definition.frames)
        try library.remove(stored.id)
        #expect(PageTemplateLibrary(defaults: defaults).templates.isEmpty)
    }

    @Test func paperStrengthChangesOutputAndOlderProjectsDefaultToFullStrength() throws {
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 256, height: 256)
        func pixels(_ state: CompositionSnapshot) throws -> Data {
            let image = try PageRasterizer.render(state.draft, state: state, assets: [:]).sdr
            return try #require(image.dataProvider?.data) as Data
        }
        let plain = try pixels(state)
        state.material = .cotton
        let oldData = try JSONEncoder().encode(state)
        #expect(try JSONDecoder().decode(CompositionSnapshot.self, from: oldData).textureStrength == 1)
        let cotton = try pixels(state)
        state.paperStrength = 0.35
        let muted = try pixels(state)
        #expect(muted != plain && muted != cotton)
        state.material = .laid
        #expect(try pixels(state) != muted)
        state.paperStrength = 0
        #expect(try pixels(state) == plain)
    }

    @Test func relationshipPrefersSupportedStoryOverUnrelatedScenes() {
        let detail = PhotoSemantics(subjects: ["建筑"], scenes: [], framing: .init(
            faceHeight: nil, subjectCoverage: 0.41, hasScene: false
        ))
        let establishing = PhotoSemantics(subjects: ["建筑"], scenes: ["城市"], framing: .init(
            faceHeight: nil, subjectCoverage: 0.08, hasScene: true
        ))
        let unrelated = PhotoSemantics(subjects: [], scenes: ["水边"], framing: .environment)
        let story = PairRelationship(anchor: detail, partner: establishing, sameTone: false)
        let similar = PairRelationship(anchor: detail, partner: detail, sameTone: true)
        let weak = PairRelationship(anchor: detail, partner: unrelated, sameTone: true)
        #expect(story.partnerFirst && story.reason.contains("环境照"))
        #expect(story.bonus > similar.bonus && similar.bonus > weak.bonus)
        #expect(!weak.reason.contains("环境照"))
        // A pinned detail shot that stays first must not claim the environment shot opens the pair.
        #expect(story.reason(anchorFirst: true).hasPrefix("建筑 · 近景细节开场"))
        #expect(story.reason(anchorFirst: false) == story.reason)
    }

    @Test func repeatedUsesHaveOneJumpPerPageAndFilterByFilenameAndUsage() throws {
        let same = URL(fileURLWithPath: "/sample/cafe.jpg")
        let other = URL(fileURLWithPath: "/sample/cafe-2.jpg")
        let first = CollagePage(slots: [PhotoSlot(assetID: same), PhotoSlot(assetID: same)])
        let second = CollagePage(slots: [PhotoSlot(assetID: same), PhotoSlot()])
        let uses = StagedPhotoUsage(pages: [second, first])
        let locations = try #require(uses.locations[same])
        #expect(uses.counts[same] == 3)
        #expect(locations.map(\.id) == [second.id, first.id])
        #expect(locations.map(\.count) == [1, 2])
        #expect(locations.map(\.number) == [1, 2])
        let files = [same, other].map { PhotoAsset(url: $0, folder: $0.deletingLastPathComponent(), version: nil,
                                                 size: PixelSize(width: 4, height: 3)) }
        let filter = GalleryFilter(search: "CAFÉ", usage: .unused)
        #expect(filter.apply(to: files, counts: uses.counts, tones: nil).map(\.id) == [other])
    }
}
