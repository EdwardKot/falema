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
        // Background pre-analysis caches every photo, so the click compares cached results only.
        let pairing = PhotoPairing()
        #expect(await pairing.plan(anchor: assets[0], candidates: assets).fresh.count == 2)
        #expect(await pairing.prewarm(assets) == 3)
        let warmed = await pairing.plan(anchor: assets[0], candidates: assets)
        #expect(warmed.cached.count == 2 && warmed.fresh.isEmpty)
        let match = try #require(await pairing.match(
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

        // A lone unpinned photo on the page is the anchor (it gets a partner instead of being replaced),
        // even when a stale library selection points elsewhere.
        let lone = SmartPairingPool(
            photos: photos, used: [:], locked: nil, hasLock: false,
            preferred: photos[3].id, current: [photos[1].id], sole: photos[1]
        )
        #expect(lone.chooseAnchor() == photos[1])
        #expect(!lone.partners(for: photos[1]).contains(photos[1]))

        // Near-duplicates (burst frames) rank behind every genuine pair, whatever their semantic bonus.
        let burst = PhotoPairing.score(distance: 0.32, bonus: 0.295)
        let sameScene = PhotoPairing.score(distance: 0.55, bonus: 0.09)
        let unrelated = PhotoPairing.score(distance: 1.1, bonus: 0)
        #expect(sameScene < unrelated && unrelated < burst)

        // Every cached photo is compared each click; only uncached ones are batched (no fixed 36-photo sample).
        let folderPhotos = (1...300).map {
            PhotoAsset(url: folder.appending(path: "big-\($0).jpg"), folder: folder,
                       version: nil, size: PixelSize(width: 4, height: 3))
        }
        let cachedIDs = Set(folderPhotos.prefix(150).map(\.id))
        let plan = PhotoPairing.plan(candidates: folderPhotos, excluding: folderPhotos[0]) { cachedIDs.contains($0.id) }
        #expect(plan.cached.count == 149)
        #expect(plan.fresh.count == PhotoPairing.freshAnalysisLimit)
        #expect(plan.deferred == 150 - PhotoPairing.freshAnalysisLimit)
        #expect(plan.total == 149 + PhotoPairing.freshAnalysisLimit)
        #expect(!plan.cached.contains(folderPhotos[0]) && !plan.fresh.contains(folderPhotos[0]))
        let small = PhotoPairing.plan(candidates: Array(folderPhotos.prefix(58)), excluding: folderPhotos[0]) { _ in false }
        #expect(small.total == 57 && small.deferred == 0)

        let scores: [(match: PhotoPairing.Match, score: Float)] = [
            (.init(photo: photos[0], relationship: nil), 0.20),
            (.init(photo: photos[1], relationship: nil), 0.21),
            (.init(photo: photos[2], relationship: nil), 0.24),
            (.init(photo: photos[3], relationship: nil), 0.9),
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

    @MainActor @Test func toneOnToneMatFollowsTheGradeAndStaysTextureFree() throws {
        func hueDistance(_ a: BackgroundColor, _ b: BackgroundColor) -> Double {
            let raw = abs(OKLab(a).hueDegrees - OKLab(b).hueDegrees)
            return min(raw, 360 - raw)
        }

        // 1. Everyday photo → light mat above its highlights; second click (flipped) → dark mat.
        //    A night photo defaults to a dark mat close to its own shadows, not a lit brown frame.
        let brightWarm = ColorAssist.syntheticProfile(red: 0.92, green: 0.56, blue: 0.24)
        let darkNight = ColorAssist.syntheticProfile(red: 0.08, green: 0.14, blue: 0.28)
        let lightResult = try #require(ColorAssist.adaptiveBackdrop(from: [(brightWarm, 400)]))
        let deepResult = try #require(ColorAssist.adaptiveBackdrop(from: [(brightWarm, 400)], flipped: true))
        let nightResult = try #require(ColorAssist.adaptiveBackdrop(from: [(darkNight, 400)]))
        #expect(lightResult.backdrop.isValid && deepResult.backdrop.isValid && nightResult.backdrop.isValid)
        #expect(OKLab(lightResult.color).l >= 0.93)
        #expect(OKLab(deepResult.color).l <= 0.25)
        #expect(OKLab(nightResult.color).l <= 0.25 && OKLab(nightResult.color).l >= 0.16)
        #expect(lightResult.backdrop.blobs.count == 1)

        // 2. A mat, not a colour: very low chroma and a single hue across every stop.
        for result in [lightResult, deepResult, nightResult] {
            for stop in result.backdrop.stops {
                #expect(OKLab(stop).chroma < 0.03)
                #expect(hueDistance(stop, result.color) <= 3)
            }
        }
        // Warm photos get warm paper (pulled toward yellow, never pink); the night photo stays cool.
        let paperHue = OKLab(lightResult.color).hueDegrees
        #expect(paperHue > 55 && paperHue < 100)
        let nightHue = OKLab(nightResult.color).hueDegrees
        #expect(nightHue > 200 && nightHue < 290)

        // 3. Vivid accents do not steer the mat: a small all-red photo beside a large teal-grey
        //    street keeps the cool grade's hue.
        let tealStreet = ColorAssist.syntheticProfile(red: 0.52, green: 0.60, blue: 0.64)
        let redChair = ColorAssist.syntheticProfile(red: 0.86, green: 0.10, blue: 0.12)
        let graded = try #require(ColorAssist.adaptiveBackdrop(from: [(tealStreet, 700), (redChair, 300)]))
        let gradedHue = OKLab(graded.color).hueDegrees
        #expect(gradedHue > 180 && gradedHue < 270)

        // 4. Black-and-white stays a true neutral mat.
        let brightMono = ColorAssist.syntheticProfile(red: 0.82, green: 0.82, blue: 0.82)
        let darkMono = ColorAssist.syntheticProfile(red: 0.12, green: 0.12, blue: 0.12)
        let lightMono = try #require(ColorAssist.adaptiveBackdrop(from: [(brightMono, 100)]))
        let deepMono = try #require(ColorAssist.adaptiveBackdrop(from: [(darkMono, 100)]))
        #expect(OKLab(lightMono.color).l >= 0.93 && OKLab(lightMono.color).chroma < 0.003)
        #expect(OKLab(deepMono.color).l <= 0.25 && OKLab(deepMono.color).chroma < 0.003)

        // 5. Renderer: deterministic, visibly a gradient, and texture-free (neighbouring pixels differ by ≤ 2/255).
        let canvas = PixelSize(width: 240, height: 320)
        let darkResult = deepResult
        for spec in [lightResult.backdrop, deepResult.backdrop] {
            let imgA = try #require(BackdropRenderer.image(for: spec, canvasSize: canvas, maxPixels: 320))
            let imgB = try #require(BackdropRenderer.image(for: spec, canvasSize: canvas, maxPixels: 320))
            #expect(imgA.width == 240 && imgA.height == 320)
            let dataA = try #require(imgA.dataProvider?.data as Data?)
            #expect(dataA == (imgB.dataProvider?.data as Data?))
            let bytes = [UInt8](dataA)
            let row = imgA.bytesPerRow
            // Texture-free: every pixel stays within 3/255 of its 9×9 neighbourhood mean
            // (Core Graphics' own ±1–2 gradient dither passes; grain or flow-field folds do not).
            var maxDeviation = 0.0
            for y in stride(from: 4, to: imgA.height - 4, by: 3) {
                for x in stride(from: 4, to: imgA.width - 4, by: 3) {
                    for c in 0..<3 {
                        var sum = 0
                        for dy in -4...4 {
                            for dx in -4...4 { sum += Int(bytes[(y + dy) * row + (x + dx) * 4 + c]) }
                        }
                        let deviation = abs(Double(bytes[y * row + x * 4 + c]) - Double(sum) / 81)
                        maxDeviation = max(maxDeviation, deviation)
                    }
                }
            }
            #expect(maxDeviation <= 3)
            let topLeft = Int(bytes[0]) + Int(bytes[1]) + Int(bytes[2])
            let last = (imgA.height - 1) * row + (imgA.width - 1) * 4
            let bottomRight = Int(bytes[last]) + Int(bytes[last + 1]) + Int(bytes[last + 2])
            #expect(topLeft - bottomRight >= 6)
        }

        var solidState = CompositionSnapshot()
        solidState.canvas = canvas
        solidState.background = darkResult.color
        let solidRender = try PageRasterizer.render(solidState.draft, state: solidState, assets: [:]).sdr
        var gradientState = solidState
        gradientState.draft.photoBackground = PhotoBackground(color: darkResult.color, backdrop: darkResult.backdrop)
        let gradientRender = try PageRasterizer.render(gradientState.draft, state: gradientState, assets: [:]).sdr
        #expect((gradientRender.dataProvider?.data as Data?) != (solidRender.dataProvider?.data as Data?))

        // v0.0.17 silk specs (extra flow/grain keys) still decode and render as a clean gradient.
        let legacy = Data("""
        {"stops":[{"red":0.9,"green":0.88,"blue":0.85},{"red":0.8,"green":0.78,"blue":0.75}],
         "angle":0.6,"flowDepth":1.3,"flowOpacity":0.5,"blobs":[],"vignette":0.2,"grain":0.03,"seed":7}
        """.utf8)
        let legacySpec = try JSONDecoder().decode(CanvasBackdrop.self, from: legacy)
        #expect(legacySpec.isValid && legacySpec.stops.count == 2)

        // 6. Composition undo + solid color clears the backdrop + Codable round-trip.
        let model = Composition()
        let page = model.snapshot.draft.id
        for slot in model.snapshot.draft.slots {
            model.place(URL(fileURLWithPath: "/sample.jpg"), page: page, slot: slot.id, undo: nil)
        }
        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        model.setPhotoBackground(PhotoBackground(color: darkResult.color, backdrop: darkResult.backdrop), page: page, undo: undo)
        undo.endUndoGrouping()
        #expect(model.snapshot.backdrop(for: model.snapshot.draft) == darkResult.backdrop)
        #expect(model.snapshot.background(for: model.snapshot.draft) == darkResult.color)
        #expect(model.snapshot.background == .paper)

        let encoded = try JSONEncoder().encode(model.snapshot)
        let decoded = try JSONDecoder().decode(CompositionSnapshot.self, from: encoded)
        #expect(decoded.backdrop(for: decoded.draft) == darkResult.backdrop)

        model.setBackground(.paper, page: page, undo: nil)
        #expect(model.snapshot.backdrop(for: model.snapshot.draft) == nil)
        undo.undo()
        #expect(model.snapshot.backdrop(for: model.snapshot.draft) == nil)
    }
}
