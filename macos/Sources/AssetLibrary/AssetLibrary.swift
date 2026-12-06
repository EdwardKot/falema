import Foundation
import Observation

@MainActor @Observable
final class AssetLibrary {
    private(set) var folders: [URL] = []
    private(set) var selectedFolder: URL?
    private(set) var loadingFolder: URL?
    private(set) var error: String?
    private(set) var assets: [URL: PhotoAsset] = [:]
    private(set) var children: [URL: [URL]] = [:]
    private var accessRoots: [URL: URL] = [:]
    private var contents: [URL: [PhotoAsset]] = [:]
    @ObservationIgnored private var projectSources = LibraryProjectSources.empty
    @ObservationIgnored let bookmarkReader = LibraryBookmarkReader()
    @ObservationIgnored private let index = FolderIndex()
    @ObservationIgnored private var scan: Task<Void, Never>?
    @ObservationIgnored private var scanID: UUID?

    var visibleAssets: [PhotoAsset] { selectedFolder.flatMap { contents[$0] } ?? [] }
    func count(in folder: URL) -> Int { contents[folder]?.count ?? 0 }

    func select(_ folder: URL) {
        guard selectedFolder != folder, accessRoots[folder] != nil else { return }
        cancelScan()
        selectedFolder = folder
        if contents[folder] == nil { reload(folder) }
    }

    func open(_ folder: URL) {
        let id = folder.standardizedFileURL
        if !folders.contains(id) { folders.append(id) }
        accessRoots[id] = folder
        selectedFolder = id
        reload(id)
    }

    func refresh() {
        if let selectedFolder { reload(selectedFolder) }
    }

    func cancelScan() {
        if let loadingFolder { contents.removeValue(forKey: loadingFolder) }
        scan?.cancel()
        scan = nil
        scanID = nil
        loadingFolder = nil
        error = nil
    }

    func projectArchive(references ids: Set<URL>) async -> LibraryProjectSources {
        let references = ids.sorted { $0.path < $1.path }.map { id in
            if let asset = assets[id] {
                return LibraryProjectSources.Reference(id: id, grant: asset.folder.standardizedFileURL)
            }
            return projectSources.references.first { $0.id == id }
                ?? LibraryProjectSources.Reference(id: id, grant: id)
        }
        let savedGrants = projectSources.grants.filter { entry in
            references.contains { $0.grant == entry.path }
        }
        let grants = folders.compactMap { accessRoots[$0] }.map {
            LibraryProjectSources.LiveGrant(url: $0, isFolder: true)
        } + ids.compactMap { id in
            assets[id].map { LibraryProjectSources.LiveGrant(url: $0.folder, isFolder: $0.folder.standardizedFileURL != id) }
        }
        return await bookmarkReader.archive(
            live: grants, stored: savedGrants, references: references, selection: selectedFolder
        )
    }

    func install(_ restored: RestoredLibrary, archive: LibraryProjectSources) {
        cancelScan()
        projectSources = archive
        assets = restored.photos
        contents = [:]
        children = [:]
        folders = []
        accessRoots = [:]
        selectedFolder = nil
        for root in restored.folders {
            let id = root.standardizedFileURL
            if accessRoots[id] == nil { folders.append(id) }
            accessRoots[id] = root
        }
        let selection = restored.selectedFolder?.standardizedFileURL ?? folders.first
        if let selection, let root = folders.filter({
            LibraryProjectSources.location(selection, under: $0, movedTo: $0) != nil
        }).max(by: { $0.path.count < $1.path.count }), let grant = accessRoots[root] {
            var parent = root
            for component in selection.pathComponents.dropFirst(root.pathComponents.count) {
                let child = parent.appending(path: component, directoryHint: .isDirectory).standardizedFileURL
                children[parent, default: []].append(child)
                accessRoots[child] = grant
                parent = child
            }
            select(selection)
        }
    }

    func missingFolders(for ids: Set<URL>) -> [URL] {
        let grants = Set(projectSources.references.filter { ids.contains($0.id) }.map(\.grant))
        return projectSources.grants.filter { $0.isFolder && grants.contains($0.path) }.map(\.path)
            .sorted { $0.path < $1.path }
    }

    func resolveRelocatedFolder(_ newRoot: URL, replacing original: URL, missing: Set<URL>) async throws -> RestoredLibrary {
        let references = projectSources.references.filter { $0.grant == original && missing.contains($0.id) }
        return try await bookmarkReader.relocate(references, root: newRoot)
    }

    func addRelocated(_ asset: PhotoAsset) {
        assets[asset.id] = asset
    }

    private func reload(_ folder: URL) {
        guard let root = accessRoots[folder] else { return }
        cancelScan()
        let id = UUID()
        scanID = id
        loadingFolder = folder
        let previous = Set(assets.values.filter { $0.id.deletingLastPathComponent().standardizedFileURL == folder }.map(\.id))
        contents[folder] = []
        scan = Task { [weak self, index] in
            do {
                try await index.scan(folder, authorizedBy: root) { [weak self] children in
                    guard let self, scanID == id else { return }
                    self.children[folder] = children
                    for child in children where accessRoots[child] == nil { accessRoots[child] = root }
                } publish: { [weak self] batch in
                    guard let self, scanID == id else { return }
                    contents[folder, default: []].append(contentsOf: batch)
                    for asset in batch { assets[asset.id] = asset }
                }
                guard let self, scanID == id else { return }
                let current = Set(contents[folder, default: []].map(\.id))
                for removed in previous.subtracting(current) { assets.removeValue(forKey: removed) }
                loadingFolder = nil
                scan = nil
            } catch {
                guard let self, scanID == id else { return }
                loadingFolder = nil
                scan = nil
                self.error = "无法读取文件夹：\(error.localizedDescription)"
            }
        }
    }
}
