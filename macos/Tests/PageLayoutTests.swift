import Foundation
import Testing
@testable import CollageWorkspace

struct PageLayoutTests {
    @Test(arguments: [PublicationPreset.xiaohongshu, .moments])
    func exactPresetGeometry(preset: PublicationPreset) throws {
        let photo = PixelSize(width: 4000, height: 3000)
        let slots = (0..<2).map { _ in PageLayout.Slot(id: UUID(), imageSize: photo) }
        let result = PageLayout.placements(in: preset.canvas, arrangement: preset.arrangement, slots: slots)
        let guides = PageLayout.placements(
            in: preset.canvas, arrangement: preset.arrangement,
            slots: slots.map { PageLayout.Slot(id: $0.id, imageSize: nil) }
        )
        #expect(guides.map(\.guide) == result.compactMap(\.image))
        let upper = try #require(result.first?.image)
        let lower = try #require(result.last?.image)
        let expected = preset == .xiaohongshu ? (108.0, 28.0, 1_224.0, 918.0) : (360, 40, 1_200, 900)
        #expect(abs(upper.minX - expected.0) < 0.0001)
        #expect(abs(upper.minY - expected.1) < 0.0001)
        #expect(abs(upper.width - expected.2) < 0.0001)
        #expect(abs(upper.height - expected.3) < 0.0001)
        #expect(abs(lower.minY - upper.maxY - expected.1) < 0.0001)
        #expect(abs(Double(preset.canvas.height) - lower.maxY - expected.1) < 0.0001)
    }

    @Test func additionalTemplatesFitPhotosWithoutCropping() throws {
        let moments = PublicationPreset.moments
        let photo = PixelSize(width: 4, height: 3)
        let slots = (0..<4).map { _ in PageLayout.Slot(id: UUID(), imageSize: photo) }
        let staggered = PageLayout.placements(
            in: moments.canvas, arrangement: moments.arrangement, slots: Array(slots.prefix(2)), template: .staggered
        )
        #expect(staggered.compactMap { $0.image?.minX } == [100, 620])
        let grid = PageLayout.placements(in: moments.canvas, arrangement: moments.arrangement, slots: slots, template: .grid)
        #expect(grid[0].slot.maxX < grid[1].slot.minX)
        #expect(grid[0].slot.maxY < grid[2].slot.minY)
        for placement in grid {
            let frame = try #require(placement.image)
            #expect(abs(frame.width / frame.height - 4.0 / 3.0) < 0.000001)
        }
        let full = PageLayout.placements(
            in: PixelSize(width: 1440, height: 1080), arrangement: Arrangement(topInset: 0, bottomInset: 0, gap: 0),
            slots: Array(slots.prefix(1)), template: .single
        )
        #expect(full.first?.image == CGRect(x: 0, y: 0, width: 1440, height: 1080))
    }

    @Test func userWidthPreservesPlatformRatio() {
        #expect(PublicationPreset.xiaohongshu.canvas(width: 1081) == PixelSize(width: 1080, height: 1440))
        #expect(PublicationPreset.moments.canvas(width: 1500) == PixelSize(width: 1500, height: 1500))
    }

    @Test func landscapeWithThreeSlotsAndMixedAspectRatios() throws {
        let canvas = PixelSize(width: 1600, height: 1000)
        let photos = [PixelSize(width: 1000, height: 1500), PixelSize(width: 2000, height: 200), nil]
        let slots = photos.map { PageLayout.Slot(id: UUID(), imageSize: $0) }
        let result = PageLayout.placements(
            in: canvas, arrangement: Arrangement(topInset: .infinity, bottomInset: 0.3, gap: 1), slots: slots
        )
        #expect(result.map(\.id) == slots.map(\.id))
        for (index, placement) in result.enumerated() {
            #expect(placement.slot.height > 0)
            #expect(placement.slot.maxY <= Double(canvas.height))
            if let source = photos[index] {
                let image = try #require(placement.image)
                #expect(abs(image.width / image.height - Double(source.width) / Double(source.height)) < 0.0001)
                #expect(placement.slot.insetBy(dx: -0.001, dy: -0.001).contains(image))
            } else {
                #expect(placement.image == nil)
            }
        }
    }

    @Test func freePhotoResizePreservesAspectRatioAnchorsOppositeCornerAndClampsToCanvas() {
        let bounds = CGRect(x: 0, y: 0, width: 1440, height: 1920)
        let photo = CGRect(x: 300, y: 400, width: 400, height: 300) // 4:3

        // Dragging bottom-trailing grows outward while anchoring top-leading.
        let grown = FreePhotoResize.resize(
            photo: photo, corner: .bottomTrailing, delta: CGSize(width: 200, height: 150), in: bounds
        )
        #expect(abs(grown.minX - photo.minX) < 0.0001)
        #expect(abs(grown.minY - photo.minY) < 0.0001)
        #expect(abs(grown.width - 600) < 0.0001)
        #expect(abs(grown.height - 450) < 0.0001)

        // Dragging top-leading anchors bottom-trailing and clamps inside canvas bounds.
        let clamped = FreePhotoResize.resize(
            photo: photo, corner: .topLeading, delta: CGSize(width: -900, height: -900), in: bounds
        )
        #expect(abs(clamped.maxX - photo.maxX) < 0.0001)
        #expect(abs(clamped.maxY - photo.maxY) < 0.0001)
        #expect(clamped.minX >= -0.0001 && clamped.minY >= -0.0001)
        #expect(abs(clamped.width / clamped.height - 4.0 / 3.0) < 0.0001)

        // Shrinking enforces minimum side floor.
        let tiny = FreePhotoResize.resize(
            photo: photo, corner: .bottomTrailing, delta: CGSize(width: -500, height: -500), in: bounds, minSide: 48
        )
        #expect(min(tiny.width, tiny.height) >= 47.999)
        #expect(abs(tiny.width / tiny.height - 4.0 / 3.0) < 0.0001)

        // Centered pinch scaling preserves aspect and shifts cleanly inside bounds when near wall.
        let nearWall = CGRect(x: 10, y: 10, width: 400, height: 300)
        let pinched = FreePhotoResize.scaleCentered(photo: nearWall, by: 2.0, in: bounds)
        #expect(pinched.minX >= 0 && pinched.minY >= 0)
        #expect(pinched.maxX <= bounds.maxX && pinched.maxY <= bounds.maxY)
        #expect(abs(pinched.width - 800) < 0.0001 && abs(pinched.height - 600) < 0.0001)
    }

    @Test func freePhotoResizeWithSnapAlignsEdgeWhilePreservingAspectRatioAndNudgeClampsToBounds() {
        let bounds = CGRect(x: 0, y: 0, width: 1440, height: 1920)
        let photo = CGRect(x: 200, y: 300, width: 400, height: 300) // 4:3, maxX = 600, maxY = 600
        let sibling = CGRect(x: 800, y: 800, width: 300, height: 225) // minX = 800

        // Drag bottom-trailing close to sibling.minX (800): delta.width = 195 -> base maxX = 795, within tolerance 10 -> snaps to 800!
        let snapped = FreePhotoResize.resizeWithSnap(
            photo: photo,
            corner: .bottomTrailing,
            delta: CGSize(width: 195, height: 146),
            in: bounds,
            near: [sibling],
            tolerance: 10
        )
        #expect(abs(snapped.frame.maxX - sibling.minX) < 0.001)
        #expect(snapped.vertical == sibling.minX)
        #expect(abs(snapped.frame.width / snapped.frame.height - 4.0 / 3.0) < 0.0001)
        #expect(abs(snapped.frame.minX - photo.minX) < 0.0001 && abs(snapped.frame.minY - photo.minY) < 0.0001)

        // Nudge clamps cleanly inside bounds without shrinking the photo.
        let nudged = FreePhotoResize.nudge(photo: photo, by: CGSize(width: -500, height: 2000), in: bounds)
        #expect(nudged.minX == 0 && nudged.maxY == bounds.maxY)
        #expect(nudged.size == photo.size)
    }
}
