import Foundation

actor LibraryBookmarkReader {
    func archive(
        live grants: [LibraryProjectSources.LiveGrant], stored: [LibraryProjectSources.Grant],
        references: [LibraryProjectSources.Reference], selection: URL?
    ) -> LibraryProjectSources {
        var bookmarks = stored
        var refreshed: Set<URL> = []
        for grant in grants {
            guard !Task.isCancelled else { break }
            let id = grant.url.standardizedFileURL
            guard refreshed.insert(id).inserted else { continue }
            let previous = bookmarks.first { $0.path == id }
            bookmarks.removeAll { $0.path == id }
            bookmarks.append(.init(path: id, isFolder: grant.isFolder,
                                   bookmark: LibraryProjectSources.bookmark(for: grant.url) ?? previous?.bookmark))
        }
        return LibraryProjectSources(grants: bookmarks, references: references, selectedFolder: selection)
    }

    func restore(_ archive: LibraryProjectSources) throws -> RestoredLibrary {
        var roots: [URL: URL] = [:]
        var folders: [URL] = []
        for grant in archive.grants {
            try Task.checkCancellation()
            var stale = false
            let resolved = grant.bookmark.flatMap {
                try? URL(resolvingBookmarkData: $0, options: [.withSecurityScope, .withoutUI, .withoutMounting],
                         relativeTo: nil, bookmarkDataIsStale: &stale)
            } ?? grant.path
            let exists = LibraryProjectSources.scoped(resolved) {
                let values = try? resolved.resourceValues(forKeys: [.isDirectoryKey, .isRegularFileKey])
                return grant.isFolder ? values?.isDirectory == true : values?.isRegularFile == true
            }
            guard exists else { continue }
            roots[grant.path] = resolved
            if grant.isFolder { folders.append(resolved) }
        }

        var photos: [URL: PhotoAsset] = [:]
        var originalIDs: [URL: URL] = [:]
        for reference in archive.references {
            try Task.checkCancellation()
            guard let root = roots[reference.grant],
                  let url = LibraryProjectSources.location(reference.id, under: reference.grant, movedTo: root),
                  let asset = Self.readPhoto(url, authorizedBy: root) else { continue }
            photos[asset.id] = asset
            originalIDs[reference.id] = asset.id
        }

        let selected = archive.selectedFolder.flatMap { old in
            archive.grants.filter(\.isFolder).sorted { $0.path.path.count > $1.path.path.count }.lazy.compactMap {
                guard let root = roots[$0.path] else { return nil as URL? }
                return LibraryProjectSources.location(old, under: $0.path, movedTo: root)
            }.first { url in
                folders.contains { root in
                    LibraryProjectSources.location(url, under: root, movedTo: root) != nil
                        && LibraryProjectSources.scoped(root) { (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true }
                }
            }
        }
        return RestoredLibrary(folders: folders, photos: photos, originalIDs: originalIDs, selectedFolder: selected)
    }

    func relocate(_ references: [LibraryProjectSources.Reference], root: URL) throws -> RestoredLibrary {
        var photos: [URL: PhotoAsset] = [:]
        var originalIDs: [URL: URL] = [:]
        for reference in references {
            try Task.checkCancellation()
            guard let url = LibraryProjectSources.location(reference.id, under: reference.grant, movedTo: root),
                  let asset = Self.readPhoto(url, authorizedBy: root) else { continue }
            photos[asset.id] = asset
            originalIDs[reference.id] = asset.id
        }
        return RestoredLibrary(folders: [root], photos: photos, originalIDs: originalIDs, selectedFolder: root)
    }

    func readPhoto(_ url: URL) -> PhotoAsset? { Self.readPhoto(url, authorizedBy: url) }

    private static func readPhoto(_ url: URL, authorizedBy root: URL) -> PhotoAsset? {
        LibraryProjectSources.scoped(root) {
            let resolvedRoot = root.resolvingSymlinksInPath()
            let resolvedFile = url.resolvingSymlinksInPath()
            guard LibraryProjectSources.location(resolvedFile, under: resolvedRoot, movedTo: resolvedRoot) != nil
            else { return nil }
            let resource = try? url.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .contentModificationDateKey])
            guard resource?.isRegularFile == true, resource?.isSymbolicLink != true,
                  let size = ImageDecoder.displaySize(at: url) else { return nil }
            return PhotoAsset(url: url, folder: root, version: resource?.contentModificationDate, size: size)
        }
    }
}
