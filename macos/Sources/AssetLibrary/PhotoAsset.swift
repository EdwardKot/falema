import Foundation

struct PhotoAsset: Identifiable, Hashable, Sendable {
    let url: URL
    let folder: URL
    let version: Date?
    let size: PixelSize

    var id: URL { url.standardizedFileURL }
    var name: String { url.lastPathComponent }

    /// Keep a security-scoped source available for the duration of a read.
    func withReadAccess<Value>(_ read: (URL) throws -> Value) rethrows -> Value {
        let accessing = folder.startAccessingSecurityScopedResource()
        defer { if accessing { folder.stopAccessingSecurityScopedResource() } }
        return try read(url)
    }
}
