package local.collage.workspace.composition

import kotlinx.serialization.Serializable
import local.collage.workspace.layout.Arrangement
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageLayout
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import java.util.UUID

@Serializable
data class BackgroundColor(
    val red: Double,
    val green: Double,
    val blue: Double,
) {
    /** Relative perceptual luminance in [0, 1]. */
    val relativeLuminance: Double
        get() = (0.299 * red + 0.587 * green + 0.114 * blue).coerceIn(0.0, 1.0)

    val isDark: Boolean
        get() = relativeLuminance < 0.45

    val isValid: Boolean
        get() = listOf(red, green, blue).all { it.isFinite() && it in 0.0..1.0 }

    fun clamped(): BackgroundColor = BackgroundColor(
        red = red.coerceIn(0.0, 1.0),
        green = green.coerceIn(0.0, 1.0),
        blue = blue.coerceIn(0.0, 1.0),
    )

    companion object {
        val Paper = BackgroundColor(249.0 / 255.0, 249.0 / 255.0, 249.0 / 255.0)
        val Charcoal = BackgroundColor(17.0 / 255.0, 17.0 / 255.0, 17.0 / 255.0)
        val WarmSand = BackgroundColor(243.0 / 255.0, 238.0 / 255.0, 230.0 / 255.0)
        val MistSlate = BackgroundColor(232.0 / 255.0, 236.0 / 255.0, 240.0 / 255.0)
    }
}

/**
 * Texture-free soft gradient backdrop, the same data macOS stores: a linear gradient along [angle]
 * (radians, top-left pixel space, 0 = left → right) whose [stops] are interpolated in OKLab, plus
 * soft radial [blobs] of light. Rendered identically by preview, thumbnails and export.
 */
@Serializable
data class CanvasBackdrop(
    val stops: List<BackgroundColor>,
    val angle: Double,
    val blobs: List<Glow> = emptyList(),
    /** Edge light over the gradient (智能填充); null for a plain gallery mat and older projects. */
    val light: SmartLight? = null,
) {
    /**
     * 智能填充's position-aware light (Ambilight-like): each photo's edge colours spill into the
     * margin around it. Only colours are stored; photo frames are resolved at render time from the
     * page's current layout, so margins and gaps can change without sampling again.
     * Same fields as macOS `CanvasBackdrop.SmartLight`.
     */
    @Serializable
    data class SmartLight(
        /** Light added to a dark wall, or colour reflected onto light paper. */
        val dark: Boolean,
        /** Light falloff sigma in units of the canvas's shorter side. */
        val reach: Double,
        val strength: Double,
        /** How far light hues lean toward [keyHue] when the photos agree (scaled by `1 - conflict`). */
        val harmony: Double,
        /** How strongly clashing lights recede where they meet, letting the mat show through. */
        val seam: Double,
        /** 0..1 colour clash between neighbouring photos' edges, measured when generated. */
        val conflict: Double,
        /** The set's grade hue in OKLab degrees; null for neutral sets. */
        val keyHue: Double? = null,
        val sources: List<Source>,
    ) {
        /** One photo's edge strip: segment colours along each side, top-left to bottom-right. */
        @Serializable
        data class Source(
            /** Asset id of the photo the strip was sampled from; unmatched sources are skipped. */
            val photo: String,
            val top: List<BackgroundColor>,
            val bottom: List<BackgroundColor>,
            val left: List<BackgroundColor>,
            val right: List<BackgroundColor>,
        ) {
            val isValid: Boolean
                get() = listOf(top, bottom, left, right).all { strip -> strip.size in 2..32 && strip.all { it.isValid } }
        }

        val isValid: Boolean
            get() = listOf(reach, strength, harmony, seam, conflict).all { it.isFinite() } &&
                reach in 0.02..0.5 && strength in 0.0..1.0 && harmony in 0.0..1.0 &&
                seam in 0.0..1.0 && conflict in 0.0..1.0 && (keyHue?.isFinite() ?: true) &&
                sources.size <= 16 && sources.all { it.isValid }
    }

    /**
     * Each light source's photo frame on [page] (canvas pixels, top-left origin), matched by photo
     * identity; null where that photo is no longer placed.
     */
    fun lightFrames(page: CollagePage, placements: List<PageLayout.Placement>): List<RectD?> {
        val light = light ?: return emptyList()
        val frames = HashMap<String, RectD>()
        page.slots.zip(placements).forEach { (slot, placement) ->
            val id = slot.assetId ?: return@forEach
            val image = placement.image ?: return@forEach
            frames[id] = image
        }
        return light.sources.map { frames[it.photo] }
    }

    /** Radial light pool; position normalized to the canvas, radius in units of its shorter side. */
    @Serializable
    data class Glow(
        val x: Double,
        val y: Double,
        val radius: Double,
        val color: BackgroundColor,
        val opacity: Double,
    ) {
        val isValid: Boolean
            get() = x.isFinite() && y.isFinite() && radius.isFinite() && opacity.isFinite() &&
                x in -0.5..1.5 && y in -0.5..1.5 && radius in 0.05..2.0 && opacity in 0.0..1.0 &&
                color.isValid
    }

    val isValid: Boolean
        get() = stops.size in 2..6 && stops.all { it.isValid } && angle.isFinite() &&
            blobs.size <= 8 && blobs.all { it.isValid } && light?.isValid != false
}

/**
 * A background taken from one page's own photos: the eyedropper colour, or 智能填充 (its muted solid
 * fallback plus the gradient). It belongs to that set of photos, so a new set starts on the
 * composition's base [CompositionSnapshot.background] instead of inheriting the previous set's colours.
 */
@Serializable
data class PhotoBackground(
    val color: BackgroundColor,
    val backdrop: CanvasBackdrop? = null,
) {
    val isValid: Boolean
        get() = color.isValid && backdrop?.isValid != false
}

@Serializable
enum class CanvasMaterial(val title: String) {
    Plain("纯色"),
    Paper("细纸纹"),
    Cotton("棉纸"),
    Laid("帘纹纸"),
}

@Serializable
data class PhotoSlot(
    val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val freeFrame: FreePhotoFrame? = null,
)

@Serializable
data class CollagePage(
    val id: String = UUID.randomUUID().toString(),
    val slots: List<PhotoSlot>,
    val template: PageTemplate = PageTemplate.Stacked,
    /** Set only while this page shows a background derived from its photos. */
    val photoBackground: PhotoBackground? = null,
) {
    val isComplete: Boolean
        get() = slots.isNotEmpty() && slots.all { it.assetId != null }

    val hasPhotos: Boolean
        get() = slots.any { it.assetId != null }

    fun placements(
        canvas: PixelSize,
        arrangement: Arrangement,
        assetSizes: Map<String, PixelSize>,
    ): List<PageLayout.Placement> = PageLayout.placements(
        canvas = canvas,
        arrangement = arrangement,
        slots = slots.map { slot ->
            PageLayout.Slot(
                id = slot.id,
                imageSize = slot.assetId?.let { assetSizes[it] },
                freeFrame = slot.freeFrame,
            )
        },
        template = template,
    )

    companion object {
        fun empty(slotCount: Int, template: PageTemplate = PageTemplate.Stacked): CollagePage =
            CollagePage(
                slots = List(slotCount) { PhotoSlot() },
                template = template,
            )
    }
}

data class SlotAddress(
    val pageId: String,
    val slotId: String,
)

data class StagedPhotoUsage(
    val counts: Map<String, Int> = emptyMap(),
    val locations: Map<String, List<Location>> = emptyMap(),
) {
    data class Location(
        val pageId: String,
        val number: Int,
        val count: Int,
    )

    companion object {
        fun fromPages(pages: List<CollagePage>): StagedPhotoUsage {
            val counts = LinkedHashMap<String, Int>()
            val locations = LinkedHashMap<String, MutableList<Location>>()
            pages.forEachIndexed { index, page ->
                val pageCounts = LinkedHashMap<String, Int>()
                for (slot in page.slots) {
                    val assetId = slot.assetId ?: continue
                    pageCounts[assetId] = (pageCounts[assetId] ?: 0) + 1
                }
                for ((assetId, count) in pageCounts) {
                    counts[assetId] = (counts[assetId] ?: 0) + count
                    locations.getOrPut(assetId) { ArrayList() }.add(
                        Location(pageId = page.id, number = index + 1, count = count),
                    )
                }
            }
            return StagedPhotoUsage(counts = counts, locations = locations)
        }
    }
}

enum class SpacingEdge {
    Top,
    Gap,
    Bottom,
}

@Serializable
data class CompositionSnapshot(
    val stagedPages: List<CollagePage> = emptyList(),
    val draft: CollagePage = CollagePage.empty(
        slotCount = PublicationPreset.Xiaohongshu.initialSlotCount,
        template = PageTemplate.Stacked,
    ),
    val preset: PublicationPreset = PublicationPreset.Xiaohongshu,
    val canvas: PixelSize = PublicationPreset.Xiaohongshu.defaultCanvas,
    val arrangement: Arrangement = PublicationPreset.Xiaohongshu.defaultArrangement,
    /** Base background from the swatches or colour picker; pages without a photo background use it. */
    val background: BackgroundColor = BackgroundColor.Paper,
    val preserveHdr: Boolean = true,
    val material: CanvasMaterial = CanvasMaterial.Plain,
    val paperStrength: Double? = null,
) {
    val textureStrength: Double
        get() = (paperStrength ?: 1.0).coerceIn(0.0, 1.0)

    fun backgroundFor(page: CollagePage): BackgroundColor = page.photoBackground?.color ?: background

    fun backdropFor(page: CollagePage): CanvasBackdrop? = page.photoBackground?.backdrop

    val referencedAssets: Set<String>
        get() = (listOf(draft) + stagedPages)
            .flatMap { page -> page.slots.mapNotNull { it.assetId } }
            .toSet()

    fun page(id: String): CollagePage? =
        if (id == draft.id) draft else stagedPages.firstOrNull { it.id == id }

    fun stagedIndexOf(pageId: String): Int? =
        stagedPages.indexOfFirst { it.id == pageId }.takeIf { it >= 0 }

    fun assetAt(address: SlotAddress): String? =
        page(address.pageId)?.slots?.firstOrNull { it.id == address.slotId }?.assetId

    /** A page left without photos also drops the background it derived from them. */
    fun withUpdatedPage(pageId: String, transform: (CollagePage) -> CollagePage): CompositionSnapshot {
        val apply = { page: CollagePage ->
            val next = transform(page)
            if (next.hasPhotos || next.photoBackground == null) next else next.copy(photoBackground = null)
        }
        return if (pageId == draft.id) {
            copy(draft = apply(draft))
        } else {
            val index = stagedPages.indexOfFirst { it.id == pageId }
            if (index < 0) {
                this
            } else {
                val updated = stagedPages.toMutableList()
                updated[index] = apply(updated[index])
                copy(stagedPages = updated)
            }
        }
    }

    fun withAsset(assetId: String?, at: SlotAddress): CompositionSnapshot =
        withUpdatedPage(at.pageId) { page ->
            val index = page.slots.indexOfFirst { it.id == at.slotId }
            if (index < 0) {
                page
            } else {
                val updatedSlots = page.slots.toMutableList()
                updatedSlots[index] = updatedSlots[index].copy(assetId = assetId)
                page.copy(slots = updatedSlots)
            }
        }

    fun withReplacedAssets(mapping: Map<String, String>): CompositionSnapshot {
        fun remap(page: CollagePage): CollagePage = page.copy(
            slots = page.slots.map { slot ->
                val old = slot.assetId
                val replacement = if (old != null) mapping[old] else null
                if (replacement != null) slot.copy(assetId = replacement) else slot
            },
        )
        return copy(
            draft = remap(draft),
            stagedPages = stagedPages.map(::remap),
        )
    }

    fun placementsFor(pageId: String, assetSizes: Map<String, PixelSize>): List<PageLayout.Placement> =
        page(pageId)?.placements(canvas = canvas, arrangement = arrangement, assetSizes = assetSizes) ?: emptyList()
}

data class UndoState(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoActionName: String? = null,
    val redoActionName: String? = null,
)
