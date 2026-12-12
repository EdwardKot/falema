package local.collage.workspace.workspaceui

import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.composition.PhotoBackground

/** One main-thread fill request. Only its original draft can consume a deferred stage tap. */
internal class PendingSmartFill(private val page: CollagePage, private val source: CompositionSnapshot) {
    enum class Outcome { Applied, Stage, Changed, Failed }

    var stageRequested = false
        private set

    fun requestStage() {
        stageRequested = page == source.draft && page.isComplete
    }

    fun applyTo(store: CompositionStore, active: CollagePage, background: PhotoBackground?): Outcome {
        val now = store.current
        if (page != active || now.page(page.id) != page || source.canvas != now.canvas ||
            source.arrangement != now.arrangement || source.background != now.background
        ) return Outcome.Changed
        if (background == null || !background.isValid) return Outcome.Failed
        store.setPhotoBackground(background, page.id)
        return if (stageRequested && store.current.draft.id == page.id) Outcome.Stage else Outcome.Applied
    }
}
