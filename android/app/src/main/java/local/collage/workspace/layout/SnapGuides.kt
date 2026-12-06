package local.collage.workspace.layout

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure free-layout move clamping and alignment snapping, aligned with macOS SnapGuides.swift.
 */
object SnapGuides {
    data class Result(
        val frame: RectD,
        val vertical: Double?,
        val horizontal: Double?,
    )

    fun move(
        frame: RectD,
        photo: RectD,
        deltaX: Double,
        deltaY: Double,
        bounds: RectD,
        others: List<RectD>,
        tolerance: Double,
    ): Result {
        val minDx = bounds.minX - frame.minX
        val maxDx = max(minDx, bounds.maxX - frame.maxX)
        val minDy = bounds.minY - frame.minY
        val maxDy = max(minDy, bounds.maxY - frame.maxY)

        val x = min(maxDx, max(minDx, deltaX))
        val y = min(maxDy, max(minDy, deltaY))

        val targets = listOf(bounds) + others
        val (snappedX, guideX) = snap(
            anchors = listOf(photo.minX, photo.midX, photo.maxX),
            targets = targets.flatMap { listOf(it.minX, it.midX, it.maxX) },
            offset = x,
            minLimit = minDx,
            maxLimit = maxDx,
            tolerance = tolerance,
        )
        val (snappedY, guideY) = snap(
            anchors = listOf(photo.minY, photo.midY, photo.maxY),
            targets = targets.flatMap { listOf(it.minY, it.midY, it.maxY) },
            offset = y,
            minLimit = minDy,
            maxLimit = maxDy,
            tolerance = tolerance,
        )
        return Result(
            frame = frame.offsetBy(snappedX, snappedY),
            vertical = guideX,
            horizontal = guideY,
        )
    }

    private fun snap(
        anchors: List<Double>,
        targets: List<Double>,
        offset: Double,
        minLimit: Double,
        maxLimit: Double,
        tolerance: Double,
    ): Pair<Double, Double?> {
        var bestOffset = offset
        var bestGuide: Double? = null
        var closest = tolerance
        for (anchor in anchors) {
            for (target in targets) {
                val proposed = target - anchor
                val difference = abs(proposed - offset)
                if (difference < closest && proposed in minLimit..maxLimit) {
                    bestOffset = proposed
                    bestGuide = target
                    closest = difference
                }
            }
        }
        return bestOffset to bestGuide
    }
}
