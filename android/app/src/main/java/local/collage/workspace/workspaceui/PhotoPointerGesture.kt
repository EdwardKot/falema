package local.collage.workspace.workspaceui

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

private const val PhotoLiftMillis = 160L

internal data class PhotoDragStart(
    val change: PointerInputChange,
    val overSlop: Offset,
    val heldBeforeMotion: Boolean,
)

internal enum class PhotoDragDirection {
    Any,
    TowardCanvas,
    UpAfterLift,
}

/** Resolve direction before consuming movement so a vertical library flick stays a scroll. */
internal suspend fun AwaitPointerEventScope.awaitPhotoDragStart(
    direction: PhotoDragDirection = PhotoDragDirection.Any,
): PhotoDragStart? {
    val down = awaitFirstDown(requireUnconsumed = false)
    val slop = if (down.type == PointerType.Mouse) 2f else viewConfiguration.touchSlop
    while (true) {
        val change = awaitPointerEvent().changes.singleOrNull { it.id == down.id } ?: return null
        if (!change.pressed || change.isConsumed || currentEvent.changes.any { it.id != down.id && it.pressed }) {
            return null
        }
        val delta = change.position - down.position
        val distance = delta.getDistance()
        if (distance <= slop) continue

        val held = change.uptimeMillis - down.uptimeMillis >= PhotoLiftMillis
        val horizontal = abs(delta.x) >= abs(delta.y)
        val accepted = when (direction) {
            PhotoDragDirection.Any -> true
            PhotoDragDirection.TowardCanvas -> horizontal && delta.x > 0f
            PhotoDragDirection.UpAfterLift -> horizontal || (held && delta.y < 0f)
        }
        if (!accepted) return null

        change.consume()
        return PhotoDragStart(change, delta * ((distance - slop) / distance), held)
    }
}

/** Returns the release coordinate, or null on consumption, pinch takeover or cancellation. */
internal suspend fun AwaitPointerEventScope.followPhotoDrag(
    start: PhotoDragStart,
    onMove: (position: Offset, delta: Offset) -> Unit,
): Offset? {
    onMove(start.change.position, start.overSlop)
    while (true) {
        val changes = awaitPointerEvent().changes
        val change = changes.singleOrNull { it.id == start.change.id } ?: return null
        if (change.isConsumed || changes.any { it.id != change.id && it.pressed }) return null
        if (!change.pressed) {
            change.consume()
            return change.position
        }
        val delta = change.positionChange()
        if (delta != Offset.Zero) {
            change.consume()
            onMove(change.position, delta)
        }
    }
}
