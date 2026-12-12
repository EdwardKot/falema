package local.collage.workspace.imaging

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import local.collage.workspace.colorassist.OkLab
import local.collage.workspace.colorassist.SoftBackgroundMath
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasBackdrop
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 智能填充 edge light; the shared fixture is asserted with the same numbers by macOS `SmartFillTests`. */
class SmartLightFieldTest {
    private fun fixture(dark: Boolean): Triple<CanvasBackdrop, List<RectD?>, PixelSize> {
        val warm = BackgroundColor(0.95, 0.55, 0.20)
        val cool = BackgroundColor(0.15, 0.30, 0.75)
        fun source(id: String, color: BackgroundColor): CanvasBackdrop.SmartLight.Source {
            val strip = List(4) { color }
            return CanvasBackdrop.SmartLight.Source(id, strip, strip, strip, strip)
        }
        val stops = if (dark) {
            listOf(BackgroundColor(0.30, 0.29, 0.31), BackgroundColor(0.20, 0.20, 0.21), BackgroundColor(0.12, 0.12, 0.13))
        } else {
            listOf(BackgroundColor(0.97, 0.96, 0.95), BackgroundColor(0.94, 0.935, 0.92), BackgroundColor(0.90, 0.895, 0.88))
        }
        val spec = CanvasBackdrop(
            stops = stops,
            angle = 62 * Math.PI / 180,
            blobs = emptyList(),
            light = CanvasBackdrop.SmartLight(
                dark = dark, reach = 0.2, strength = 0.9, harmony = 0.15, seam = 0.85, conflict = 1.0, keyHue = null,
                sources = listOf(source("warm", warm), source("cool", cool)),
            ),
        )
        val frames = listOf(RectD(200.0, 50.0, 600.0, 425.0), RectD(200.0, 525.0, 600.0, 425.0))
        return Triple(spec, frames, PixelSize(1000, 1000))
    }

    private val points = listOf(100.0 to 260.0, 100.0 to 740.0, 500.0 to 500.0, 950.0 to 950.0)

    @Test
    fun sharedFixtureMatchesMacOS() {
        val expected = mapOf(
            true to listOf(
                doubleArrayOf(0.4545, 0.3284, 0.2864), doubleArrayOf(0.2968, 0.2905, 0.3914),
                doubleArrayOf(0.3513, 0.2880, 0.3174), doubleArrayOf(0.2244, 0.2409, 0.3178),
            ),
            false to listOf(
                doubleArrayOf(0.9683, 0.9216, 0.8792), doubleArrayOf(0.8880, 0.9065, 0.9427),
                doubleArrayOf(0.9188, 0.9095, 0.9006), doubleArrayOf(0.9072, 0.9137, 0.9236),
            ),
        )
        for (dark in listOf(true, false)) {
            val (spec, frames, canvas) = fixture(dark)
            val field = SmartLightField.build(spec, frames, canvas)!!
            val mat = if (dark) doubleArrayOf(0.20, 0.20, 0.21) else doubleArrayOf(0.94, 0.935, 0.92)
            points.forEachIndexed { index, (x, y) ->
                val out = field.shade(mat[0], mat[1], mat[2], x, y)
                val want = expected.getValue(dark)[index]
                for (j in 0 until 3) {
                    assertEquals("dark=$dark point=($x, $y) channel=$j", want[j], out[j], 1.0 / 255)
                }
            }
        }
    }

    @Test
    fun lightFollowsEachPhotoAndClashingLightsRecedeAtTheSeam() {
        val (spec, frames, canvas) = fixture(dark = true)
        val field = SmartLightField.build(spec, frames, canvas)!!
        val besideWarm = field.shade(0.2, 0.2, 0.21, 150.0, 260.0)
        val besideCool = field.shade(0.2, 0.2, 0.21, 150.0, 740.0)
        assertTrue(besideWarm[0] > besideWarm[2] + 0.1)
        assertTrue(besideCool[2] > besideCool[0] + 0.05)
        val seam = field.shade(0.2, 0.2, 0.21, 150.0, 500.0)
        assertTrue(seam.sum() < besideWarm.sum())
        assertNull(SmartLightField.build(spec, listOf(null, null), canvas))
    }

    @Test
    fun ditherHashMatchesMacOS() {
        // Same integer hash as macOS, so dithered pixels agree too.
        assertEquals(840311148L, SmartLightField.hash(17, 42, 1).toLong() and 0xFFFFFFFFL)
        assertEquals(3205025264L, SmartLightField.hash(1000, 3, 5).toLong() and 0xFFFFFFFFL)
        assertTrue(abs(SmartLightField.dither(17, 42, 1)) <= 0.9)
    }

    @Test
    fun generationAddsLightAndNeutralizesTheMatWhenPhotosClash() {
        val sunset = SoftBackgroundMath.syntheticProfile(0.92, 0.52, 0.22)
        val blueHour = SoftBackgroundMath.syntheticProfile(0.10, 0.22, 0.55)
        val canvas = PixelSize(1920, 1920)
        val placements = listOf(
            SoftBackgroundMath.LightPlacement("a", RectD(360.0, 40.0, 1200.0, 900.0)),
            SoftBackgroundMath.LightPlacement("b", RectD(360.0, 980.0, 1200.0, 900.0)),
        )
        val items = listOf(SoftBackgroundMath.WeightedProfile(sunset, 1.0), SoftBackgroundMath.WeightedProfile(blueHour, 1.0))
        val plain = SoftBackgroundMath.adaptiveBackdrop(items)!!
        val smart = SoftBackgroundMath.adaptiveBackdrop(items, placements = placements, canvas = canvas)!!
        assertNull(plain.backdrop.light)
        val light = smart.backdrop.light!!
        assertTrue(smart.backdrop.isValid)
        assertEquals(listOf("a", "b"), light.sources.map { it.photo })
        assertTrue(light.conflict > 0.9)
        assertTrue(light.reach == 0.28 && light.strength == 0.55 && light.harmony == 0.22 && light.seam == 1.0)
        assertTrue(OkLab.of(smart.color).chroma < OkLab.of(plain.color).chroma)

        val moss = SoftBackgroundMath.syntheticProfile(0.35, 0.50, 0.25)
        val fern = SoftBackgroundMath.syntheticProfile(0.40, 0.55, 0.28)
        val calm = SoftBackgroundMath.adaptiveBackdrop(
            listOf(SoftBackgroundMath.WeightedProfile(moss, 1.0), SoftBackgroundMath.WeightedProfile(fern, 1.0)),
            placements = placements,
            canvas = canvas,
        )!!
        assertTrue((calm.backdrop.light?.conflict ?: 1.0) < 0.1)

        // Older projects without the light still decode, and the light round-trips.
        val json = Json { ignoreUnknownKeys = true }
        assertNull(json.decodeFromString<CanvasBackdrop>(json.encodeToString(plain.backdrop)).light)
        assertEquals(smart.backdrop, json.decodeFromString<CanvasBackdrop>(json.encodeToString(smart.backdrop)))
    }
}
