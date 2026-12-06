package local.collage.workspace.layout

import kotlinx.serialization.Serializable

@Serializable
data class PageTemplateDefinition(
    val layout: PageTemplate,
    val frames: List<FreePhotoFrame?>,
) {
    val isValid: Boolean
        get() = frames.size in layout.initialCount..layout.slotLimit &&
            (layout != PageTemplate.Free || frames.all { it?.isValid == true })
}
