import Foundation
import Testing
@testable import CollageWorkspace

struct ProjectDocumentTests {
    @MainActor @Test func restoresProjectAndRemapsMissingPhotoAfterRelink() async throws {
        let work = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let root = work.appending(path: "素材", directoryHint: .isDirectory)
        let child = root.appending(path: "子目录", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: child, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        let photo = child.appending(path: "original.png").standardizedFileURL
        let moved = child.appending(path: "moved.png").standardizedFileURL
        try JPEGWriterTests.writeFixture(to: photo)
        let projectURL = work.appending(path: "test.flmproject")

        let library = AssetLibrary()
        library.open(root)
        try await finishScan(library)
        library.select(child.standardizedFileURL)
        try await finishScan(library)
        #expect(library.visibleAssets.map(\.id) == [photo])
        let composition = Composition()
        let draftID = composition.snapshot.draft.id
        #expect(composition.setTemplate(.free, page: draftID, undo: nil))
        for slot in composition.snapshot.draft.slots {
            composition.place(photo, page: draftID, slot: slot.id, undo: nil)
        }
        let draft = composition.snapshot.draft
        let frame = FreePhotoFrame(rect: CGRect(x: 100, y: 120, width: 540, height: 420), canvas: composition.snapshot.canvas)
        composition.position(frame, page: draft, slot: draft.slots[0].id, undo: nil)
        composition.setMaterial(.cotton, undo: nil)
        composition.setTextureStrength(0.35, undo: nil)
        composition.setPreservesHDR(false, undo: nil)
        composition.stageDraft(undo: nil)

        let session = ProjectSession()
        await session.save(to: projectURL, snapshot: composition.snapshot, page: draftID, library: library)
        #expect(session.error == nil)
        let saved = try await ProjectStorage().read(from: projectURL)
        #expect(saved.snapshot == composition.snapshot)
        #expect(saved.sources.selectedFolder == child.standardizedFileURL)
        #expect(saved.sources.references.first?.grant == root.standardizedFileURL)

        let library2 = AssetLibrary()
        let composition2 = Composition()
        let editor2 = WorkspaceEditing(composition: composition2, library: library2)
        let session2 = ProjectSession()
        await session2.open(projectURL, composition: composition2, library: library2, editing: editor2, undo: nil)
        try await finishScan(library2)
        #expect(session2.error == nil)
        #expect(library2.assets[photo] != nil)
        #expect(editor2.page.id == draftID)
        #expect(library2.selectedFolder == child.standardizedFileURL)
        #expect(composition2.snapshot == saved.snapshot)

        try FileManager.default.moveItem(at: photo, to: moved)
        await session2.open(projectURL, composition: composition2, library: library2, editing: editor2, undo: nil)
        try await finishScan(library2)
        #expect(composition2.snapshot.referencedAssets == [photo])
        #expect(RenderBatch(snapshot: composition2.snapshot, assets: library2.assets).blockingIssue != nil)
        let replacement = try #require(await library2.bookmarkReader.readPhoto(moved))
        library2.addRelocated(replacement)
        composition2.relink(photo, to: replacement.id, undo: nil)
        #expect(composition2.usage == [moved: 2])
        #expect(editor2.page.slots.first?.freeFrame == frame)

        await session2.save(to: projectURL, snapshot: composition2.snapshot, page: editor2.page.id, library: library2)
        let savedAgain = try await ProjectStorage().read(from: projectURL)
        let restored = try await library2.bookmarkReader.restore(savedAgain.sources)
        #expect(restored.photos[moved] != nil)
        #expect(RenderBatch(snapshot: savedAgain.snapshot, assets: restored.photos).blockingIssue == nil)
    }

    @Test func relocatingFoldersMatchesRelativePathsAndPreservesMissingReferences() async throws {
        let work = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let oldRoot = work.appending(path: "old", directoryHint: .isDirectory)
        let newRoot = work.appending(path: "new", directoryHint: .isDirectory)
        let destination = newRoot.appending(path: "travel", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: destination, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        let oldPhoto = oldRoot.appending(path: "travel/same.png")
        let missing = oldRoot.appending(path: "other/same.png")
        let newPhoto = destination.appending(path: "same.png").standardizedFileURL
        try JPEGWriterTests.writeFixture(to: newPhoto)
        let references = [oldPhoto, missing].map { LibraryProjectSources.Reference(id: $0, grant: oldRoot) }
        let found = try await LibraryBookmarkReader().relocate(references, root: newRoot)
        #expect(found.originalIDs == [oldPhoto: newPhoto])
        #expect(found.photos[newPhoto]?.folder == newRoot)
    }

    @Test func folderBookmarkTracksAMovedSourceDirectory() async throws {
        let work = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let original = work.appending(path: "original", directoryHint: .isDirectory).standardizedFileURL
        let renamed = work.appending(path: "renamed", directoryHint: .isDirectory).standardizedFileURL
        try FileManager.default.createDirectory(at: original, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        let source = original.appending(path: "photo.png").standardizedFileURL
        try JPEGWriterTests.writeFixture(to: source)
        let bookmark = try #require(LibraryProjectSources.bookmark(for: original))
        let archive = LibraryProjectSources(
            grants: [.init(path: original, isFolder: true, bookmark: bookmark)],
            references: [.init(id: source, grant: original)], selectedFolder: original
        )
        try FileManager.default.moveItem(at: original, to: renamed)
        let restored = try await LibraryBookmarkReader().restore(archive)
        let newPhoto = renamed.appending(path: "photo.png").standardizedFileURL
        #expect(restored.originalIDs[source] == newPhoto)
        #expect(restored.photos[newPhoto] != nil)
        #expect(restored.selectedFolder?.standardizedFileURL == renamed)
    }

    @Test func incompatibleProjectDoesNotReplaceExistingFile() async throws {
        let file = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".flmproject")
        defer { try? FileManager.default.removeItem(at: file) }
        let storage = ProjectStorage()
        let original = ProjectFile(snapshot: CompositionSnapshot(), sources: .empty)
        try await storage.write(original, to: file)
        var invalid = original
        invalid.version += 1
        await #expect(throws: ProjectFileError.unsupportedVersion) { try await storage.write(invalid, to: file) }
        let loaded = try await storage.read(from: file)
        #expect(loaded.snapshot == original.snapshot)
    }

    @MainActor private func finishScan(_ library: AssetLibrary) async throws {
        let deadline = ContinuousClock.now.advanced(by: .seconds(3))
        while library.loadingFolder != nil && ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(10))
        }
        try #require(library.loadingFolder == nil)
    }
}
