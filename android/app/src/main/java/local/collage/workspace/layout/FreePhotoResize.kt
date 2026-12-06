package local.collage.workspace.layout

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure aspect-preserving resize & nudge geometry for free-layout photos,
 * aligned 1:1 with macOS FreePhotoResize.swift.
 */
object FreePhotoResize {
    enum class Corner {
        TopLeading,
        TopTrailing,
        BottomLeading,
        BottomTrailing,
    }

    data class SnapResult(
        val frame: RectD,
        val vertical: Double? = null,
        val horizontal: Double? = null,
    )

    /**
     * Resizes a photo proportionally by dragging one corner while anchoring the opposite corner.
     * Guarantees full uncropped aspect ratio and stays strictly within [bounds].
     */
    fun resize(
        photo: RectD,
        corner: Corner,
        deltaX: Double,
        deltaY: Double,
        bounds: RectD,
        minSide: Double = 48.0,
    ): RectD = resizeWithSnap(
        photo = photo,
        corner = corner,
        deltaX = deltaX,
        deltaY = deltaY,
        bounds = bounds,
        others = emptyList(),
        tolerance = 0.0,
        minSide = minSide,
    ).frame

    /**
     * Aspect-preserving corner resize with edge/center snap guides against [bounds] and sibling [others].
     */
    fun resizeWithSnap(
        photo: RectD,
        corner: Corner,
        deltaX: Double,
        deltaY: Double,
        bounds: RectD,
        others: List<RectD>,
        tolerance: Double,
        minSide: Double = 48.0,
    ): SnapResult {
        if (photo.width <= 0.0 || photo.height <= 0.0 || bounds.width <= 0.0 || bounds.height <= 0.0) {
            return SnapResult(photo)
        }

        val anchorX: Double
        val anchorY: Double
        val draggedX: Double
        val draggedY: Double
        val growsRight: Boolean
        val growsDown: Boolean

        when (corner) {
            Corner.TopLeading -> {
                anchorX = photo.maxX
                anchorY = photo.maxY
                draggedX = photo.minX + deltaX
                draggedY = photo.minY + deltaY
                growsRight = false
                growsDown = false
            }
            Corner.TopTrailing -> {
                anchorX = photo.minX
                anchorY = photo.maxY
                draggedX = photo.maxX + deltaX
                draggedY = photo.minY + deltaY
                growsRight = true
                growsDown = false
            }
            Corner.BottomLeading -> {
                anchorX = photo.maxX
                anchorY = photo.minY
                draggedX = photo.minX + deltaX
                draggedY = photo.maxY + deltaY
                growsRight = false
                growsDown = true
            }
            Corner.BottomTrailing -> {
                anchorX = photo.minX
                anchorY = photo.minY
                draggedX = photo.maxX + deltaX
                draggedY = photo.maxY + deltaY
                growsRight = true
                growsDown = true
            }
        }

        val dx = if (growsRight) draggedX - anchorX else anchorX - draggedX
        val dy = if (growsDown) draggedY - anchorY else anchorY - draggedY
        val denom = photo.width * photo.width + photo.height * photo.height
        val projectedScale = (dx * photo.width + dy * photo.height) / denom

        val maxWidth = max(1.0, if (growsRight) bounds.maxX - anchorX else anchorX - bounds.minX)
        val maxHeight = max(1.0, if (growsDown) bounds.maxY - anchorY else anchorY - bounds.minY)
        val maxScale = min(maxWidth / photo.width, maxHeight / photo.height)
        val minScale = min(maxScale, max(minSide / photo.width, minSide / photo.height))
        var chosenScale = min(maxScale, max(minScale, projectedScale))

        var snappedVertical: Double? = null
        var snappedHorizontal: Double? = null

        if (tolerance > 0.0) {
            val targets = buildList(others.size + 1) {
                add(bounds)
                addAll(others)
            }
            val verticalTargets = targets.flatMap { listOf(it.minX, it.midX, it.maxX) }
            val horizontalTargets = targets.flatMap { listOf(it.minY, it.midY, it.maxY) }

            val baseMovingX = if (growsRight) anchorX + photo.width * chosenScale else anchorX - photo.width * chosenScale
            val baseMovingY = if (growsDown) anchorY + photo.height * chosenScale else anchorY - photo.height * chosenScale

            var bestError = tolerance
            var candidateScale: Double? = null

            for (targetX in verticalTargets) {
                val error = abs(targetX - baseMovingX)
                if (error >= bestError) continue
                val spanX = if (growsRight) targetX - anchorX else anchorX - targetX
                val scale = spanX / photo.width
                if (scale in minScale..maxScale) {
                    bestError = error
                    candidateScale = scale
                }
            }

            for (targetY in horizontalTargets) {
                val error = abs(targetY - baseMovingY)
                if (error >= bestError) continue
                val spanY = if (growsDown) targetY - anchorY else anchorY - targetY
                val scale = spanY / photo.height
                if (scale in minScale..maxScale) {
                    bestError = error
                    candidateScale = scale
                }
            }

            if (candidateScale != null) {
                chosenScale = candidateScale
                val finalX = if (growsRight) anchorX + photo.width * chosenScale else anchorX - photo.width * chosenScale
                val finalY = if (growsDown) anchorY + photo.height * chosenScale else anchorY - photo.height * chosenScale
                val matchEpsilon = 0.5
                snappedVertical = verticalTargets.minByOrNull { abs(it - finalX) }
                    ?.takeIf { abs(it - finalX) <= matchEpsilon }
                snappedHorizontal = horizontalTargets.minByOrNull { abs(it - finalY) }
                    ?.takeIf { abs(it - finalY) <= matchEpsilon }
            }
        }

        val newWidth = photo.width * chosenScale
        val newHeight = photo.height * chosenScale
        val originX = if (growsRight) anchorX else anchorX - newWidth
        val originY = if (growsDown) anchorY else anchorY - newHeight
        return SnapResult(
            frame = RectD(x = originX, y = originY, width = newWidth, height = newHeight),
            vertical = snappedVertical,
            horizontal = snappedHorizontal,
        )
    }

    /**
     * Scales a photo proportionally around its center (used for two-finger pinch and step zoom).
     */
    fun scaleCentered(
        photo: RectD,
        factor: Double,
        bounds: RectD,
        minSide: Double = 48.0,
    ): RectD {
        if (photo.width <= 0.0 || photo.height <= 0.0 || bounds.width <= 0.0 || bounds.height <= 0.0 || !factor.isFinite()) {
            return photo
        }

        val maxScale = min(bounds.width / photo.width, bounds.height / photo.height)
        val minScale = min(maxScale, max(minSide / photo.width, minSide / photo.height))
        val clampedScale = min(maxScale, max(minScale, factor))

        val newWidth = photo.width * clampedScale
        val newHeight = photo.height * clampedScale
        val originX = min(max(bounds.minX, photo.midX - newWidth / 2.0), max(bounds.minX, bounds.maxX - newWidth))
        val originY = min(max(bounds.minY, photo.midY - newHeight / 2.0), max(bounds.minY, bounds.maxY - newHeight))
        return RectD(x = originX, y = originY, width = newWidth, height = newHeight)
    }

    /**
     * Nudges a photo frame by (deltaX, deltaY) canvas pixels while keeping it strictly inside [bounds].
     */
    fun nudge(photo: RectD, deltaX: Double, deltaY: Double, bounds: RectD): RectD {
        if (photo.width <= 0.0 || photo.height <= 0.0 || bounds.width <= 0.0 || bounds.height <= 0.0) {
            return photo
        }
        val clampedX = min(max(bounds.minX, photo.minX + deltaX), max(bounds.minX, bounds.maxX - photo.width))
        val clampedY = min(max(bounds.minY, photo.minY + deltaY), max(bounds.minY, bounds.maxY - photo.height))
        return RectD(x = clampedX, y = clampedY, width = photo.width, height = photo.height)
    }
}
