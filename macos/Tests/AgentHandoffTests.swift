import CoreGraphics
import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
@testable import CollageWorkspace

struct AgentHandoffTests {
    @Test func packageHoldsEachCanvasPhotoOnceWithBriefAndManifest() throws {
        let work = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        let source = work.appending(path: "source")
        let parent = work.appending(path: "handoff")
        try FileManager.default.createDirectory(at: source, withIntermediateDirectories: true)
        try FileManager.default.createDirectory(at: parent, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }

        let small = source.appending(path: "海边 1.png")
        try JPEGWriterTests.writeFixture(to: small)
        let large = source.appending(path: "wide.png")
        try writeSolid(to: large, width: 3600, height: 2000)
        let assets = [
            PhotoAsset(url: large, folder: source, version: nil, size: PixelSize(width: 3600, height: 2000)),
            PhotoAsset(url: small, folder: source, version: nil, size: PixelSize(width: 400, height: 300)),
        ]
        let byID = Dictionary(uniqueKeysWithValues: assets.map { ($0.id, $0) })

        // Slot order wins, the repeated photo and the empty slot are dropped.
        let page = CollagePage(slots: [
            PhotoSlot(assetID: assets[0].id), PhotoSlot(), PhotoSlot(assetID: assets[1].id),
            PhotoSlot(assetID: assets[0].id),
        ])
        let photos = AgentHandoff.photos(on: page, assets: byID)
        #expect(photos.map(\.id) == [assets[0].id, assets[1].id])

        let date = Date(timeIntervalSince1970: 1_800_000_000)
        let folder = try AgentHandoff.write(
            photos: photos, canvas: PixelSize(width: 1080, height: 1440), preset: .xiaohongshu,
            into: parent, date: date
        )
        #expect(folder.lastPathComponent.hasPrefix("发了吗-交给AI-"))
        let again = try AgentHandoff.write(
            photos: photos, canvas: PixelSize(width: 1080, height: 1440), preset: .xiaohongshu,
            into: parent, date: date
        )
        #expect(again.lastPathComponent == folder.lastPathComponent + "-2")

        let manifest = try JSONDecoder().decode(
            AgentHandoff.Manifest.self, from: Data(contentsOf: folder.appending(path: "manifest.json"))
        )
        #expect(manifest.format == "falema-agent-handoff" && manifest.version == 1)
        #expect(manifest.skill == "photo-editing-desk")
        #expect(manifest.output == .init(width: 1080, height: 1440))
        #expect(manifest.outputFile == "output/scene-1080x1440.jpg")
        #expect(manifest.photos.map(\.order) == [1, 2])
        #expect(manifest.photos.map(\.originalName) == ["wide.png", "海边 1.png"])
        #expect(manifest.photos.map(\.file) == ["photos/01-wide.jpg", "photos/02-海边_1.jpg"])
        #expect(manifest.photos[0].width == 2400 && (1333...1334).contains(manifest.photos[0].height))
        #expect(manifest.photos[1].width == 400 && manifest.photos[1].height == 300)

        for photo in manifest.photos {
            let url = folder.appending(path: photo.file)
            let image = try #require(CGImageSourceCreateWithURL(url as CFURL, nil))
            #expect(CGImageSourceGetType(image) as String? == UTType.jpeg.identifier)
        }
        #expect(FileManager.default.fileExists(atPath: folder.appending(path: "output").path))

        let brief = try String(contentsOf: folder.appending(path: "brief.md"), encoding: .utf8)
        #expect(brief.contains("$photo-editing-desk"))
        #expect(brief.contains("1080 × 1440"))
        #expect(brief.contains("output/scene-1080x1440.jpg"))
        #expect(brief.contains("photos/02-海边_1.jpg"))

        #expect(throws: AgentHandoff.Failure.self) {
            try AgentHandoff.write(photos: [], canvas: PixelSize(width: 1080, height: 1440),
                                   preset: .xiaohongshu, into: parent)
        }
    }

    private func writeSolid(to url: URL, width: Int, height: Int) throws {
        let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let context = try #require(CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
            space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ))
        context.setFillColor(red: 0.3, green: 0.5, blue: 0.7, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        let destination = try #require(CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil))
        CGImageDestinationAddImage(destination, try #require(context.makeImage()), nil)
        #expect(CGImageDestinationFinalize(destination))
    }
}
