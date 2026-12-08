import Foundation
import Observation

@MainActor @Observable
final class ProjectSession {
    private(set) var fileURL: URL?
    private(set) var busy = false
    var error: String?
    var incomingURL: URL?
    private var saved: CompositionSnapshot?
    private var savedFolders: [URL] = []
    private let storage = ProjectStorage()

    func isDirty(_ snapshot: CompositionSnapshot, folders: [URL]) -> Bool {
        if let saved { return snapshot != saved || folders != savedFolders }
        return !snapshot.referencedAssets.isEmpty || !snapshot.stagedPages.isEmpty
            || snapshot.canvas != PublicationPreset.xiaohongshu.canvas || !folders.isEmpty
            || snapshot.background != .paper || snapshot.material != .plain || snapshot.textureStrength != 1 || !snapshot.preservesHDR
            || snapshot.preset != .xiaohongshu || snapshot.arrangement != PublicationPreset.xiaohongshu.arrangement
            || snapshot.draft.template != .stacked || snapshot.draft.slots.count != 2
    }

    func save(to destination: URL, snapshot: CompositionSnapshot, page: UUID? = nil, library: AssetLibrary) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        let folders = library.folders
        do {
            let sources = await library.projectArchive(references: snapshot.referencedAssets)
            try await storage.write(ProjectFile(snapshot: snapshot, sources: sources, selectedPage: page), to: destination)
            saved = snapshot
            savedFolders = folders
            fileURL = destination
        } catch is CancellationError {
            return
        } catch {
            self.error = "无法保存工程：\(error.localizedDescription)"
        }
    }

    func open(
        _ source: URL, composition: Composition, library: AssetLibrary, editing: WorkspaceEditing, undo: UndoManager?
    ) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let project = try await storage.read(from: source)
            let restored = try await library.bookmarkReader.restore(project.sources)
            try Task.checkCancellation()
            var snapshot = project.snapshot
            snapshot.replaceAssetReferences(restored.originalIDs)
            snapshot.migrateLegacyBackdrop()
            library.install(restored, archive: project.sources)
            composition.installProject(snapshot, undo: undo)
            editing.choosePage(project.selectedPage)
            saved = snapshot
            savedFolders = library.folders
            fileURL = source
        } catch is CancellationError {
            return
        } catch {
            self.error = "无法打开工程：\(error.localizedDescription)"
        }
    }
}
