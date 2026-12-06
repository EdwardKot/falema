package local.collage.workspace.workspaceui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.SlotAddress

internal data class PhotoDragSource(
    val assetId: String,
    val aspectRatio: Float,
    val canvasPageId: String,
    val slot: SlotAddress? = null,
    val movesOnCanvas: Boolean = false,
)

/** Owns one lifted photo, its root-space hit targets, and the lifetime of a single drop. */
internal class PhotoDragSession(
    private val onDrop: (PhotoDragSource, SlotAddress) -> Unit,
    private val onRemove: (PhotoDragSource) -> Unit,
) {
    internal class Target(val address: SlotAddress, val canvas: Boolean) {
        var coordinates: LayoutCoordinates? = null
        var layer = 0
    }

    internal class Paper(val pageId: String, val removalSlopPx: Float) {
        var coordinates: LayoutCoordinates? = null
    }

    private val targets = mutableSetOf<Target>()
    private var paper: Paper? = null
    var source by mutableStateOf<PhotoDragSource?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var hovered by mutableStateOf<Target?>(null)
        private set
    var removesPhoto by mutableStateOf(false)
        private set
    val showsLiftedPhoto: Boolean
        get() = source?.let { !it.movesOnCanvas || removesPhoto || hovered != null } == true

    fun begin(drag: PhotoDragSource, position: Offset): Boolean {
        if (source != null) return false
        source = drag
        move(drag, position)
        return true
    }

    fun move(drag: PhotoDragSource, position: Offset) {
        if (source !== drag) return
        pointer = position
        hovered = findTarget(drag, position)
        removesPhoto = hovered == null && isBeyondPaper(drag, position)
    }

    fun finish(drag: PhotoDragSource, position: Offset, onMoveWithinPaper: () -> Unit = {}) {
        if (source !== drag) return
        val target = findTarget(drag, position)
        val remove = target == null && isBeyondPaper(drag, position)
        val hasPaper = visiblePaper(drag) != null
        cancel()
        when {
            target != null -> onDrop(drag, target.address)
            remove -> onRemove(drag)
            hasPaper && drag.movesOnCanvas -> onMoveWithinPaper()
        }
    }

    fun cancel(drag: PhotoDragSource) {
        if (source === drag) cancel()
    }

    fun cancel() {
        source = null
        hovered = null
        removesPhoto = false
    }

    fun attachPaper(visiblePaper: Paper) {
        paper = visiblePaper
    }

    fun detachPaper(visiblePaper: Paper) {
        if (paper !== visiblePaper) return
        paper = null
        cancel()
    }

    fun attach(target: Target) {
        targets.add(target)
    }

    fun detach(target: Target) {
        targets.remove(target)
        if (hovered === target) hovered = null
        val drag = source
        if (target.canvas && target.address == drag?.slot) cancel()
    }

    private fun findTarget(drag: PhotoDragSource, position: Offset): Target? {
        val target = targets.asSequence()
            .filter {
                if (it.canvas) !drag.movesOnCanvas && it.address.pageId == drag.canvasPageId
                else drag.slot != null && it.address.pageId != drag.canvasPageId
            }
            .filter { it.coordinates?.takeIf(LayoutCoordinates::isAttached)?.boundsInRoot()?.contains(position) == true }
            .maxByOrNull { it.layer }
        return target?.takeUnless { it.address == drag.slot }
    }

    private fun visiblePaper(drag: PhotoDragSource): Paper? =
        paper?.takeIf { it.pageId == drag.canvasPageId && it.coordinates?.isAttached == true }

    private fun isBeyondPaper(drag: PhotoDragSource, position: Offset): Boolean {
        if (drag.slot == null) return false
        val currentPaper = visiblePaper(drag) ?: return false
        val bounds = currentPaper.coordinates?.boundsInRoot() ?: return false
        return !bounds.isEmpty && !bounds.inflate(currentPaper.removalSlopPx).contains(position)
    }
}

@Composable
internal fun Modifier.photoDragPaper(session: PhotoDragSession, pageId: String): Modifier {
    val removalSlopPx = with(LocalDensity.current) { 6.dp.toPx() }
    val paper = remember(session, pageId, removalSlopPx) { PhotoDragSession.Paper(pageId, removalSlopPx) }
    DisposableEffect(session, paper) {
        session.attachPaper(paper)
        onDispose { session.detachPaper(paper) }
    }
    return onGloballyPositioned { paper.coordinates = it }
}

@Composable
internal fun Modifier.photoDropTarget(
    session: PhotoDragSession,
    address: SlotAddress,
    layer: Int,
    canvas: Boolean,
): Modifier {
    val target = remember(session, address, canvas) { PhotoDragSession.Target(address, canvas) }
    DisposableEffect(session, target) {
        session.attach(target)
        onDispose { session.detach(target) }
    }
    SideEffect { target.layer = layer }
    return onGloballyPositioned { target.coordinates = it }
}
