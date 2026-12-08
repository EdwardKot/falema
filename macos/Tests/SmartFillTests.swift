import CoreGraphics
import Foundation
import Testing
@testable import CollageWorkspace

/// 智能填充 edge light. The `sharedFixture` values are asserted identically by Android
/// `SmartLightFieldTest`, so both clients light the same photos the same way.
struct SmartFillTests {
    static func fixture(dark: Bool) -> (spec: CanvasBackdrop, frames: [CGRect?], canvas: PixelSize) {
        let warm = BackgroundColor(red: 0.95, green: 0.55, blue: 0.20)
        let cool = BackgroundColor(red: 0.15, green: 0.30, blue: 0.75)
        func source(_ id: String, _ color: BackgroundColor) -> CanvasBackdrop.SmartLight.Source {
            let strip = Array(repeating: color, count: 4)
            return .init(photo: id, top: strip, bottom: strip, left: strip, right: strip)
        }
        let stops = dark
            ? [BackgroundColor(red: 0.30, green: 0.29, blue: 0.31), BackgroundColor(red: 0.20, green: 0.20, blue: 0.21),
               BackgroundColor(red: 0.12, green: 0.12, blue: 0.13)]
            : [BackgroundColor(red: 0.97, green: 0.96, blue: 0.95), BackgroundColor(red: 0.94, green: 0.935, blue: 0.92),
               BackgroundColor(red: 0.90, green: 0.895, blue: 0.88)]
        let spec = CanvasBackdrop(
            stops: stops, angle: 62 * .pi / 180, blobs: [],
            light: .init(dark: dark, reach: 0.2, strength: 0.9, harmony: 0.15, seam: 0.85, conflict: 1, keyHue: nil,
                         sources: [source("warm", warm), source("cool", cool)])
        )
        let frames: [CGRect?] = [CGRect(x: 200, y: 50, width: 600, height: 425), CGRect(x: 200, y: 525, width: 600, height: 425)]
        return (spec, frames, PixelSize(width: 1000, height: 1000))
    }

    static let points: [(Double, Double)] = [(100, 260), (100, 740), (500, 500), (950, 950)]

    @Test func sharedFixtureMatchesAndroid() throws {
        let expected: [Bool: [SIMD3<Double>]] = [
            true: [
                SIMD3(0.4545, 0.3284, 0.2864), SIMD3(0.2968, 0.2905, 0.3914),
                SIMD3(0.3513, 0.2880, 0.3174), SIMD3(0.2244, 0.2409, 0.3178),
            ],
            false: [
                SIMD3(0.9683, 0.9216, 0.8792), SIMD3(0.8880, 0.9065, 0.9427),
                SIMD3(0.9188, 0.9095, 0.9006), SIMD3(0.9072, 0.9137, 0.9236),
            ],
        ]
        for dark in [true, false] {
            let f = Self.fixture(dark: dark)
            let field = try #require(SmartLightField(spec: f.spec, frames: f.frames, canvas: f.canvas))
            let mat = dark ? SIMD3(0.20, 0.20, 0.21) : SIMD3(0.94, 0.935, 0.92)
            for (index, point) in Self.points.enumerated() {
                let out = field.shade(mat, x: point.0, y: point.1)
                let want = try #require(expected[dark]?[index])
                for j in 0..<3 { #expect(abs(out[j] - want[j]) <= 1.0 / 255) }
            }
        }
    }

    @Test func ditherHashMatchesAndroid() {
        #expect(SmartLightField.hash(17, 42, 1) == 840_311_148)
        #expect(SmartLightField.hash(1000, 3, 5) == 3_205_025_264)
    }

    @Test func lightFollowsEachPhotoAndClashingLightsRecedeAtTheSeam() throws {
        let f = Self.fixture(dark: true)
        let field = try #require(SmartLightField(spec: f.spec, frames: f.frames, canvas: f.canvas))
        let mat = SIMD3(0.20, 0.20, 0.21)
        let besideWarm = field.shade(mat, x: 150, y: 260)
        let besideCool = field.shade(mat, x: 150, y: 740)
        #expect(besideWarm.x > besideWarm.z + 0.1)
        #expect(besideCool.z > besideCool.x + 0.05)
        // Halfway between the two photos, at the same distance from the frames, the wall shows through.
        let seam = field.shade(mat, x: 150, y: 500)
        #expect(seam.x + seam.y + seam.z < besideWarm.x + besideWarm.y + besideWarm.z)
        // Far from every photo the wall is unchanged.
        let far = SmartLightField(spec: f.spec, frames: [CGRect(x: 0, y: 0, width: 10, height: 10), nil], canvas: f.canvas)
        let corner = try #require(far).shade(mat, x: 990, y: 990)
        #expect(abs(corner.x - mat.x) < 0.002 && abs(corner.z - mat.z) < 0.002)
        // No placed photo, no light.
        #expect(SmartLightField(spec: f.spec, frames: [nil, nil], canvas: f.canvas) == nil)
    }

    @Test func generationAddsLightAndNeutralizesTheMatWhenPhotosClash() throws {
        let sunset = ColorAssist.syntheticProfile(red: 0.92, green: 0.52, blue: 0.22)
        let blueHour = ColorAssist.syntheticProfile(red: 0.10, green: 0.22, blue: 0.55)
        let canvas = PixelSize(width: 1920, height: 1920)
        let placements: [ColorAssist.LightPlacement?] = [
            .init(photo: "a", frame: CGRect(x: 360, y: 40, width: 1200, height: 900)),
            .init(photo: "b", frame: CGRect(x: 360, y: 980, width: 1200, height: 900)),
        ]
        let items = [(sunset, 1.0), (blueHour, 1.0)]
        let plain = try #require(ColorAssist.adaptiveBackdrop(from: items))
        let smart = try #require(ColorAssist.adaptiveBackdrop(from: items, placements: placements, canvas: canvas))
        #expect(plain.backdrop.light == nil)
        let light = try #require(smart.backdrop.light)
        #expect(smart.backdrop.isValid)
        #expect(light.sources.map(\.photo) == ["a", "b"])
        #expect(light.conflict > 0.9)
        #expect(OKLab(smart.color).chroma < OKLab(plain.color).chroma)

        // Photos of one family do not clash, and the mat keeps its grade.
        let moss = ColorAssist.syntheticProfile(red: 0.35, green: 0.50, blue: 0.25)
        let fern = ColorAssist.syntheticProfile(red: 0.40, green: 0.55, blue: 0.28)
        let calm = try #require(ColorAssist.adaptiveBackdrop(from: [(moss, 1), (fern, 1)], placements: placements, canvas: canvas))
        #expect((calm.backdrop.light?.conflict ?? 1) < 0.1)

        // Older specs without the light still decode.
        let decoded = try JSONDecoder().decode(CanvasBackdrop.self, from: JSONEncoder().encode(plain.backdrop))
        #expect(decoded.light == nil)
        let roundTrip = try JSONDecoder().decode(CanvasBackdrop.self, from: JSONEncoder().encode(smart.backdrop))
        #expect(roundTrip == smart.backdrop)
    }

    @Test func rendererAppliesTheLightOnlyWhereItsPhotosArePlaced() throws {
        let f = Self.fixture(dark: true)
        let lit = try #require(BackdropRenderer.image(for: f.spec, canvasSize: f.canvas, maxPixels: 200, lightFrames: f.frames))
        let again = try #require(BackdropRenderer.image(for: f.spec, canvasSize: f.canvas, maxPixels: 200, lightFrames: f.frames))
        let plain = try #require(BackdropRenderer.image(for: f.spec, canvasSize: f.canvas, maxPixels: 200))
        let litData = try #require(lit.dataProvider?.data as Data?)
        #expect(litData == (again.dataProvider?.data as Data?))
        #expect(litData != (plain.dataProvider?.data as Data?))
        // Left of the warm photo (canvas 100, 260 → 20, 52 at 200 px) the wall is warmer than the plain mat.
        let bytes = [UInt8](litData), plainBytes = [UInt8](try #require(plain.dataProvider?.data as Data?))
        let offset = 52 * lit.bytesPerRow + 20 * 4
        #expect(Int(bytes[offset]) - Int(plainBytes[offset]) > 20)
    }
}
