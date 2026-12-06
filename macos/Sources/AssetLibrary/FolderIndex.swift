import Foundation
import UniformTypeIdentifiers

actor FolderIndex {
    func scan(
        _ folder: URL, authorizedBy root: URL,
        children: @MainActor ([URL]) -> Void,
        publish: @MainActor ([PhotoAsset]) -> Void
    ) async throws {
        try Task.checkCancellation()
        let accessing = root.startAccessingSecurityScopedResource()
        defer { if accessing { root.stopAccessingSecurityScopedResource() } }
        let keys: Set<URLResourceKey> = [
            .isDirectoryKey, .isPackageKey, .isRegularFileKey, .isSymbolicLinkKey,
            .contentTypeKey, .contentModificationDateKey,
        ]
        let urls = try FileManager.default.contentsOfDirectory(
            at: folder, includingPropertiesForKeys: Array(keys), options: [.skipsHiddenFiles]
        ).sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
        let entries = urls.compactMap { url -> (URL, URLResourceValues)? in
            guard let values = try? url.resourceValues(forKeys: keys), values.isSymbolicLink != true
            else { return nil }
            return (url, values)
        }
        try Task.checkCancellation()
        await children(entries.compactMap { url, values in
            values.isDirectory == true && values.isPackage != true ? url.standardizedFileURL : nil
        })
        var batch: [PhotoAsset] = []
        for (url, values) in entries {
            try Task.checkCancellation()
            guard values.isRegularFile == true,
                  values.contentType?.conforms(to: .image) == true,
                  let size = ImageDecoder.displaySize(at: url) else { continue }
            batch.append(PhotoAsset(url: url, folder: root, version: values.contentModificationDate, size: size))
            if batch.count == 24 {
                await publish(batch)
                batch.removeAll(keepingCapacity: true)
            }
        }
        try Task.checkCancellation()
        if !batch.isEmpty { await publish(batch) }
    }
}
