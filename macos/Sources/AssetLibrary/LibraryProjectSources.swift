import Foundation

/// Stores the original identities separately from file-system access grants.
struct LibraryProjectSources: Codable, Equatable, Sendable {
    struct Grant: Codable, Equatable, Sendable {
        let path: URL
        let isFolder: Bool
        let bookmark: Data?
    }

    struct Reference: Codable, Equatable, Sendable {
        let id: URL
        let grant: URL
    }

    struct LiveGrant: Sendable {
        let url: URL
        let isFolder: Bool
    }

    var grants: [Grant]
    var references: [Reference]
    var selectedFolder: URL?

    static let empty = Self(grants: [], references: [], selectedFolder: nil)

    static func bookmark(for url: URL) -> Data? {
        scoped(url) {
            try? url.bookmarkData(options: [.withSecurityScope, .securityScopeAllowOnlyReadAccess],
                                  includingResourceValuesForKeys: nil, relativeTo: nil)
        }
    }

    static func scoped<T>(_ url: URL, action: () throws -> T) rethrows -> T {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        return try action()
    }

    static func location(_ url: URL, under root: URL, movedTo destination: URL) -> URL? {
        let path = url.standardizedFileURL.pathComponents
        let prefix = root.standardizedFileURL.pathComponents
        guard path.starts(with: prefix) else { return nil }
        let components = path.dropFirst(prefix.count)
        guard components.allSatisfy({ $0 != "." && $0 != ".." }) else { return nil }
        return components.reduce(destination) { $0.appending(path: $1) }
    }
}

struct RestoredLibrary: Sendable {
    let folders: [URL]
    let photos: [URL: PhotoAsset]
    let originalIDs: [URL: URL]
    let selectedFolder: URL?
}
