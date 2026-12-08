import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// 「交给 AI」: packages the current canvas into a folder an AI agent (Claude / Codex) can turn into
/// a realistic print-on-desk scene with the `photo-editing-desk` (照片选片台) skill.
///
/// The app never calls a model. It writes `photos/` (oriented sRGB JPEGs, since the skill's
/// `sharp` renderer cannot read HEIC in its prebuilt form), `brief.md` for the agent and a
/// machine-readable `manifest.json`, then leaves the rest to the agent.
enum AgentHandoff {
    static let skill = "photo-editing-desk"
    static let skillTitle = "照片选片台"
    /// Long edge of each handed-off photo: well above the skill's 1152 px working size, far below originals.
    static let maxLongEdge = 2400

    struct Manifest: Codable, Equatable, Sendable {
        struct Size: Codable, Equatable, Sendable {
            let width: Int
            let height: Int
        }

        struct Photo: Codable, Equatable, Sendable {
            let order: Int
            let file: String
            let originalName: String
            let width: Int
            let height: Int
        }

        var format = "falema-agent-handoff"
        var version = 1
        let skill: String
        let createdAt: String
        let preset: String
        let output: Size
        let outputFile: String
        let photos: [Photo]
    }

    enum Failure: LocalizedError {
        case noPhotos
        case unreadable(String)
        case write(String)

        var errorDescription: String? {
            switch self {
            case .noPhotos: "画布上还没有照片"
            case let .unreadable(name): "无法读取照片「\(name)」"
            case let .write(name): "无法写入「\(name)」"
            }
        }
    }

    /// Each distinct photo once, in slot order (the skill avoids showing one original twice).
    static func photos(on page: CollagePage, assets: [URL: PhotoAsset]) -> [PhotoAsset] {
        var seen = Set<URL>()
        return page.slots.compactMap(\.assetID).compactMap { id in
            guard seen.insert(id).inserted else { return nil }
            return assets[id]
        }
    }

    static func folderName(for date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMdd-HHmmss"
        return "发了吗-交给AI-\(formatter.string(from: date))"
    }

    /// Writes the package inside `parent` and returns the new folder. Call off the main thread.
    static func write(
        photos: [PhotoAsset], canvas: PixelSize, preset: PublicationPreset, into parent: URL, date: Date = Date()
    ) throws -> URL {
        guard !photos.isEmpty else { throw Failure.noPhotos }
        let accessing = parent.startAccessingSecurityScopedResource()
        defer { if accessing { parent.stopAccessingSecurityScopedResource() } }

        let fileManager = FileManager.default
        var folder = parent.appending(path: folderName(for: date), directoryHint: .isDirectory)
        var suffix = 2
        while fileManager.fileExists(atPath: folder.path) {
            folder = parent.appending(path: "\(folderName(for: date))-\(suffix)", directoryHint: .isDirectory)
            suffix += 1
        }
        let photosFolder = folder.appending(path: "photos", directoryHint: .isDirectory)
        do {
            try fileManager.createDirectory(at: photosFolder, withIntermediateDirectories: true)
            try fileManager.createDirectory(at: folder.appending(path: "output", directoryHint: .isDirectory),
                                            withIntermediateDirectories: true)
        } catch {
            throw Failure.write(folder.lastPathComponent)
        }

        var entries: [Manifest.Photo] = []
        do {
            for (index, asset) in photos.enumerated() {
                try Task.checkCancellation()
                let originalName = asset.url.lastPathComponent
                guard let decoded = ImageDecoder.decode(asset, maxPixels: maxLongEdge),
                      let image = sRGB(decoded) else { throw Failure.unreadable(originalName) }
                let stem = asset.url.deletingPathExtension().lastPathComponent
                let file = String(format: "%02d-", index + 1) + safeName(stem) + ".jpg"
                try writeJPEG(image, to: photosFolder.appending(path: file))
                entries.append(.init(order: index + 1, file: "photos/\(file)", originalName: originalName,
                                     width: image.width, height: image.height))
            }

            let clamped = canvas.clamped
            let manifest = Manifest(
                skill: skill,
                createdAt: ISO8601DateFormatter().string(from: date),
                preset: preset.title,
                output: .init(width: clamped.width, height: clamped.height),
                outputFile: "output/scene-\(clamped.width)x\(clamped.height).jpg",
                photos: entries
            )
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
            try encoder.encode(manifest).write(to: folder.appending(path: "manifest.json"), options: .atomic)
            try Data(brief(for: manifest).utf8).write(to: folder.appending(path: "brief.md"), options: .atomic)
        } catch {
            try? fileManager.removeItem(at: folder)
            throw error
        }
        return folder
    }

    static func brief(for manifest: Manifest) -> String {
        let size = "\(manifest.output.width) × \(manifest.output.height)"
        let list = manifest.photos.map { "\($0.order). `\($0.file)`（原文件 \($0.originalName)）" }
            .joined(separator: "\n")
        return """
        # 交给 AI：\(skillTitle)

        请用 `$\(skill)`（\(skillTitle)）skill，把 `photos/` 里的 \(manifest.photos.count) 张照片做成一张真实的选片台 / 相纸散落场景。

        ## 要求

        - 只输出一张 \(size) 的 JPEG（\(manifest.preset)），保存为 `\(manifest.outputFile)`。
        - 只使用这些原片：不要让生图模型重画、替换或增删照片内容，每张原片最多出现一次。
        - 顺序代表重要程度：第 1 张尽量完整可见，靠后的可以部分遮挡。
        - 按 skill 的流程：先生成带洋红占位的场景底片，再用 skill 自带脚本把原片合成进去；在手机尺寸和全尺寸各检查一遍。
        - 完成后简短说明：哪些照片完整可见，哪些被有意遮挡。

        ## 照片（按重要程度）

        \(list)

        机器可读的同一份信息见 `manifest.json`。本文件夹由「发了吗」生成，App 不调用任何模型。

        """
    }

    private static func safeName(_ stem: String) -> String {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_"))
        let cleaned = String(stem.unicodeScalars.map { allowed.contains($0) ? Character($0) : "_" })
        return cleaned.isEmpty ? "photo" : String(cleaned.prefix(60))
    }

    private static func sRGB(_ image: CGImage) -> CGImage? {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                data: nil, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: 0,
                space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
              ) else { return nil }
        context.setFillColor(red: 1, green: 1, blue: 1, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: image.width, height: image.height))
        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        return context.makeImage()
    }

    private static func writeJPEG(_ image: CGImage, to url: URL) throws {
        guard let destination = CGImageDestinationCreateWithURL(url as CFURL, UTType.jpeg.identifier as CFString, 1, nil)
        else { throw Failure.write(url.lastPathComponent) }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.92] as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { throw Failure.write(url.lastPathComponent) }
    }
}
