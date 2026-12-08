package local.collage.workspace.composition

import kotlinx.serialization.Serializable
import local.collage.workspace.layout.PixelSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Canvas proportion of a shared layout; pixel size is chosen by the app when applying it. */
@Serializable
data class CanvasAspect(
    val width: Double,
    val height: Double,
) {
    val ratio: Double
        get() = width / height

    val isValid: Boolean
        get() = width.isFinite() && height.isFinite() && width > 0.0 && height > 0.0 && ratio in 0.25..4.0
}

/** The canvas look an imported layout carries besides its photo frames (see LAYOUT_FORMAT.md). */
@Serializable
data class TemplateCanvas(
    val aspect: CanvasAspect,
    val background: BackgroundColor? = null,
    val material: CanvasMaterial? = null,
    val paperStrength: Double? = null,
) {
    val isValid: Boolean
        get() = aspect.isValid && background?.isValid != false && (paperStrength?.let { it in 0.0..1.0 } ?: true)
}

/**
 * Switches to [look]'s proportion (keeping the current long edge) unless the canvas already has it,
 * then takes its background and paper. Mirrors macOS `CompositionSnapshot.applyCanvas`.
 */
fun CompositionSnapshot.withCanvas(look: TemplateCanvas): CompositionSnapshot {
    var next = this
    val target = look.aspect.ratio
    val current = canvas.width.toDouble() / canvas.height.toDouble()
    if (abs(current - target) / target > 0.005) {
        val long = max(canvas.width, canvas.height).toDouble()
        val size = if (target >= 1.0) {
            PixelSize(long.toInt(), (long / target).roundToInt())
        } else {
            PixelSize((long * target).roundToInt(), long.toInt())
        }
        next = next.copy(preset = PublicationPreset.Custom, canvas = size.clamped)
    }
    look.background?.let { next = next.copy(background = it.clamped()) }
    look.material?.let { material ->
        val strength = (look.paperStrength ?: 1.0).coerceIn(0.0, 1.0)
        next = next.copy(material = material, paperStrength = strength.takeUnless { it == 1.0 })
    }
    return next
}
