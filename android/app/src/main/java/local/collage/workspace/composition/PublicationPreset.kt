package local.collage.workspace.composition

import kotlinx.serialization.Serializable
import local.collage.workspace.layout.Arrangement
import local.collage.workspace.layout.PixelSize
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
enum class PublicationPreset(
    val title: String,
    private val aspect: PixelSize?,
) {
    Xiaohongshu("小红书", PixelSize(width = 3, height = 4)),
    Moments("微信朋友圈", PixelSize(width = 1, height = 1)),
    Custom("自定义", null);

    val ratioLabel: String
        get() = aspect?.let { "${it.width}:${it.height}" } ?: "自由比例"

    val defaultCanvas: PixelSize
        get() = canvasForWidth(if (this == Xiaohongshu) 1440 else 1920)

    val defaultArrangement: Arrangement
        get() {
            val spacingPx = if (this == Xiaohongshu) 28.0 else 40.0
            val spacing = spacingPx / defaultCanvas.height.toDouble()
            return Arrangement(topInset = spacing, bottomInset = spacing, gap = spacing)
        }

    val initialSlotCount: Int
        get() = 2

    /**
     * Keep an exact integer pixel ratio and cap the working bitmap's longest edge at 6144 px.
     */
    fun canvasForWidth(width: Int): PixelSize {
        val ratio = aspect ?: return PixelSize(width = width, height = 1920).clamped
        val minimum = (64 + ratio.width - 1) / ratio.width
        val maximum = 6144 / max(ratio.width, ratio.height)
        val rounded = (width.toDouble() / ratio.width.toDouble()).roundToInt()
        val units = rounded.coerceIn(minimum, maximum)
        return PixelSize(width = units * ratio.width, height = units * ratio.height)
    }
}
