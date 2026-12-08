import Foundation

struct ExportPage: Identifiable, Sendable {
    let number: Int
    let page: CollagePage

    var batchPrefix: String? = nil

    var id: Int { number }
    var fileName: String {
        let numberedName = String(format: "%02d.jpg", number)
        return batchPrefix.map { "\($0)-\(numberedName)" } ?? numberedName
    }
}

enum ExportProblem: LocalizedError {
    case fileExists(String)

    var errorDescription: String? {
        switch self {
        case .fileExists(let file): "目标目录已有 \(file)。"
        }
    }
}

enum JPEGDynamicRange: Sendable { case sdr, hdr }

/// Thread-safe page writer so ExportSession can rasterize and encode multiple pages concurrently
/// with bounded memory usage while preserving atomic per-file publishing.
final class JPEGWriter: Sendable {
    private let hdrEncoder = HDRJPEGEncoder()

    @discardableResult
    func write(
        _ item: ExportPage, using state: CompositionSnapshot, assets: [URL: PhotoAsset], to folder: URL
    ) async throws -> JPEGDynamicRange {
        try Task.checkCancellation()
        return try await Task.detached(priority: .userInitiated) { [hdrEncoder] in
            try Self.writeSynchronously(item, using: state, assets: assets, to: folder, hdrEncoder: hdrEncoder)
        }.value
    }

    private static func writeSynchronously(
        _ item: ExportPage,
        using state: CompositionSnapshot,
        assets: [URL: PhotoAsset],
        to folder: URL,
        hdrEncoder: HDRJPEGEncoder
    ) throws -> JPEGDynamicRange {
        try Task.checkCancellation()
        let accessing = folder.startAccessingSecurityScopedResource()
        defer { if accessing { folder.stopAccessingSecurityScopedResource() } }

        let target = folder.appending(path: item.fileName)
        if FileManager.default.fileExists(atPath: target.path) { throw ExportProblem.fileExists(item.fileName) }
        let temporary = folder.appending(path: ".\(UUID().uuidString).jpg")
        defer { try? FileManager.default.removeItem(at: temporary) }
        let range: JPEGDynamicRange = try autoreleasepool {
            let images = try PageRasterizer.render(item.page, state: state, assets: assets)
            try Task.checkCancellation()
            if let hdr = images.hdr {
                try hdrEncoder.write(sdr: images.sdr, hdr: hdr, to: temporary)
                return .hdr
            } else {
                try JPEGEncoder.write(images.sdr, to: temporary)
                return .sdr
            }
        }
        try Task.checkCancellation()
        try FileManager.default.moveItem(at: temporary, to: target)
        return range
    }
}
