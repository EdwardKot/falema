package local.collage.workspace.layout

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

@Serializable
data class PixelSize(
    val width: Int,
    val height: Int,
) {
    val clamped: PixelSize
        get() = PixelSize(
            width = width.coerceIn(64, 6144),
            height = height.coerceIn(64, 6144),
        )
}

@Serializable
data class Arrangement(
    val topInset: Double,
    val bottomInset: Double,
    val gap: Double,
)

@Serializable
data class RectD(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    val minX: Double get() = x
    val minY: Double get() = y
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height
    val midX: Double get() = x + width / 2.0
    val midY: Double get() = y + height / 2.0
    val area: Double get() = max(0.0, width) * max(0.0, height)

    fun offsetBy(dx: Double, dy: Double): RectD = RectD(
        x = x + dx,
        y = y + dy,
        width = width,
        height = height,
    )
}

@Serializable
enum class PageTemplate(val title: String) {
    Stacked("上下排列"),
    Single("单张满宽"),
    Staggered("双图错落"),
    Grid("网格"),
    Free("自由编排");

    val initialCount: Int
        get() = if (this == Single || this == Free) 1 else 2

    val slotLimit: Int
        get() = when (this) {
            Single -> 1
            Staggered -> 2
            else -> 12
        }
}

@Serializable
data class FreePhotoFrame(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    val isValid: Boolean
        get() = x.isFinite() && y.isFinite() && width.isFinite() && height.isFinite() &&
            x >= 0.0 && y >= 0.0 && width > 0.0 && height > 0.0 &&
            x + width <= 1.000001 && y + height <= 1.000001

    fun rectIn(canvas: PixelSize): RectD = RectD(
        x = x * canvas.width.toDouble(),
        y = y * canvas.height.toDouble(),
        width = width * canvas.width.toDouble(),
        height = height * canvas.height.toDouble(),
    )

    companion object {
        fun fromRect(rect: RectD, canvas: PixelSize): FreePhotoFrame = FreePhotoFrame(
            x = rect.minX / canvas.width.toDouble(),
            y = rect.minY / canvas.height.toDouble(),
            width = rect.width / canvas.width.toDouble(),
            height = rect.height / canvas.height.toDouble(),
        )
    }
}

/**
 * Pure floating-point page layout geometry shared in specification with macOS PageLayout.swift.
 * Keeps full floating-point precision until drawing/rasterization.
 */
object PageLayout {
    const val MAX_SPACING: Double = 0.3

    data class Slot(
        val id: String,
        val imageSize: PixelSize? = null,
        val freeFrame: FreePhotoFrame? = null,
    )

    data class Placement(
        val id: String,
        val slot: RectD,
        val image: RectD?,
        val guide: RectD,
    )

    fun placements(
        canvas: PixelSize,
        arrangement: Arrangement,
        slots: List<Slot>,
        template: PageTemplate = PageTemplate.Stacked,
    ): List<Placement> {
        if (slots.isEmpty() || canvas.width <= 0 || canvas.height <= 0) return emptyList()

        val width = canvas.width.toDouble()
        val height = canvas.height.toDouble()
        val top = normalized(arrangement.topInset) * height
        val bottom = normalized(arrangement.bottomInset) * height
        val columns = if (template == PageTemplate.Grid || template == PageTemplate.Free) {
            min(2, slots.size)
        } else {
            1
        }
        val rows = (slots.size + columns - 1) / columns
        val gaps = max(0, rows - 1)
        val gap = min(normalized(arrangement.gap), MAX_SPACING / max(1, gaps).toDouble()) * height
        val columnGap = if (columns == 1) 0.0 else min(gap, width * MAX_SPACING)
        val rowHeight = (height - top - bottom - gap * gaps.toDouble()) / rows.toDouble()
        val columnWidth = (width - columnGap * (columns - 1).toDouble()) / columns.toDouble()

        return slots.mapIndexed { index, slot ->
            val cell = RectD(
                x = (index % columns).toDouble() * (columnWidth + columnGap),
                y = top + (index / columns).toDouble() * (rowHeight + gap),
                width = columnWidth,
                height = rowHeight,
            )
            val frame = if (template == PageTemplate.Free) {
                slot.freeFrame?.takeIf { it.isValid }?.rectIn(canvas) ?: cell
            } else {
                cell
            }

            fun aligned(pixels: PixelSize): RectD? {
                val fitted = fit(pixels, frame) ?: return null
                if (template != PageTemplate.Staggered) return fitted
                val inset = min(width * (100.0 / 1920.0), (width - fitted.width) / 2.0)
                val x = if (index == 0) inset else width - inset - fitted.width
                return RectD(x = x, y = fitted.minY, width = fitted.width, height = fitted.height)
            }

            Placement(
                id = slot.id,
                slot = frame,
                image = slot.imageSize?.let(::aligned),
                guide = aligned(PixelSize(width = 4, height = 3)) ?: frame,
            )
        }
    }

    private fun fit(size: PixelSize, container: RectD): RectD? {
        if (size.width <= 0 || size.height <= 0) return null
        val ratio = min(container.width / size.width.toDouble(), container.height / size.height.toDouble())
        val width = size.width.toDouble() * ratio
        val height = size.height.toDouble() * ratio
        return RectD(
            x = container.midX - width / 2.0,
            y = container.midY - height / 2.0,
            width = width,
            height = height,
        )
    }

    private fun normalized(value: Double): Double =
        if (value.isFinite()) value.coerceIn(0.0, MAX_SPACING) else 0.0
}
