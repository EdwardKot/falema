package local.collage.workspace.layout

import kotlin.math.max
import kotlin.math.min

/**
 * Pure alignment and even-gap distribution along visible photo edges, aligned with macOS PhotoAlignment.swift.
 */
enum class PhotoAlignment(val title: String) {
    Left("左对齐"),
    HorizontalCenter("水平居中"),
    Right("右对齐"),
    Top("顶对齐"),
    VerticalCenter("垂直居中"),
    Bottom("底对齐"),
    HorizontalGaps("水平等距"),
    VerticalGaps("垂直等距");

    val distributes: Boolean
        get() = this == HorizontalGaps || this == VerticalGaps

    val isHorizontal: Boolean
        get() = this == Left || this == HorizontalCenter || this == Right || this == HorizontalGaps

    /**
     * Aligns the visible photos and translates their slots by the same delta.
     */
    fun frames(selected: List<PageLayout.Placement>, canvas: PixelSize): Map<String, FreePhotoFrame>? {
        val horizontal = isHorizontal
        val items = selected.mapNotNull { placement ->
            val image = placement.image ?: return@mapNotNull null
            Item(
                placement = placement,
                start = if (horizontal) image.minX else image.minY,
                end = if (horizontal) image.maxX else image.maxY,
                lowerDelta = if (horizontal) -placement.slot.minX else -placement.slot.minY,
                upperDelta = if (horizontal) {
                    canvas.width.toDouble() - placement.slot.maxX
                } else {
                    canvas.height.toDouble() - placement.slot.maxY
                },
            )
        }
        val minCount = if (distributes) 3 else 2
        if (items.size < minCount) return null

        val result = if (distributes) distribution(items) else alignment(items)
        val (orderedItems, deltas) = result ?: return null
        return orderedItems.zip(deltas).associate { (item, delta) ->
            val rect = item.placement.slot.offsetBy(
                dx = if (horizontal) delta else 0.0,
                dy = if (horizontal) 0.0 else delta,
            )
            item.placement.id to FreePhotoFrame.fromRect(rect, canvas)
        }
    }

    private data class Item(
        val placement: PageLayout.Placement,
        val start: Double,
        val end: Double,
        val lowerDelta: Double,
        val upperDelta: Double,
    ) {
        val center: Double get() = (start + end) / 2.0
    }

    private fun alignment(items: List<Item>): Pair<List<Item>, List<Double>>? {
        val minEdge = items.minOf { it.start }
        val maxEdge = items.maxOf { it.end }
        val (anchors, desired) = when (this) {
            Left, Top -> items.map { it.start } to minEdge
            Right, Bottom -> items.map { it.end } to maxEdge
            else -> items.map { it.center } to (minEdge + maxEdge) / 2.0
        }
        val lower = items.zip(anchors).maxOf { (item, anchor) -> item.lowerDelta + anchor }
        val upper = items.zip(anchors).minOf { (item, anchor) -> item.upperDelta + anchor }
        if (lower > upper) return null
        val target = min(upper, max(lower, desired))
        return items to anchors.map { target - it }
    }

    private fun distribution(items: List<Item>): Pair<List<Item>, List<Double>>? {
        val ordered = items.sortedBy { it.center }
        val start = ordered.first().start
        val end = ordered.last().end
        val occupied = ordered.sumOf { it.end - it.start }
        val gap = (end - start - occupied) / (ordered.size - 1).toDouble()
        if (gap < -0.000001) return null

        var position = start
        val deltas = ArrayList<Double>(ordered.size)
        for (item in ordered) {
            val delta = position - item.start
            if (delta < item.lowerDelta - 0.000001 || delta > item.upperDelta + 0.000001) return null
            deltas.add(delta.coerceIn(item.lowerDelta, item.upperDelta))
            position += (item.end - item.start) + max(0.0, gap)
        }
        return ordered to deltas
    }
}
