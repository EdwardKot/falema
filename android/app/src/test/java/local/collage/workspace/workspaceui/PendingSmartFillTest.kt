package local.collage.workspace.workspaceui

import local.collage.workspace.colorassist.SoftBackgroundMath
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.composition.PhotoBackground
import local.collage.workspace.workspaceui.PendingSmartFill.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingSmartFillTest {
    private val store = CompositionStore().apply {
        current.draft.slots.forEach { place("photo", current.draft.id, it.id) }
    }
    private val draft = store.current.draft
    private val fill = PendingSmartFill(draft, store.current)
    private val background = SoftBackgroundMath.adaptiveBackdrop(
        listOf(SoftBackgroundMath.WeightedProfile(SoftBackgroundMath.syntheticProfile(0.2, 0.3, 0.5), 1.0))
    )!!.let { PhotoBackground(it.color, it.backdrop) }

    @Test fun rapidStageAppliesBeforeQueueingAndDoesNotLeak() {
        fill.requestStage()
        fill.requestStage()
        assertTrue(store.current.stagedPages.isEmpty())
        assertEquals(Outcome.Stage, fill.applyTo(store, draft, background))
        assertTrue(store.stageDraft())
        assertEquals(draft.copy(photoBackground = background), store.current.stagedPages.single())
        assertNull(store.current.draft.photoBackground)
        assertEquals(Outcome.Changed, fill.applyTo(store, store.current.draft, background))
        assertTrue(store.undo())
        assertEquals(background, store.current.draft.photoBackground)
    }

    @Test fun changedPhotoOrFailureCannotStage() {
        fill.requestStage()
        assertEquals(Outcome.Failed, fill.applyTo(store, draft, null))
        assertEquals(draft, store.current.draft)
        store.place("replacement", draft.id, draft.slots.first().id)
        assertEquals(Outcome.Changed, fill.applyTo(store, store.current.draft, background))
        assertNull(store.current.draft.photoBackground)
        assertTrue(store.current.stagedPages.isEmpty())
    }

    @Test fun fillAloneNeverRequestsStage() {
        assertEquals(Outcome.Applied, fill.applyTo(store, draft, background))
        assertTrue(store.current.stagedPages.isEmpty())
    }
}
