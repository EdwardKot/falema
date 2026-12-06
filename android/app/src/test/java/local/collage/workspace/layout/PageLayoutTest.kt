package local.collage.workspace.layout

import local.collage.workspace.composition.PublicationPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies geometric parity with PRODUCT_SPEC.md and macOS PageLayoutTests.swift.
 */
class PageLayoutTest {

    @Test
    fun xiaohongshuDefaultTwoFourByThreePhotosMatchSpec() {
        val preset = PublicationPreset.Xiaohongshu
        val canvas = preset.defaultCanvas
        assertEquals(PixelSize(width = 1440, height = 1920), canvas)

        val photo = PixelSize(width = 4000, height = 3000)
        val placements = PageLayout.placements(
            canvas = canvas,
            arrangement = preset.defaultArrangement,
            slots = listOf(
                PageLayout.Slot(id = "top", imageSize = photo),
                PageLayout.Slot(id = "bottom", imageSize = photo),
            ),
            template = PageTemplate.Stacked,
        )

        assertEquals(2, placements.size)
        assertNotNull(placements[0].image)
        assertNotNull(placements[1].image)
        val top = placements[0].image!!
        val bottom = placements[1].image!!

        assertEquals(1224.0, top.width, 1e-6)
        assertEquals(918.0, top.height, 1e-6)
        assertEquals(108.0, top.minX, 1e-6)
        assertEquals(28.0, top.minY, 1e-6)

        assertEquals(1224.0, bottom.width, 1e-6)
        assertEquals(918.0, bottom.height, 1e-6)
        assertEquals(108.0, bottom.minX, 1e-6)
        assertEquals(28.0 + 918.0 + 28.0, bottom.minY, 1e-6)
    }

    @Test
    fun momentsDefaultTwoFourByThreePhotosMatchSpec() {
        val preset = PublicationPreset.Moments
        val canvas = preset.defaultCanvas
        assertEquals(PixelSize(width = 1920, height = 1920), canvas)

        val photo = PixelSize(width = 4000, height = 3000)
        val placements = PageLayout.placements(
            canvas = canvas,
            arrangement = preset.defaultArrangement,
            slots = listOf(
                PageLayout.Slot(id = "top", imageSize = photo),
                PageLayout.Slot(id = "bottom", imageSize = photo),
            ),
            template = PageTemplate.Stacked,
        )

        val top = placements[0].image!!
        val bottom = placements[1].image!!

        assertEquals(1200.0, top.width, 1e-6)
        assertEquals(900.0, top.height, 1e-6)
        assertEquals(360.0, top.minX, 1e-6)
        assertEquals(40.0, top.minY, 1e-6)

        assertEquals(1200.0, bottom.width, 1e-6)
        assertEquals(900.0, bottom.height, 1e-6)
        assertEquals(360.0, bottom.minX, 1e-6)
        assertEquals(40.0 + 900.0 + 40.0, bottom.minY, 1e-6)
    }

    @Test
    fun momentsStaggeredMatchesSpecOffsets() {
        val preset = PublicationPreset.Moments
        val photo = PixelSize(width = 4000, height = 3000)
        val placements = PageLayout.placements(
            canvas = preset.defaultCanvas,
            arrangement = preset.defaultArrangement,
            slots = listOf(
                PageLayout.Slot(id = "top", imageSize = photo),
                PageLayout.Slot(id = "bottom", imageSize = photo),
            ),
            template = PageTemplate.Staggered,
        )

        assertEquals(100.0, placements[0].image!!.minX, 1e-6)
        assertEquals(620.0, placements[1].image!!.minX, 1e-6)
    }

    @Test
    fun horizontalCanvasThreeOrderedSlotsMixedOrientationsStayInsideBoundsWithoutCropping() {
        val canvas = PixelSize(width = 2400, height = 1600)
        val photos = listOf(
            PixelSize(width = 4000, height = 3000),
            PixelSize(width = 3000, height = 4000),
            PixelSize(width = 3000, height = 3000),
        )
        val placements = PageLayout.placements(
            canvas = canvas,
            arrangement = Arrangement(topInset = 0.02, bottomInset = 0.02, gap = 0.02),
            slots = photos.mapIndexed { index, size -> PageLayout.Slot(id = "s-$index", imageSize = size) },
            template = PageTemplate.Stacked,
        )

        assertEquals(3, placements.size)
        placements.forEachIndexed { index, placement ->
            val rect = placement.image!!
            val source = photos[index]
            assertTrue(rect.minX >= -1e-6 && rect.minY >= -1e-6)
            assertTrue(rect.maxX <= canvas.width + 1e-6 && rect.maxY <= canvas.height + 1e-6)
            val expectedAspect = source.width.toDouble() / source.height.toDouble()
            assertEquals(expectedAspect, rect.width / rect.height, 1e-6)
        }
    }
}
