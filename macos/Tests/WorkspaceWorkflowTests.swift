import CoreGraphics
import Foundation
import os
import Testing
@testable import CollageWorkspace

struct WorkspaceWorkflowTests {
    @MainActor @Test func automaticPairWritesToCanvasImmediatelyAndCanBeUndone() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        for index in 1...3 { try JPEGWriterTests.writeFixture(to: folder.appending(path: "photo-\(index).png")) }

        let library = AssetLibrary()
        library.open(folder)
        try await waitUntil { library.loadingFolder == nil }
        let photos = library.visibleAssets
        try #require(photos.count == 3)
        let model = Composition()
        let editing = WorkspaceEditing(composition: model, library: library)
        let lead = editing.page.slots[0].id
        let partner = editing.page.slots[1].id
        editing.placeAsset(photos[0].id, slot: lead, undo: nil)
        editing.slotID = lead
        editing.toggleKeep()

        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        editing.randomize(undo: undo)
        undo.endUndoGrouping()
        #expect(editing.canStage)
        #expect(editing.page.slots[0].assetID == photos[0].id)
        #expect(editing.keptSlot == lead)
        #expect(undo.undoActionName == "随机配图")
        undo.undo()
        let beforeSmart = editing.page
        #expect(beforeSmart.slots[0].assetID == photos[0].id)
        #expect(beforeSmart.slots[1].assetID == nil)

        undo.beginUndoGrouping()
        editing.applyPair([partner: photos[2].id], to: beforeSmart, reason: "色调相近", undo: undo)
        undo.endUndoGrouping()
        #expect(editing.canStage)
        #expect(editing.page.slots[1].assetID == photos[2].id)
        #expect(editing.pairReason == "色调相近")
        editing.applyPair([partner: photos[1].id], to: beforeSmart, reason: "旧结果", undo: nil)
        #expect(editing.page.slots[1].assetID == photos[2].id)
        #expect(undo.undoActionName == "智能配对")
        undo.undo()
        #expect(editing.page == beforeSmart)
        #expect(editing.pairReason == nil)

        editing.applyPair([partner: photos[2].id], to: beforeSmart, reason: "色调相近", undo: nil)
        editing.stage(undo: nil)
        let next = editing.page
        let nextLead = next.slots[0].id
        let nextPartner = next.slots[1].id
        editing.applyPair([nextLead: photos[2].id, nextPartner: photos[1].id], to: next, reason: "迟到结果", undo: nil)
        #expect(editing.page == next)
    }

    @MainActor @Test(.timeLimit(.minutes(1)))
    func nestedFolderRetainsStagedAssetsAndAcceptsOnlyCurrentLibraryDrags() async throws {
        let parent = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let child = parent.appending(path: "子文件夹", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: child, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: parent) }
        try JPEGWriterTests.writeFixture(to: parent.appending(path: "photo.png"))
        try JPEGWriterTests.writeFixture(to: child.appending(path: "photo.png"))

        let library = AssetLibrary()
        let composition = Composition()
        let editing = WorkspaceEditing(composition: composition, library: library)
        library.open(parent)
        try await waitUntil { library.loadingFolder == nil }
        let parentAsset = try #require(library.visibleAssets.first)
        #expect(library.children[parent.standardizedFileURL] == [child.standardizedFileURL])
        for slot in editing.page.slots { editing.placeAsset(parentAsset.id, slot: slot.id, undo: nil) }
        editing.stage(undo: nil)

        library.select(child.standardizedFileURL)
        try await waitUntil { library.loadingFolder == nil }
        let childAsset = try #require(library.visibleAssets.first)
        #expect(childAsset.name == parentAsset.name)
        #expect(childAsset.id != parentAsset.id)
        #expect(childAsset.folder == parent)
        #expect(library.assets[parentAsset.id] != nil)
        let draft = editing.page
        let staleDrag = PhotoDrag(asset: parentAsset.id, origin: .library)
        let firstSlot = try #require(draft.slots.first?.id)
        editing.receive(staleDrag, page: draft, slot: firstSlot, undo: nil)
        #expect(editing.page == draft)

        let childDrag = PhotoDrag(asset: childAsset.id, origin: .library)
        for slot in draft.slots { editing.receive(childDrag, page: editing.page, slot: slot.id, undo: nil) }
        editing.stage(undo: nil)
        let staged = composition.snapshot.stagedPages
        try #require(staged.count == 2)
        editing.choosePage(staged[0].id)
        let swap = PhotoDrag(
            asset: parentAsset.id,
            origin: .slot(page: staged[0].id, slot: staged[0].slots[0].id)
        )
        let id = editing.dragSession.begin(swap, at: .zero)
        editing.dragSession.end(id, at: .zero)
        #expect(editing.dragSession.acceptRelease(id))
        #expect(!editing.dragSession.acceptRelease(id))

        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        editing.receive(swap, page: staged[1], slot: staged[1].slots[0].id, undo: undo)
        undo.endUndoGrouping()
        #expect(composition.snapshot.stagedPages[0].slots[0].assetID == childAsset.id)
        #expect(composition.snapshot.stagedPages[1].slots[0].assetID == parentAsset.id)
        #expect(composition.usage == [parentAsset.id: 2, childAsset.id: 2])
        undo.undo()
        #expect(composition.snapshot.stagedPages == staged)
    }

    @MainActor @Test(.timeLimit(.minutes(1)))
    func cancelledAndPartiallyFailedExportsRetryWithOriginalNames() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let output = folder.appending(path: "output", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: output, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let first = folder.appending(path: "first.png")
        let missing = folder.appending(path: "second.png")
        try JPEGWriterTests.writeFixture(to: first)
        let assets = [first, missing].map {
            PhotoAsset(url: $0, folder: folder, version: nil, size: PixelSize(width: 400, height: 300))
        }
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 192, height: 256)
        state.preservesHDR = false
        state.stagedPages = assets.map { CollagePage(slots: [PhotoSlot(assetID: $0.id), PhotoSlot(assetID: $0.id)]) }
        let batch = RenderBatch(snapshot: state, assets: Dictionary(uniqueKeysWithValues: assets.map { ($0.id, $0) }))
        let session = ExportSession()
        session.start(batch, to: output)
        session.cancel()
        try await waitUntil { session.progress == nil }
        #expect(session.canRetry)
        #expect(try FileManager.default.contentsOfDirectory(atPath: output.path).isEmpty)

        session.retry()
        try await waitUntil { session.progress == nil }
        #expect(session.canRetry)
        let completed = try #require(FileManager.default.contentsOfDirectory(atPath: output.path).first)
        #expect(completed.hasSuffix("-01.jpg"))
        let firstOutput = output.appending(path: completed)
        let original = try Data(contentsOf: firstOutput)

        try JPEGWriterTests.writeFixture(to: missing)
        session.retry()
        try await waitUntil { session.progress == nil }
        #expect(!session.canRetry)
        let expected = String(completed.dropLast("01.jpg".count)) + "02.jpg"
        #expect(try FileManager.default.contentsOfDirectory(atPath: output.path).sorted() == [completed, expected])

        session.start(batch, to: output)
        try await waitUntil { session.progress == nil }
        #expect(!session.canRetry)
        #expect(try FileManager.default.contentsOfDirectory(atPath: output.path).count == 4)
        #expect(try Data(contentsOf: firstOutput) == original)
    }

    @Test func previewImagesDeduplicatesInFlightDecodesAndKeepsSharedTaskWhenOneConsumerCancels() async throws {
        let decodeCount = OSAllocatedUnfairLock(initialState: 0)
        let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let ctx = try #require(CGContext(
            data: nil, width: 16, height: 16, bitsPerComponent: 8, bytesPerRow: 64,
            space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ))
        let stubImage = try #require(ctx.makeImage())
        let images = PreviewImages(thumbnailConcurrency: 4, canvasConcurrency: 2) { _ in
            decodeCount.withLock { $0 += 1 }
            Thread.sleep(forTimeInterval: 0.05)
            return stubImage
        }
        let asset = PhotoAsset(
            url: URL(fileURLWithPath: "/tmp/dedup-test.jpg"),
            folder: URL(fileURLWithPath: "/tmp"),
            version: nil,
            size: PixelSize(width: 400, height: 300)
        )
        let request = PreviewRequest(asset: asset, pixels: 360)

        let first = Task { await images.image(for: request) }
        let second = Task { await images.image(for: request) }
        try await Task.sleep(for: .milliseconds(10))
        first.cancel()

        let firstResult = await first.value
        let secondResult = await second.value
        #expect(firstResult == nil)
        #expect(secondResult != nil)
        #expect(decodeCount.withLock { $0 } == 1)

        // Subsequent cache hit must not trigger another decode.
        let cached = await images.image(for: request)
        #expect(cached != nil)
        #expect(decodeCount.withLock { $0 } == 1)
    }

    @MainActor @Test func keyboardRemoveAndNudgeSelectedPhotosCommitAtomicallyWithUndo() throws {
        let folder = URL(fileURLWithPath: "/sample/")
        let asset = PhotoAsset(url: folder.appending(path: "a.jpg"), folder: folder, version: nil, size: PixelSize(width: 400, height: 300))
        let library = AssetLibrary()
        library.addRelocated(asset)
        let composition = Composition()
        let editing = WorkspaceEditing(composition: composition, library: library)
        let undo = UndoManager()
        undo.groupsByEvent = false

        #expect(composition.setTemplate(.free, page: editing.page.id, undo: nil))
        let firstSlot = try #require(editing.page.slots.first?.id)
        editing.placeAsset(asset.id, slot: firstSlot, undo: nil)
        editing.slotID = firstSlot
        let beforeNudge = try #require(editing.page.placements(in: composition.snapshot, assets: library.assets).first?.image)

        undo.beginUndoGrouping()
        editing.nudgeSelectedPhotos(dx: 10, dy: -10, undo: undo)
        undo.endUndoGrouping()
        let afterNudge = try #require(editing.page.placements(in: composition.snapshot, assets: library.assets).first?.image)
        #expect(abs(afterNudge.minX - (beforeNudge.minX + 10)) < 0.01)
        #expect(abs(afterNudge.minY - (beforeNudge.minY - 10)) < 0.01)
        undo.undo()
        let undoneNudge = try #require(editing.page.placements(in: composition.snapshot, assets: library.assets).first?.image)
        #expect(abs(undoneNudge.minX - beforeNudge.minX) < 0.01)

        undo.beginUndoGrouping()
        editing.removeSelectedPhotos(undo: undo)
        undo.endUndoGrouping()
        #expect(editing.page.slots.first?.assetID == nil)
        undo.undo()
        #expect(editing.page.slots.first?.assetID == asset.id)
    }

    @MainActor @Test(.timeLimit(.minutes(1)))
    func concurrentExportSessionWritesSixOrderedPagesCleanly() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let output = folder.appending(path: "output", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: output, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }

        let file = folder.appending(path: "source.png")
        try JPEGWriterTests.writeFixture(to: file)
        let asset = PhotoAsset(url: file, folder: folder, version: nil, size: PixelSize(width: 400, height: 300))
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 240, height: 320)
        state.preservesHDR = false
        state.stagedPages = (1...6).map { _ in
            CollagePage(slots: [PhotoSlot(assetID: asset.id), PhotoSlot(assetID: asset.id)])
        }
        let batch = RenderBatch(snapshot: state, assets: [asset.id: asset])
        let session = ExportSession(maxConcurrency: 3)
        session.start(batch, to: output)
        try await waitUntil { session.progress == nil }
        #expect(!session.canRetry)
        #expect(session.isCompleted)
        #expect(session.completedSummary == "已导出 6 张至output")
        session.acknowledgeCompletion()
        #expect(!session.isCompleted)
        #expect(session.completedSummary == nil)
        #expect(session.message == nil)
        let written = try FileManager.default.contentsOfDirectory(atPath: output.path).filter { $0.hasSuffix(".jpg") }.sorted()
        #expect(written.count == 6)
        for index in 1...6 {
            #expect(written[index - 1].hasSuffix(String(format: "-%02d.jpg", index)))
        }
    }

    @Test func previewCacheReturnsSynchronousHitsAfterDecode() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }

        let url = folder.appending(path: "tile.png")
        try JPEGWriterTests.writeFixture(to: url)
        let size = try #require(ImageDecoder.displaySize(at: url))
        let asset = PhotoAsset(url: url, folder: folder, version: nil, size: size)
        let request = PreviewRequest(asset: asset, pixels: PreviewImages.thumbnailMaxPixels)
        let cache = PreviewImages()

        #expect(cache.cachedImage(for: request) == nil)
        let decoded = await cache.image(for: request)
        #expect(decoded != nil)
        #expect(cache.cachedImage(for: request) != nil)
    }

    @MainActor @Test func dragSessionSeparatesActivePhotoFromPointerUpdates() {
        let session = PhotoDragSession()
        let photo = PhotoDrag(asset: URL(fileURLWithPath: "/sample.jpg"), origin: .library)

        #expect(session.activePhoto == nil)
        let id = session.begin(photo, at: CGPoint(x: 10, y: 20))
        #expect(session.activePhoto == photo)
        session.update(id, to: CGPoint(x: 120, y: 240))
        #expect(session.activePhoto == photo)
        #expect(session.active?.point == CGPoint(x: 120, y: 240))
        session.end(id, at: CGPoint(x: 120, y: 240))
        #expect(session.activePhoto == nil)
        #expect(session.active == nil)
        #expect(session.released?.photo == photo)
    }

    @Test func exportConcurrencyThrottlesAndRasterizerClampsHighResolutionCanvases() throws {
        #expect(ExportSession.concurrencyLimit(for: PixelSize(width: 1440, height: 1920), pageCount: 6, baseLimit: 3) == 3)
        #expect(ExportSession.concurrencyLimit(for: PixelSize(width: 3000, height: 4000), pageCount: 6, baseLimit: 3) == 2)
        #expect(ExportSession.concurrencyLimit(for: PixelSize(width: 6144, height: 6144), pageCount: 6, baseLimit: 3) == 1)

        var snapshot = CompositionSnapshot()
        snapshot.preset = .custom
        snapshot.canvas = PixelSize(width: 6144, height: 61440)
        snapshot.preservesHDR = false
        let rendered = try PageRasterizer.render(CollagePage.empty(slotCount: 1), state: snapshot, assets: [:])
        #expect(rendered.sdr.width == 6144)
        #expect(rendered.sdr.height == 6144)
        #expect(rendered.hdr == nil)
    }

    @MainActor private func waitUntil(_ finished: () -> Bool) async throws {
        let deadline = ContinuousClock.now.advanced(by: .seconds(10))
        while !finished(), ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(10))
        }
        try #require(finished())
    }
}
