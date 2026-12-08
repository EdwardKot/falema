package local.collage.workspace.composition

import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PageTemplateDefinition
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.pairingassist.RandomPairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CompositionStoreTest {

    @Test
    fun freeLayoutSwapKeepsFourSlotFramesAndMovesIntoAnEmptySlot() {
        val store = CompositionStore()
        store.setCanvasWidth(2400)
        val pageId = store.current.draft.id
        assertTrue(store.setTemplate(PageTemplate.Free, pageId))
        store.addSlot(pageId)
        store.addSlot(pageId)
        val slots = store.current.draft.slots
        assertEquals(4, slots.size)
        slots.forEachIndexed { index, slot ->
            val frame = FreePhotoFrame(0.08 + index * 0.21, 0.25, 0.18, 0.45)
            store.setFreeFrame(frame, pageId, slot.id)
            if (index < 3) store.place("asset-$index", pageId, slot.id)
        }
        val original = store.current.draft
        val addresses = slots.map { SlotAddress(pageId, it.id) }

        assertTrue(store.swap(addresses[0], addresses[2]))
        assertEquals(listOf("asset-2", "asset-1", "asset-0", null), store.current.draft.slots.map { it.assetId })
        assertTrue(store.swap(addresses[2], addresses[3]))
        assertEquals(listOf("asset-2", "asset-1", null, "asset-0"), store.current.draft.slots.map { it.assetId })
        assertEquals(original.slots.map { it.freeFrame }, store.current.draft.slots.map { it.freeFrame })
        assertTrue(store.undo())
        assertEquals("asset-0", store.current.assetAt(addresses[2]))
        assertTrue(store.undo())
        assertEquals(original, store.current.draft)
    }

    @Test
    fun crossPageSwapReorganizesTwoStagedPagesAndRevertsInSingleUndo() {
        val store = CompositionStore()

        // Stage page 1 with photos 1 & 2
        val draft1 = store.current.draft
        store.place("photo-1", draft1.id, draft1.slots[0].id)
        store.place("photo-2", draft1.id, draft1.slots[1].id)
        assertTrue(store.stageDraft())

        // Stage page 2 with photos 3 & 4
        val draft2 = store.current.draft
        store.place("photo-3", draft2.id, draft2.slots[0].id)
        store.place("photo-4", draft2.id, draft2.slots[1].id)
        assertTrue(store.stageDraft())

        assertEquals(2, store.current.stagedPages.size)
        assertEquals(1, store.stagedUsage.value.counts["photo-1"])
        assertEquals(1, store.stagedUsage.value.counts["photo-4"])

        val page1 = store.current.stagedPages[0]
        val page2 = store.current.stagedPages[1]

        // Cross-page swap: page1.slot1 (photo-2) <-> page2.slot0 (photo-3) => 1/3 and 2/4
        val swapped = store.swap(
            source = SlotAddress(page1.id, page1.slots[1].id),
            destination = SlotAddress(page2.id, page2.slots[0].id),
        )
        assertTrue(swapped)
        assertEquals(listOf("photo-1", "photo-3"), store.current.stagedPages[0].slots.map { it.assetId })
        assertEquals(listOf("photo-2", "photo-4"), store.current.stagedPages[1].slots.map { it.assetId })

        // Single undo restores both pages atomically
        assertTrue(store.undo())
        assertEquals(listOf("photo-1", "photo-2"), store.current.stagedPages[0].slots.map { it.assetId })
        assertEquals(listOf("photo-3", "photo-4"), store.current.stagedPages[1].slots.map { it.assetId })

        // Redo re-applies swap
        assertTrue(store.redo())
        assertEquals(listOf("photo-1", "photo-3"), store.current.stagedPages[0].slots.map { it.assetId })
    }

    @Test
    fun continuousSpacingDragCoalescesIntoSingleUndo() {
        val store = CompositionStore()
        val initialTop = store.current.arrangement.topInset

        store.beginAdjustment(CompositionStore.AdjustmentKind.Spacing)
        store.setSpacing(SpacingEdge.Top, 40.0)
        store.setSpacing(SpacingEdge.Top, 64.0)
        store.setSpacing(SpacingEdge.Top, 96.0)
        store.endAdjustment(CompositionStore.AdjustmentKind.Spacing)

        assertEquals(96.0 / 1920.0, store.current.arrangement.topInset, 1e-6)
        assertTrue(store.undo())
        assertEquals(initialTop, store.current.arrangement.topInset, 1e-6)
    }

    @Test
    fun switchingPresetPreservesStagedPagesAndDraftPhotos() {
        val store = CompositionStore()
        val draft = store.current.draft
        store.place("p1", draft.id, draft.slots[0].id)
        store.place("p2", draft.id, draft.slots[1].id)
        store.stageDraft()

        store.selectPreset(PublicationPreset.Moments)
        assertEquals(PixelSize(1920, 1920), store.current.canvas)
        assertEquals(1, store.current.stagedPages.size)
        assertEquals(listOf("p1", "p2"), store.current.stagedPages[0].slots.map { it.assetId })
    }

    @Test
    fun freeLayoutStagingPreservesGeometryAndTemplateCapacityIsGuarded() {
        val store = CompositionStore()
        val draftId = store.current.draft.id
        assertTrue(store.setTemplate(PageTemplate.Free, draftId))
        val customFrame = FreePhotoFrame(0.1, 0.15, 0.4, 0.3)
        store.setFreeFrame(customFrame, draftId, store.current.draft.slots[0].id)
        store.place("a1", draftId, store.current.draft.slots[0].id)
        store.place("a2", draftId, store.current.draft.slots[1].id)

        // Cannot switch to Single template when 2 photos are placed
        assertFalse(store.setTemplate(PageTemplate.Single, draftId))

        // Staging draft carries over freeFrame geometry to next empty draft
        assertTrue(store.stageDraft())
        assertEquals(PageTemplate.Free, store.current.draft.template)
        assertEquals(customFrame, store.current.draft.slots[0].freeFrame)
        assertEquals(null, store.current.draft.slots[0].assetId)

        // Saved page template guards capacity too
        val singleDef = PageTemplateDefinition(PageTemplate.Single, listOf(null))
        assertFalse(store.applyPageTemplate(singleDef, store.current.stagedPages[0].id))
    }

    @Test
    fun randomPairingPrefersUnusedAndRespectsPinnedSlot() {
        val slots = listOf(
            PhotoSlot(id = "s1", assetId = "a1"),
            PhotoSlot(id = "s2", assetId = "a2"),
        )
        val candidates = listOf("a1", "a2", "a3", "a4")
        val usage = mapOf("a1" to 1, "a2" to 2)
        val proposal = RandomPairing.propose(
            slots = slots,
            keepingSlotId = "s1",
            candidates = candidates,
            usage = usage,
            random = Random(42),
        )!!
        assertEquals(1, proposal.size)
        assertTrue(proposal.containsKey("s2"))
        assertTrue(proposal["s2"] in setOf("a3", "a4"))
        assertNotEquals("a1", proposal["s2"])
    }

    @Test
    fun everyNewSetStartsOnTheBaseBackground() {
        val store = CompositionStore()
        val draft = store.current.draft
        val mat = PhotoBackground(
            color = BackgroundColor(0.12, 0.10, 0.09),
            backdrop = CanvasBackdrop(stops = listOf(BackgroundColor.Charcoal, BackgroundColor.Paper), angle = 1.0),
        )
        // An empty canvas cannot take a photo background.
        store.setPhotoBackground(mat, draft.id)
        assertEquals(null, store.current.draft.photoBackground)

        draft.slots.forEach { store.place("a", draft.id, it.id) }
        store.setPhotoBackground(mat, draft.id)
        assertEquals(mat.backdrop, store.current.backdropFor(store.current.draft))
        assertEquals(mat.color, store.current.backgroundFor(store.current.draft))
        assertEquals(BackgroundColor.Paper, store.current.background)

        // Staging keeps the mat on the staged set and opens a plain draft for the next one.
        assertTrue(store.stageDraft())
        val staged = store.current.stagedPages.single()
        assertEquals(mat, staged.photoBackground)
        assertEquals(null, store.current.draft.photoBackground)
        assertEquals(BackgroundColor.Paper, store.current.backgroundFor(store.current.draft))

        // Smart or random pairing replacing the set falls back to the base too, and undo restores it.
        val next = store.current.draft
        next.slots.forEach { store.place("a", next.id, it.id) }
        store.setPhotoBackground(mat, next.id)
        store.applyPair(next.slots.associate { it.id to "b" }, next.id, "智能配对")
        assertEquals(null, store.current.draft.photoBackground)
        assertEquals(mat, store.current.page(staged.id)?.photoBackground)
        assertTrue(store.undo())
        assertEquals(mat, store.current.draft.photoBackground)

        // A swatch replaces only this page's photo background; clearing drops it too.
        store.setBackground(BackgroundColor.Charcoal, next.id)
        assertEquals(null, store.current.draft.photoBackground)
        assertEquals(BackgroundColor.Charcoal, store.current.background)
        assertEquals(mat, store.current.page(staged.id)?.photoBackground)
        store.setPhotoBackground(mat, staged.id)
        store.clearPage(staged.id)
        assertEquals(null, store.current.page(staged.id)?.photoBackground)
    }
}
