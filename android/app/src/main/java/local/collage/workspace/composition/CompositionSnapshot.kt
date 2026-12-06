package local.collage.workspace.composition

import kotlinx.serialization.Serializable
import local.collage.workspace.layout.Arrangement
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageLayout
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PixelSize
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
) {
    val isComplete: Boolean
        get() = slots.isNotEmpty() && slots.all { it.assetId != null }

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
    val background: BackgroundColor = BackgroundColor.Paper,
    val preserveHdr: Boolean = true,
    val material: CanvasMaterial = CanvasMaterial.Plain,
    val paperStrength: Double? = null,
) {
    val textureStrength: Double
        get() = (paperStrength ?: 1.0).coerceIn(0.0, 1.0)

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

    fun withUpdatedPage(pageId: String, transform: (CollagePage) -> CollagePage): CompositionSnapshot =
        if (pageId == draft.id) {
            copy(draft = transform(draft))
        } else {
            val index = stagedPages.indexOfFirst { it.id == pageId }
            if (index < 0) {
                this
            } else {
                val updated = stagedPages.toMutableList()
                updated[index] = transform(updated[index])
                copy(stagedPages = updated)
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
