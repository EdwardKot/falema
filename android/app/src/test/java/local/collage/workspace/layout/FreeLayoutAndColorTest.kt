package local.collage.workspace.layout

import local.collage.workspace.colorassist.SoftBackgroundMath
import local.collage.workspace.export.ExportBatchName
import local.collage.workspace.imaging.HdrGainmapRemap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class FreeLayoutAndColorTest {

    @Test
    fun cornerResizePreservesAspectRatioAnchorsOppositeCornerAndClampsToBounds() {
        val bounds = RectD(0.0, 0.0, 1440.0, 1920.0)
        val photo = RectD(200.0, 300.0, 400.0, 300.0) // exact 4:3

        val resized = FreePhotoResize.resize(
            photo = photo,
            corner = FreePhotoResize.Corner.BottomTrailing,
            deltaX = 200.0,
            deltaY = 150.0,
            bounds = bounds,
        )
        // Top-left anchor stays fixed
        assertEquals(photo.minX, resized.minX, 1e-6)
        assertEquals(photo.minY, resized.minY, 1e-6)
        // Aspect ratio strictly preserved
        assertEquals(4.0 / 3.0, resized.width / resized.height, 1e-6)
        assertEquals(600.0, resized.width, 1e-6)
        assertEquals(450.0, resized.height, 1e-6)

        // Huge drag clamps strictly inside canvas bounds
        val clamped = FreePhotoResize.resize(
            photo = photo,
            corner = FreePhotoResize.Corner.TopLeading,
            deltaX = -5000.0,
            deltaY = -5000.0,
            bounds = bounds,
        )
        assertTrue(clamped.minX >= 0.0 - 1e-6)
        assertTrue(clamped.minY >= 0.0 - 1e-6)
        assertEquals(photo.maxX, clamped.maxX, 1e-6)
        assertEquals(photo.maxY, clamped.maxY, 1e-6)
        assertEquals(4.0 / 3.0, clamped.width / clamped.height, 1e-6)
    }

    @Test
    fun photoAlignmentAndThreePhotoDistributionComputeExactEdges() {
        val canvas = PixelSize(1200, 900)
        val p1 = PageLayout.Placement("1", RectD(100.0, 100.0, 200.0, 200.0), RectD(100.0, 100.0, 200.0, 200.0), RectD(100.0, 100.0, 200.0, 200.0))
        val p2 = PageLayout.Placement("2", RectD(350.0, 150.0, 200.0, 200.0), RectD(350.0, 150.0, 200.0, 200.0), RectD(350.0, 150.0, 200.0, 200.0))
        val p3 = PageLayout.Placement("3", RectD(900.0, 200.0, 200.0, 200.0), RectD(900.0, 200.0, 200.0, 200.0), RectD(900.0, 200.0, 200.0, 200.0))

        val distributed = PhotoAlignment.HorizontalGaps.frames(listOf(p1, p2, p3), canvas)
        assertNotNull(distributed)
        // Outer edges stay at 100 and 1100; total span = 1000, occupied = 600, gap = 200 -> middle starts at 500
        val middleRect = distributed!!["2"]!!.rectIn(canvas)
        assertEquals(500.0, middleRect.minX, 1e-4)
    }

    @Test
    fun snapGuidesSnapToCanvasCenter() {
        val bounds = RectD(0.0, 0.0, 1000.0, 1000.0)
        val frame = RectD(395.0, 200.0, 200.0, 200.0) // midX = 495, within 10px of 500
        val res = SnapGuides.move(
            frame = frame,
            photo = frame,
            deltaX = 0.0,
            deltaY = 0.0,
            bounds = bounds,
            others = emptyList(),
            tolerance = 10.0,
        )
        assertEquals(500.0, res.vertical!!, 1e-6)
        assertEquals(400.0, res.frame.minX, 1e-6)
    }

    @Test
    fun areaWeightedSoftBackgroundPreservesDominantHueInsteadOfGrayingOut() {
        val warmOrange = SoftBackgroundMath.syntheticProfile(red = 0.90, green = 0.45, blue = 0.15)
        val coolCyan = SoftBackgroundMath.syntheticProfile(red = 0.15, green = 0.65, blue = 0.85)

        // Warm photo has 3x larger area -> background should lean clearly warm, not neutral gray
        val bg = SoftBackgroundMath.softBackground(
            listOf(
                SoftBackgroundMath.WeightedProfile(warmOrange, area = 300.0),
                SoftBackgroundMath.WeightedProfile(coolCyan, area = 100.0),
            ),
        )!!
        assertTrue("Expected warm tint (r > b), got $bg", bg.red > bg.blue + 0.08)
        assertTrue("Expected airy daylight paper luminance, got $bg", bg.relativeLuminance > 0.72)

        // Night/low-key photo -> rich dark gallery mat
        val nightBlue = SoftBackgroundMath.syntheticProfile(red = 0.06, green = 0.10, blue = 0.24)
        val darkBg = SoftBackgroundMath.softBackground(
            listOf(SoftBackgroundMath.WeightedProfile(nightBlue, area = 100.0)),
        )!!
        assertTrue("Expected dark gallery mat, got $darkBg", darkBg.relativeLuminance < 0.35)
        assertTrue("Expected cool dark blue bias (b > r), got $darkBg", darkBg.blue > darkBg.red + 0.03)
    }

    @Test
    fun exportBatchNameUsesUtcMillisecondsAndZeroPaddedNumbers() {
        val instant = Instant.parse("2026-12-06T09:15:30.456Z")
        val uuid = UUID.fromString("12345678-aaaa-bbbb-cccc-1234567890ab")
        val prefix = ExportBatchName.makePrefix(instant, uuid)
        assertEquals("FLM-20261206-091530-456-12345678", prefix)
        assertEquals("FLM-20261206-091530-456-12345678-01.jpg", ExportBatchName.pageFileName(prefix, 1))
        assertEquals("FLM-20261206-091530-456-12345678-09.jpg", ExportBatchName.pageFileName(prefix, 9))
    }

    @Test
    fun cornerResizeWithSnapAlignsEdgePreservesAspectAndNudgeClamps() {
        val bounds = RectD(0.0, 0.0, 1440.0, 1920.0)
        val photo = RectD(200.0, 300.0, 400.0, 300.0) // 4:3, maxX = 600
        val sibling = RectD(800.0, 800.0, 300.0, 225.0) // minX = 800

        val snapped = FreePhotoResize.resizeWithSnap(
            photo = photo,
            corner = FreePhotoResize.Corner.BottomTrailing,
            deltaX = 195.0,
            deltaY = 146.0,
            bounds = bounds,
            others = listOf(sibling),
            tolerance = 10.0,
        )
        assertEquals(800.0, snapped.frame.maxX, 1e-4)
        assertEquals(800.0, snapped.vertical!!, 1e-4)
        assertEquals(4.0 / 3.0, snapped.frame.width / snapped.frame.height, 1e-6)

        val nudged = FreePhotoResize.nudge(photo, deltaX = -500.0, deltaY = 2000.0, bounds = bounds)
        assertEquals(0.0, nudged.minX, 1e-6)
        assertEquals(bounds.maxY, nudged.maxY, 1e-6)
        assertEquals(photo.width, nudged.width, 1e-6)
    }

    @Test
    fun hdrGainmapRemapNormalizesMixedHeadroomsWithoutOverexposingWeakerPhoto() {
        // Photo A has 2.0x headroom (log2 = 1.0), Photo B has 4.0x headroom (log2 = 2.0).
        // In unified 4.0x page space, Photo A's peak (255) must map to ~128 (0.5), NOT 255!
        val lutWeak = HdrGainmapRemap.buildChannelLut(
            srcRatioMin = 1.0f,
            srcRatioMax = 2.0f,
            srcGamma = 1.0f,
            pageRatioMax = 4.0f,
        )
        val lutStrong = HdrGainmapRemap.buildChannelLut(
            srcRatioMin = 1.0f,
            srcRatioMax = 4.0f,
            srcGamma = 1.0f,
            pageRatioMax = 4.0f,
        )
        assertEquals(0, lutWeak[0])
        assertEquals(128, lutWeak[255])
        assertEquals(0, lutStrong[0])
        assertEquals(255, lutStrong[255])

        val remappedPixel = HdrGainmapRemap.remapPixel(0xFFFFFFFF.toInt(), lutWeak, lutWeak, lutWeak)
        assertEquals(128, (remappedPixel ushr 16) and 0xFF)
        assertEquals(128, (remappedPixel ushr 8) and 0xFF)
        assertEquals(128, remappedPixel and 0xFF)
    }
}
