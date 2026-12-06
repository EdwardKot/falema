package local.collage.workspace

import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.export.ExportScope
import local.collage.workspace.export.ExportState
import local.collage.workspace.export.ExportedPageOutcome
import local.collage.workspace.jpegencoding.OutputDynamicRange
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportScopeStateTest {
    @Test
    fun currentPageCompletionDoesNotMasqueradeAsBatchCompletion() {
        val store = CompositionStore()
        val draft = store.current.draft
        store.place("a1", draft.id, draft.slots[0].id)
        store.place("a2", draft.id, draft.slots[1].id)
        val snapAfterPlace = store.current

        val singleDone = ExportState(
            scope = ExportScope.CurrentPage,
            isRunning = false,
            outcomes = listOf(ExportedPageOutcome(1, "FLM-01.jpg", OutputDynamicRange.Sdr, 1f)),
            completedButtonLabel = "已导出当前",
            completedSnapshot = snapAfterPlace,
            completedPageId = snapAfterPlace.draft.id,
        )

        assertTrue(singleDone.isCurrentPageCompletedFor(snapAfterPlace, snapAfterPlace.draft.id))
        assertFalse(singleDone.isCurrentPageCompletedFor(snapAfterPlace, "other-page-id"))
        assertFalse(singleDone.isBatchCompletedFor(snapAfterPlace))

        // After editing, snapshot changes and stale completion no longer matches
        store.setPreserveHdr(!snapAfterPlace.preserveHdr)
        assertFalse(singleDone.isCurrentPageCompletedFor(store.current, snapAfterPlace.draft.id))
    }

    @Test
    fun batchCompletionDoesNotMasqueradeAsCurrentPageCompletion() {
        val store = CompositionStore()
        val draft = store.current.draft
        store.place("a1", draft.id, draft.slots[0].id)
        store.place("a2", draft.id, draft.slots[1].id)
        store.stageDraft()
        val snap = store.current

        val batchDone = ExportState(
            scope = ExportScope.StagedBatch,
            isRunning = false,
            outcomes = listOf(ExportedPageOutcome(1, "FLM-01.jpg", OutputDynamicRange.Sdr, 1f)),
            completedButtonLabel = "已导出 1 张至系统相册 / Pictures/发了吗",
            completedSnapshot = snap,
            completedPageId = null,
        )

        assertTrue(batchDone.isBatchCompletedFor(snap))
        assertFalse(batchDone.isCurrentPageCompletedFor(snap, snap.draft.id))
        assertFalse(batchDone.isCurrentPageCompletedFor(snap, snap.stagedPages.first().id))
    }
}
