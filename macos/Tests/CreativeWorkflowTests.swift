import CoreGraphics
import Foundation
import ImageIO
import Testing
@testable import CollageWorkspace

struct CreativeWorkflowTests {
    @Test func photoSamplingAndLocalPairingUseDecodedContent() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let files = ["anchor.png", "matching.png", "green.png"].map { folder.appending(path: $0) }
        try JPEGWriterTests.writeFixture(to: files[0])
        try FileManager.default.copyItem(at: files[0], to: files[1])
        let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        let green = try #require(CGContext(data: nil, width: 400, height: 300, bitsPerComponent: 8,
                                            bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue))
        green.setFillColor(red: 0.1, green: 0.65, blue: 0.12, alpha: 1)
        green.fill(CGRect(x: 0, y: 0, width: 400, height: 300))
        let png = try #require(CGImageDestinationCreateWithURL(files[2] as CFURL, "public.png" as CFString, 1, nil))
        CGImageDestinationAddImage(png, try #require(green.makeImage()), nil)
        try #require(CGImageDestinationFinalize(png))
        let assets = files.map { PhotoAsset(url: $0, folder: folder, version: nil, size: PixelSize(width: 400, height: 300)) }

        let colors = ColorAssist(images: PreviewImages())
        let picked = try #require(await colors.sample(assets[0], at: CGPoint(x: 0.06, y: 0.08)))
        #expect(picked.red > 0.9 && picked.green < 0.1 && picked.blue < 0.1)
        let single = try #require(await colors.mutedAverage(of: [assets[2]]))
        #expect(single.green > single.red + 0.08 && single.green > single.blue + 0.08)
        let chroma = max(single.red, max(single.green, single.blue)) - min(single.red, min(single.green, single.blue))
        #expect(chroma >= 0.08 && chroma < 0.30)
        #expect(await colors.mutedAverage(of: [assets[2], assets[2]]) == single)
        #expect(await colors.mutedAverage(of: []) == nil)
        #expect(await colors.tone(of: assets[2]) == .green)
        let match = try #require(await PhotoPairing(colors: colors).match(
            anchor: assets[0], candidates: Array(assets.prefix(2))
        ))
        #expect(match.photo.id == assets[1].id)
        #expect(!match.reason.isEmpty)
    }

    @Test func mutedBackgroundWeightsByPhotoAreaAndPreservesHueInsteadOfGrayingOut() throws {
        let warm = ColorAssist.syntheticProfile(red: 0.88, green: 0.45, blue: 0.22)
        let cool = ColorAssist.syntheticProfile(red: 0.20, green: 0.50, blue: 0.86)

        let warmDominant = try #require(ColorAssist.softBackground(from: [(warm, 300), (cool, 100)]))
        let coolDominant = try #require(ColorAssist.softBackground(from: [(warm, 100), (cool, 300)]))
        let scaled = try #require(ColorAssist.softBackground(from: [(warm, 3000), (cool, 1000)]))

        // Complementary photos weighted by area retain the dominant photo's hue instead of cancelling to gray.
        #expect(warmDominant.red > warmDominant.blue + 0.08)
        #expect(coolDominant.blue > coolDominant.red + 0.08)
        #expect(warmDominant == scaled)

        // Low-key night blue stays deep atmospheric tinted mat; daylight blue stays airy tinted paper.
        let nightBlue = ColorAssist.syntheticProfile(red: 0.06, green: 0.11, blue: 0.22)
        let nightMat = try #require(ColorAssist.softBackground(from: [(nightBlue, 500)]))
        #expect(nightMat.blue > nightMat.red + 0.04 && nightMat.blue < 0.35)
        #expect(coolDominant.blue > 0.78)

        // Monochrome photos stay neutral gallery mats (light paper vs deep charcoal).
        let brightMono = ColorAssist.syntheticProfile(red: 0.72, green: 0.72, blue: 0.72)
        let brightMat = try #require(ColorAssist.softBackground(from: [(brightMono, 500)]))
        #expect(brightMat.red > 0.85 && abs(brightMat.red - brightMat.blue) < 0.04)

        let darkMono = ColorAssist.syntheticProfile(red: 0.10, green: 0.10, blue: 0.10)
        let darkMat = try #require(ColorAssist.softBackground(from: [(darkMono, 500)]))
        #expect(darkMat.red > 0.12 && darkMat.red < 0.22 && abs(darkMat.red - darkMat.blue) < 0.02)

        // Generalizes cleanly to three weighted photos and zero-area fallback.
        let green = ColorAssist.syntheticProfile(red: 0.20, green: 0.68, blue: 0.25)
        let threePhotos = try #require(ColorAssist.softBackground(from: [(warm, 600), (cool, 200), (green, 200)]))
        #expect(threePhotos.red > threePhotos.blue + 0.08)
        let zeroFallback = try #require(ColorAssist.softBackground(from: [(warm, 0), (warm, 0)]))
        #expect(zeroFallback.red > zeroFallback.blue + 0.08)
    }

    @Test func smartPairingAvoidsTheQueueAndTheCurrentPairWhenAlternativesExist() throws {
        let folder = URL(fileURLWithPath: "/sample/")
        let photos = (1...4).map {
            PhotoAsset(url: folder.appending(path: "photo-\($0).jpg"), folder: folder,
                       version: nil, size: PixelSize(width: 4, height: 3))
        }
        let pool = SmartPairingPool(
            photos: photos, used: [photos[3].id: 1], locked: nil, hasLock: false,
            preferred: photos[3].id, current: [photos[0].id, photos[1].id]
        )
        let anchor = try #require(pool.chooseAnchor())
        #expect(anchor == photos[2])
        #expect(pool.partners(for: anchor) == Array(photos.prefix(2)))

        let fixed = SmartPairingPool(
            photos: photos, used: [photos[3].id: 1], locked: photos[0], hasLock: true,
            preferred: nil, current: [photos[0].id, photos[1].id]
        )
        #expect(fixed.chooseAnchor() == photos[0])
        #expect(fixed.partners(for: photos[0]) == [photos[2]])
        let blocked = SmartPairingPool(
            photos: photos, used: [photos[0].id: 1], locked: photos[0], hasLock: true,
            preferred: nil, current: []
        )
        #expect(!blocked.canPair && blocked.chooseAnchor() == nil)

        let scores: [(match: PhotoPairing.Match, score: Float)] = [
            (.init(photo: photos[0], reason: "测试"), 0.20),
            (.init(photo: photos[1], reason: "测试"), 0.21),
            (.init(photo: photos[2], reason: "测试"), 0.24),
            (.init(photo: photos[3], reason: "测试"), 0.9),
        ]
        #expect(PhotoPairing.closeMatches(scores).map(\.photo) == Array(photos.prefix(3)))
    }

    @MainActor @Test func movingFreePhotoSnapsAndKeepsOtherPositionsWhileAddingSlots() throws {
        let model = Composition()
        let draft = model.snapshot.draft
        #expect(model.setTemplate(.free, page: draft.id, undo: nil))
        let canvas = model.snapshot.canvas
        let first = try #require(model.snapshot.draft.placements(in: model.snapshot, assets: [:]).first)
        model.addSlot(page: draft.id, undo: nil)
        #expect(model.snapshot.draft.placements(in: model.snapshot, assets: [:]).first?.slot == first.slot)

        let frame = CGRect(x: 200, y: 200, width: 400, height: 300)
        let neighbor = CGRect(x: 700, y: 540, width: 300, height: 250)
        let result = SnapGuides.move(frame: frame, photo: frame, by: CGSize(width: 105, height: 34),
                                     in: CGRect(x: 0, y: 0, width: canvas.width, height: canvas.height),
                                     near: [neighbor], tolerance: 9)
        #expect(result.frame.maxX == neighbor.minX && result.vertical == neighbor.minX)
        #expect(result.frame.maxY == neighbor.minY && result.horizontal == neighbor.minY)
        let page = model.snapshot.draft
        model.position(FreePhotoFrame(rect: result.frame, canvas: canvas), page: page, slot: first.id, undo: nil)
        let placed = try #require(model.snapshot.draft.placements(in: model.snapshot, assets: [:]).first)
        #expect(abs(placed.slot.minX - result.frame.minX) < 0.0001)
    }

    @Test func paperProducesDifferentOutputPixelsWhilePreservingCanvasDimensions() throws {
        var state = CompositionSnapshot()
        state.canvas = PixelSize(width: 256, height: 256)
        let plain = try PageRasterizer.render(state.draft, state: state, assets: [:]).sdr
        state.material = .paper
        let paper = try PageRasterizer.render(state.draft, state: state, assets: [:]).sdr
        #expect(paper.width == plain.width && paper.height == plain.height)
        let plainBytes = try #require(plain.dataProvider?.data)
        let paperBytes = try #require(paper.dataProvider?.data)
        #expect((paperBytes as Data) != (plainBytes as Data))
    }
}
