import Foundation

struct ProjectFile: Codable, Sendable {
    static let currentVersion = 1

    var version = Self.currentVersion
    let snapshot: CompositionSnapshot
    let sources: LibraryProjectSources
    var selectedPage: UUID? = nil

    func validate() throws {
        guard version == Self.currentVersion else { throw ProjectFileError.unsupportedVersion }
        let pages = [snapshot.draft] + snapshot.stagedPages
        let ids = snapshot.referencedAssets
        guard snapshot.canvas == snapshot.canvas.clamped,
              snapshot.preset == .custom || snapshot.canvas == snapshot.preset.canvas(width: snapshot.canvas.width),
              Set(pages.map(\.id)).count == pages.count,
              selectedPage.map({ id in pages.contains { $0.id == id } }) != false,
              pages.allSatisfy({ page in
                  page.slots.count >= page.template.initialCount && page.slots.count <= page.template.slotLimit
                      && Set(page.slots.map(\.id)).count == page.slots.count
                      && page.slots.allSatisfy { $0.freeFrame?.isValid != false }
              }),
              [snapshot.arrangement.topInset, snapshot.arrangement.bottomInset, snapshot.arrangement.gap]
                .allSatisfy({ (0...PageLayout.maxSpacing).contains($0) }),
              [snapshot.background.red, snapshot.background.green, snapshot.background.blue]
                .allSatisfy({ (0...1).contains($0) }),
              pages.allSatisfy({ $0.photoBackground?.isValid != false }),
              (0...1).contains(snapshot.textureStrength),
              ids.allSatisfy(\.isFileURL),
              Set(sources.grants.map(\.path)).count == sources.grants.count,
              sources.grants.allSatisfy({ $0.path.isFileURL && $0.path == $0.path.standardizedFileURL }),
              Set(sources.references.map(\.id)).count == sources.references.count,
              sources.references.allSatisfy({ ids.contains($0.id) && $0.grant.isFileURL &&
                  LibraryProjectSources.location($0.id, under: $0.grant, movedTo: $0.grant) != nil }),
              sources.selectedFolder?.isFileURL != false
        else { throw ProjectFileError.invalid }
    }
}

enum ProjectFileError: LocalizedError {
    case unsupportedVersion
    case invalid

    var errorDescription: String? {
        switch self {
        case .unsupportedVersion: "工程格式版本不受支持。"
        case .invalid: "工程文件中的参数或引用无效。"
        }
    }
}

actor ProjectStorage {
    func read(from url: URL) throws -> ProjectFile {
        try LibraryProjectSources.scoped(url) {
            let file = try JSONDecoder().decode(ProjectFile.self, from: Data(contentsOf: url))
            try file.validate()
            return file
        }
    }

    func write(_ file: ProjectFile, to url: URL) throws {
        try Task.checkCancellation()
        try file.validate()
        try LibraryProjectSources.scoped(url) {
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.sortedKeys]
            let data = try encoder.encode(file)
            try data.write(to: url, options: .atomic)
        }
    }
}
