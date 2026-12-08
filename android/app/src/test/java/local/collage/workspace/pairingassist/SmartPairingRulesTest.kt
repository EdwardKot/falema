package local.collage.workspace.pairingassist

import local.collage.workspace.assetlibrary.AssetSourceKind
import local.collage.workspace.assetlibrary.PhotoAsset
import local.collage.workspace.colorassist.SoftBackgroundMath
import local.collage.workspace.composition.PhotoSlot
import local.collage.workspace.layout.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SmartPairingRulesTest {
    private fun asset(id: String) = PhotoAsset(
        id = id, uriString = "file:///$id.jpg", displayName = "$id.jpg", folderId = "f",
        size = PixelSize(4000, 3000), sizeBytes = 1, lastModified = 0, mimeType = "image/jpeg",
        sourceKind = AssetSourceKind.DirectLocalFile,
    )

    private fun solid(argb: Int): IntArray = IntArray(48 * 48) { argb }

    /** A diagonal light/dark scene; [shift] slides the light edge, [tint] nudges the colour. */
    private fun scene(shift: Int, tint: Int = 0, flipped: Boolean = false): IntArray = IntArray(48 * 48) { i ->
        val x = i % 48
        val y = i / 48
        val bright = if (flipped) (x - y + shift) < 0 else (x + y + shift) < 48
        val base = if (bright) 210 else 40
        (0xFF shl 24) or ((base + tint).coerceIn(0, 255) shl 16) or (base shl 8) or (base - tint / 2).coerceIn(0, 255)
    }

    private fun profile(pixels: IntArray) = SoftBackgroundMath.analyzeArgbPixels(pixels)!!

    @Test
    fun nearDuplicateCatchesBurstFramesButNotReframedOrDifferentShots() {
        val a = NearDuplicate.signature(scene(0), 48, 48)!!
        val burst = NearDuplicate.signature(scene(1, tint = 4), 48, 48)!!
        val different = NearDuplicate.signature(scene(0, flipped = true), 48, 48)!!
        val flat = NearDuplicate.signature(solid(0xFF808080.toInt()), 48, 48)!!
        assertTrue(NearDuplicate.isNearDuplicate(a, burst))
        assertFalse(NearDuplicate.isNearDuplicate(a, different))
        assertFalse(NearDuplicate.isNearDuplicate(a, flat))
        assertFalse(NearDuplicate.isNearDuplicate(a, null))
        assertNull(NearDuplicate.signature(IntArray(4), 2, 2))
    }

    @Test
    fun lonePhotoOnPageBecomesAnchorAndKeepsItsSlot() {
        val photos = (1..4).map { asset("p$it") }
        val lone = PhotoSlot(id = "s1", assetId = "p1")
        val empty = PhotoSlot(id = "s2")
        val plan = SmartPairingRules.plan(listOf(lone, empty), null, photos, emptyMap())!!
        assertEquals("p1", plan.anchor?.id)
        assertEquals(listOf("s2"), plan.targetSlots.map { it.id })
        assertFalse(plan.pool.any { it.id == "p1" })

        // A lone photo that is already staged elsewhere is not the anchor (staged photos are excluded).
        val stagedLone = SmartPairingRules.plan(listOf(lone, empty), null, photos, mapOf("p1" to 1))!!
        assertNull(stagedLone.anchor)
        // Two photos and no pin: nothing is anchored, both slots are re-picked.
        val full = SmartPairingRules.plan(listOf(lone, PhotoSlot(id = "s2", assetId = "p2")), null, photos, emptyMap())!!
        assertNull(full.anchor)
        assertEquals(2, full.targetSlots.size)
    }

    @Test
    fun anchorNeverGetsItsBurstTwinWhenRealAlternativesExist() {
        val anchor = asset("anchor")
        val twin = asset("twin")
        val others = (1..3).map { asset("o$it") }
        val pixels = mapOf(
            "anchor" to scene(0), "twin" to scene(1, tint = 4),
            "o1" to scene(0, flipped = true), "o2" to scene(20, tint = 30), "o3" to scene(-14, flipped = true),
        )
        val profiles = pixels.mapValues { profile(it.value) }
        val signatures = pixels.mapValues { NearDuplicate.signature(it.value, 48, 48) }
        val plan = SmartPairingRules.plan(
            listOf(PhotoSlot(id = "s1", assetId = "anchor"), PhotoSlot(id = "s2")),
            "s1", listOf(anchor, twin) + others, emptyMap(),
        )!!
        repeat(40) { seed ->
            val result = SmartPairingRules.choose(plan, plan.pool, profiles, signatures, emptySet(), Random(seed))!!
            assertEquals(setOf("s2"), result.assignments.keys)
            assertTrue(result.assignments["s2"] != "twin")
        }
        // With no alternative left, the twin is still offered rather than failing.
        val onlyTwin = SmartPairingRules.choose(plan, listOf(twin), profiles, signatures, emptySet(), Random(1))!!
        assertEquals("twin", onlyTwin.assignments["s2"])
    }

    @Test
    fun anchoredThreeSlotPageFillsEverySlotWithDistinctPhotos() {
        val photos = (1..5).map { asset("p$it") }
        val pixels = mapOf(
            "p1" to scene(0), "p2" to scene(10, tint = 20), "p3" to scene(-10, flipped = true),
            "p4" to scene(5, tint = -20), "p5" to scene(30, flipped = true),
        )
        val profiles = pixels.mapValues { profile(it.value) }
        val signatures = pixels.mapValues { NearDuplicate.signature(it.value, 48, 48) }
        val slots = listOf(PhotoSlot(id = "a", assetId = "p1"), PhotoSlot(id = "b"), PhotoSlot(id = "c"))
        val plan = SmartPairingRules.plan(slots, "a", photos, emptyMap())!!
        val result = SmartPairingRules.choose(plan, plan.pool, profiles, signatures, emptySet(), Random(7))!!
        assertEquals(setOf("b", "c"), result.assignments.keys)
        assertEquals(2, result.assignments.values.toSet().size)
        assertFalse("p1" in result.assignments.values)
    }

    @Test
    fun everyProfiledPhotoIsConsideredAndOnlyNewOnesAreBatched() {
        val photos = (1..300).map { asset("q$it") }
        val profiled = photos.take(150).map { it.id }.toSet()
        val considered = SmartPairingRules.considered(photos, { it in profiled }, Random(3))
        assertEquals(150 + SmartPairingRules.FRESH_ANALYSIS_LIMIT, considered.size)
        assertTrue(considered.map { it.id }.containsAll(profiled))
        assertEquals(considered.size, considered.toSet().size)
        // A typical folder (58 photos) is considered in full on the first tap: no 36-photo sample.
        assertEquals(57, SmartPairingRules.considered(photos.take(57), { false }, Random(3)).size)
    }
}
