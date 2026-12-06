import CoreImage
import Foundation
import ImageIO
import Testing
@testable import CollageWorkspace

struct HDRJPEGWriterTests {
    enum Scenario: CaseIterable {
        case twoHDR
        case mixed
        case disabled
        case onlySDR

        var outputHasGainMap: Bool { self == .mixed || self == .twoHDR }
        var topIsHDR: Bool { self != .onlySDR }
        var bottomIsHDR: Bool { self == .twoHDR }
    }

    @Test(arguments: Scenario.allCases)
    func exportsOnlyGenuineHDRAndPreservesTheSDRBase(_ scenario: Scenario) async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: folder) }

        let sRGB = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let linear = try #require(CGColorSpace(name: CGColorSpace.extendedLinearSRGB))
        let context = CIContext(options: [.workingColorSpace: linear, .cacheIntermediates: false])
        let top = try fixture(
            folder: folder, name: "source-top", highlight: scenario.topIsHDR ? 3.2 : nil,
            sRGB: sRGB, linear: linear, context: context
        )
        let bottom = try fixture(
            folder: folder, name: "source-bottom", highlight: scenario.bottomIsHDR ? 2.4 : nil,
            sRGB: sRGB, linear: linear, context: context
        )

        let preview = try #require(ImageDecoder.decode(top, maxPixels: 240))
        let baseOnly = try #require(ImageDecoder.decodeForExport(top, maxPixels: 240, preservesHDR: false))
        let preserved = try #require(ImageDecoder.decodeForExport(top, maxPixels: 240, preservesHDR: true))
        #expect(preview.contentHeadroom == 1)
        #expect(baseOnly.hdr == nil)
        #expect(((preserved.hdr?.contentHeadroom ?? 1) > 1) == scenario.topIsHDR)
        let previewCenter = CGPoint(x: 120, y: 90)
        for image in [preview, baseOnly.sdr, preserved.sdr] {
            #expect(abs(sample(CIImage(cgImage: image), at: previewCenter, context: context, linear: linear) - 0.8) < 0.03)
        }

        var state = CompositionSnapshot()
        #expect(state.preservesHDR)
        state.preservesHDR = scenario != .disabled
        state.canvas = PixelSize(width: 192, height: 256)
        let page = CollagePage(slots: [PhotoSlot(assetID: top.id), PhotoSlot(assetID: bottom.id)])
        let item = ExportPage(number: 1, page: page)
        let mode = try await JPEGWriter().write(item, using: state, assets: [top.id: top, bottom.id: bottom], to: folder)
        #expect(mode == (scenario.outputHasGainMap ? .hdr : .sdr))

        let bytes = try Data(contentsOf: folder.appending(path: item.fileName))
        let source = try #require(CGImageSourceCreateWithData(bytes as CFData, nil))
        let gainMap = CGImageSourceCopyAuxiliaryDataInfoAtIndex(source, 0, kCGImageAuxiliaryDataTypeISOGainMap)
        #expect((gainMap != nil) == scenario.outputHasGainMap)
        let base = try #require(CIImage(data: bytes))
        let recovered = try #require(CIImage(data: bytes, options: [.expandToHDR: true]))
        #expect(base.extent == CGRect(x: 0, y: 0, width: 192, height: 256))

        let upper = CGPoint(x: 96, y: 192)
        let lower = CGPoint(x: 96, y: 64)
        let margin = CGPoint(x: 4, y: 192)
        #expect(abs(sample(base, at: upper, context: context, linear: linear) - 0.8) < 0.08)
        #expect(abs(sample(base, at: lower, context: context, linear: linear) - 0.8) < 0.08)
        #expect(abs(sample(recovered, at: upper, context: context, linear: linear)
                    - (scenario.outputHasGainMap ? 3.2 : 0.8)) < 0.14)
        #expect(abs(sample(recovered, at: lower, context: context, linear: linear)
                    - (scenario.bottomIsHDR ? 2.4 : 0.8)) < 0.14)
        #expect(abs(sample(recovered, at: margin, context: context, linear: linear)
                    - sample(base, at: margin, context: context, linear: linear)) < 0.04)
    }

    @Test func freeLayoutPreservesSDROcclusionInHDR() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: folder) }
        let sRGB = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let linear = try #require(CGColorSpace(name: CGColorSpace.extendedLinearSRGB))
        let context = CIContext(options: [.workingColorSpace: linear, .cacheIntermediates: false])
        let hdr = try fixture(folder: folder, name: "hdr", highlight: 3.2, sRGB: sRGB, linear: linear, context: context)
        let sdr = try fixture(folder: folder, name: "sdr", highlight: nil, sRGB: sRGB, linear: linear, context: context)
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 256, height: 256)
        state.material = .paper
        let first = FreePhotoFrame(rect: CGRect(x: 0, y: 0, width: 192, height: 144), canvas: state.canvas)
        let second = FreePhotoFrame(rect: CGRect(x: 80, y: 4, width: 96, height: 72), canvas: state.canvas)
        let page = CollagePage(slots: [PhotoSlot(assetID: hdr.id, freeFrame: first),
                                       PhotoSlot(assetID: sdr.id, freeFrame: second)], template: .free)
        let item = ExportPage(number: 1, page: page)
        let mode = try await JPEGWriter().write(item, using: state, assets: [hdr.id: hdr, sdr.id: sdr], to: folder)
        #expect(mode == .hdr)
        let bytes = try Data(contentsOf: folder.appending(path: item.fileName))
        let recovered = try #require(CIImage(data: bytes, options: [.expandToHDR: true]))
        let unoccluded = CGPoint(x: 70, y: 256 - 65)
        let occluded = CGPoint(x: 125, y: 256 - 40)
        #expect(abs(sample(recovered, at: unoccluded, context: context, linear: linear) - 3.2) < 0.18)
        #expect(abs(sample(recovered, at: occluded, context: context, linear: linear) - 0.8) < 0.15)
    }

    @Test func hdrCanvasPaperStrengthScalesTheBackgroundTexture() throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: folder) }
        let sRGB = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let linear = try #require(CGColorSpace(name: CGColorSpace.extendedLinearSRGB))
        let context = CIContext(options: [.workingColorSpace: linear, .cacheIntermediates: false])
        let source = try fixture(folder: folder, name: "hdr", highlight: 3.2, sRGB: sRGB, linear: linear, context: context)
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 256, height: 256)
        state.material = .laid
        let photo = FreePhotoFrame(rect: CGRect(x: 0, y: 0, width: 128, height: 96), canvas: state.canvas)
        let page = CollagePage(slots: [PhotoSlot(assetID: source.id, freeFrame: photo)], template: .free)
        let points = stride(from: 8, to: 64, by: 4).map { CGPoint(x: 8, y: $0) }
        func margin(at strength: Double) throws -> [Float] {
            state.paperStrength = strength
            let hdr = try #require(PageRasterizer.render(page, state: state, assets: [source.id: source]).hdr)
            return points.map { sample(hdr, at: $0, context: context, linear: linear) }
        }
        let plain = try margin(at: 0)
        let half = try margin(at: 0.5)
        let full = try margin(at: 1)
        let fullDifference = zip(full, plain).reduce(Float.zero) { $0 + abs($1.0 - $1.1) }
        let halfDifference = zip(half, plain).reduce(Float.zero) { $0 + abs($1.0 - $1.1) }
        #expect(fullDifference > 0.01)
        #expect(halfDifference > 0 && abs(halfDifference / fullDifference - 0.5) < 0.03)
    }

    private func fixture(
        folder: URL, name: String, highlight: CGFloat?,
        sRGB: CGColorSpace, linear: CGColorSpace, context: CIContext
    ) throws -> PhotoAsset {
        let size = PixelSize(width: 240, height: 180)
        let extent = CGRect(x: 0, y: 0, width: size.width, height: size.height)
        let middle = CGRect(x: 60, y: 30, width: 120, height: 120)
        let gray = try patch(value: 0.18, in: extent, linear: linear)
        let sdr = try patch(value: 0.8, in: middle, linear: linear).composited(over: gray)
        let options: [CIImageRepresentationOption: Any]
        if let highlight {
            let hdr = try patch(value: highlight, in: middle, linear: linear)
                .composited(over: gray)
                .settingContentHeadroom(Float(highlight))
            options = [.hdrImage: hdr]
        } else {
            options = [:]
        }
        let file = folder.appending(path: "\(name).jpg")
        let data = try #require(context.jpegRepresentation(of: sdr, colorSpace: sRGB, options: options))
        try data.write(to: file)
        return PhotoAsset(url: file, folder: folder, version: nil, size: size)
    }

    private func patch(value: CGFloat, in rect: CGRect, linear: CGColorSpace) throws -> CIImage {
        let color = try #require(CIColor(red: value, green: value, blue: value, colorSpace: linear))
        return CIImage(color: color).cropped(to: rect)
    }

    private func sample(_ image: CIImage, at point: CGPoint, context: CIContext, linear: CGColorSpace) -> Float {
        var pixel = [Float](repeating: 0, count: 4)
        pixel.withUnsafeMutableBytes { buffer in
            if let address = buffer.baseAddress {
                context.render(
                    image, toBitmap: address, rowBytes: 16,
                    bounds: CGRect(origin: point, size: CGSize(width: 1, height: 1)),
                    format: .RGBAf, colorSpace: linear
                )
            }
        }
        return pixel[0]
    }
}
