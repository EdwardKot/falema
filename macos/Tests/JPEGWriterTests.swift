import AppKit
import CoreGraphics
import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
@testable import CollageWorkspace

struct JPEGWriterTests {
    @Test func exportsNineNumberedJPEGsWithoutCroppingAndKeepsExistingFiles() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: directory) }

        let url = directory.appending(path: "source.png")
        try Self.writeFixture(to: url)
        let size = try #require(ImageDecoder.displaySize(at: url))
        let asset = PhotoAsset(url: url, folder: directory, version: nil, size: size)
        let assets = [asset.id: asset]
        var state = CompositionSnapshot(preset: .moments)
        state.stagedPages = (1...9).map { _ in
            CollagePage(slots: [PhotoSlot(assetID: asset.id), PhotoSlot(assetID: asset.id)])
        }

        let writer = JPEGWriter()
        for (index, page) in state.stagedPages.enumerated() {
            try await writer.write(ExportPage(number: index + 1, page: page), using: state, assets: assets, to: directory)
        }

        let files = try FileManager.default.contentsOfDirectory(atPath: directory.path)
        #expect(files.filter { $0.hasSuffix(".jpg") }.sorted() == (1...9).map { String(format: "%02d.jpg", $0) })
        let first = directory.appending(path: "01.jpg")
        let original = try Data(contentsOf: first)
        #expect(original.range(of: Data("ICC_PROFILE\0".utf8)) != nil)
        #expect(samplingFactors(in: original) == [0x11, 0x11, 0x11])
        let bitmap = try #require(NSBitmapImageRep(data: original))
        #expect(bitmap.pixelsWide == 1920 && bitmap.pixelsHigh == 1920)
        // Sample inside each corner, past JPEG edge ringing. The two axes catch flips as well as cropping.
        for row in [40, 980] {
            let topLeft = try #require(bitmap.colorAt(x: 370, y: row + 10)?.usingColorSpace(.sRGB))
            let topRight = try #require(bitmap.colorAt(x: 1550, y: row + 10)?.usingColorSpace(.sRGB))
            let bottomLeft = try #require(bitmap.colorAt(x: 370, y: row + 890)?.usingColorSpace(.sRGB))
            let bottomRight = try #require(bitmap.colorAt(x: 1550, y: row + 890)?.usingColorSpace(.sRGB))
            #expect(topLeft.redComponent > 0.8 && topLeft.greenComponent < 0.2)
            #expect(topRight.greenComponent > 0.8 && topRight.blueComponent < 0.2)
            #expect(bottomLeft.blueComponent > 0.8 && bottomLeft.redComponent < 0.2)
            #expect(bottomRight.redComponent > 0.8 && bottomRight.greenComponent > 0.8)
        }
        await #expect(throws: ExportProblem.self) {
            try await writer.write(ExportPage(number: 1, page: state.stagedPages[0]), using: state, assets: assets, to: directory)
        }
        #expect(try Data(contentsOf: first) == original)
    }

    private func samplingFactors(in data: Data) -> [UInt8]? {
        let bytes = [UInt8](data)
        guard bytes.starts(with: [0xff, 0xd8]) else { return nil }
        var offset = 2
        while offset + 4 <= bytes.count, bytes[offset] == 0xff {
            let marker = bytes[offset + 1]
            let length = Int(bytes[offset + 2]) * 256 + Int(bytes[offset + 3])
            let end = offset + 2 + length
            guard length >= 2, end <= bytes.count, marker != 0xda else { return nil }
            if marker == 0xc0 || marker == 0xc2 {
                guard offset + 10 <= end else { return nil }
                let components = Int(bytes[offset + 9])
                guard offset + 10 + components * 3 <= end else { return nil }
                return (0..<components).map { bytes[offset + 11 + $0 * 3] }
            }
            offset = end
        }
        return nil
    }

    static func writeFixture(to url: URL) throws {
        let colorSpace = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let context = try #require(CGContext(
            data: nil, width: 400, height: 300, bitsPerComponent: 8,
            bytesPerRow: 0, space: colorSpace, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ))
        let corners: [(CGRect, CGFloat, CGFloat, CGFloat)] = [
            (CGRect(x: 0, y: 240, width: 60, height: 60), 1, 0, 0),
            (CGRect(x: 340, y: 240, width: 60, height: 60), 0, 1, 0),
            (CGRect(x: 0, y: 0, width: 60, height: 60), 0, 0, 1),
            (CGRect(x: 340, y: 0, width: 60, height: 60), 1, 1, 0),
        ]
        for (rect, r, g, b) in corners {
            context.setFillColor(red: r, green: g, blue: b, alpha: 1)
            context.fill(rect)
        }
        let image = try #require(context.makeImage())
        let destination = try #require(CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil))
        CGImageDestinationAddImage(destination, image, nil)
        #expect(CGImageDestinationFinalize(destination))
    }
}
