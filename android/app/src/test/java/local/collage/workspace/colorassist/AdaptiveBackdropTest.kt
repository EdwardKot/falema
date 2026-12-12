package local.collage.workspace.colorassist

import local.collage.workspace.colorassist.SoftBackgroundMath.WeightedProfile
import local.collage.workspace.composition.BackgroundColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/** Mirrors macOS `toneOnToneMatFollowsTheGradeAndStaysTextureFree` so both clients pick the same mat. */
class AdaptiveBackdropTest {
    private fun profile(red: Double, green: Double, blue: Double) =
        SoftBackgroundMath.syntheticProfile(red = red, green = green, blue = blue)

    private fun mat(vararg items: Pair<SoftBackgroundMath.PhotoProfile, Double>) =
        SoftBackgroundMath.adaptiveBackdrop(items.map { WeightedProfile(it.first, it.second) })!!

    private fun lab(color: BackgroundColor) = OkLab.of(color)

    private fun hueDistance(a: BackgroundColor, b: BackgroundColor): Double {
        val raw = abs(lab(a).hueDegrees - lab(b).hueDegrees)
        return min(raw, 360 - raw)
    }

    @Test fun sharedHueWrapsAtRedAndRejectsUnrelatedRims() {
        fun rim(h: Double) = EdgeStrips.uniform(OkLab.lch(0.6, 0.08, h))
        assertEquals(0.0, EdgeStrips.sharedHue(listOf(rim(358.0), rim(2.0))))
        assertEquals(null, EdgeStrips.sharedHue(listOf(rim(30.0), rim(220.0))))
        assertEquals(null, EdgeStrips.sharedHue(listOf(rim(30.0), EdgeStrips.uniform(OkLab(0.6, 0.0, 0.0)))))
    }

    @Test
    fun everydayPhotoGetsLightPaperAndNightPhotoGetsItsOwnShadows() {
        val brightWarm = profile(0.92, 0.56, 0.24)
        val darkNight = profile(0.08, 0.14, 0.28)
        val light = mat(brightWarm to 400.0)
        assertEquals(light, mat(brightWarm to 400.0))
        val night = mat(darkNight to 400.0)

        for (result in listOf(light, night)) assertTrue(result.backdrop.isValid)
        assertTrue("light mat L ${lab(light.color).l}", lab(light.color).l >= 0.93)
        assertTrue("night mat L ${lab(night.color).l}", lab(night.color).l in 0.16..0.25)
        assertEquals(1, light.backdrop.blobs.size)
        assertEquals(3, light.backdrop.stops.size)

        // A mat, not a colour: very low chroma and one hue across every stop.
        for (result in listOf(light, night)) {
            for (stop in result.backdrop.stops) {
                assertTrue(lab(stop).chroma < 0.03)
                assertTrue(hueDistance(stop, result.color) <= 3.0)
            }
        }
        // Warm photos get warm paper (toward yellow, never pink); the night photo stays cool.
        assertTrue("paper hue ${lab(light.color).hueDegrees}", lab(light.color).hueDegrees in 55.0..100.0)
        assertTrue("night hue ${lab(night.color).hueDegrees}", lab(night.color).hueDegrees in 200.0..290.0)
    }

    @Test
    fun vividAccentsDoNotSteerTheMatAndMonochromeStaysNeutral() {
        val tealStreet = profile(0.52, 0.60, 0.64)
        val redChair = profile(0.86, 0.10, 0.12)
        val graded = mat(tealStreet to 700.0, redChair to 300.0)
        assertTrue("graded hue ${lab(graded.color).hueDegrees}", lab(graded.color).hueDegrees in 180.0..270.0)

        val lightMono = mat(profile(0.82, 0.82, 0.82) to 100.0)
        val deepMono = mat(profile(0.12, 0.12, 0.12) to 100.0)
        assertTrue(lab(lightMono.color).l >= 0.93 && lab(lightMono.color).chroma < 0.003)
        assertTrue(lab(deepMono.color).l <= 0.25 && lab(deepMono.color).chroma < 0.003)
    }

    @Test
    fun okLabRoundTripsSrgbAndKeepsTheMatInGamut() {
        val color = BackgroundColor(0.92, 0.56, 0.24)
        val back = lab(color).srgb
        assertEquals(color.red, back.red, 1e-6)
        assertEquals(color.green, back.green, 1e-6)
        assertEquals(color.blue, back.blue, 1e-6)
        val outOfGamut = OkLab.lch(0.95, 0.3, 30.0).srgb
        assertTrue(outOfGamut.isValid)
    }
}
