package local.collage.workspace.composition

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import local.collage.workspace.layout.Arrangement
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageLayout
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PageTemplateDefinition
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sole writable owner of composition state, staged queue, derived usage counts, and undo/redo history.
 * Pure Kotlin (no android.* imports) so every editing invariant is verified by fast JVM unit tests.
 */
class CompositionStore(
    initialSnapshot: CompositionSnapshot = CompositionSnapshot(),
    private val maxHistory: Int = 80,
) {
    enum class AdjustmentKind(val title: String) {
        Spacing("调整间距"),
        PaperStrength("调整纸纹强度"),
        FreeTransform("移动或缩放照片"),
    }

    private data class HistoryEntry(
        val snapshot: CompositionSnapshot,
        val actionName: String,
    )

    private data class ActiveAdjustment(
        val kind: AdjustmentKind,
        val startSnapshot: CompositionSnapshot,
    )

    private val _snapshot = MutableStateFlow(initialSnapshot)
    val snapshot: StateFlow<CompositionSnapshot> = _snapshot.asStateFlow()

    private val _stagedUsage = MutableStateFlow(StagedPhotoUsage.fromPages(initialSnapshot.stagedPages))
    val stagedUsage: StateFlow<StagedPhotoUsage> = _stagedUsage.asStateFlow()

    private val _undoState = MutableStateFlow(UndoState())
    val undoState: StateFlow<UndoState> = _undoState.asStateFlow()

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()
    private var activeAdjustment: ActiveAdjustment? = null

    val current: CompositionSnapshot get() = _snapshot.value

    // region Undo / Redo

    fun undo(): Boolean {
        finishAdjustment()
        val entry = undoStack.removeLastOrNull() ?: return false
        val previousCurrent = _snapshot.value
        redoStack.addLast(HistoryEntry(snapshot = previousCurrent, actionName = entry.actionName))
        applySnapshotInternal(entry.snapshot)
        publishUndoState()
        return true
    }

    fun redo(): Boolean {
        finishAdjustment()
        val entry = redoStack.removeLastOrNull() ?: return false
        val previousCurrent = _snapshot.value
        undoStack.addLast(HistoryEntry(snapshot = previousCurrent, actionName = entry.actionName))
        applySnapshotInternal(entry.snapshot)
        publishUndoState()
        return true
    }

    fun beginAdjustment(kind: AdjustmentKind) {
        if (activeAdjustment?.kind == kind) return
        finishAdjustment()
        activeAdjustment = ActiveAdjustment(kind = kind, startSnapshot = _snapshot.value)
    }

    fun endAdjustment(kind: AdjustmentKind) {
        if (activeAdjustment?.kind == kind) {
            finishAdjustment()
        }
    }

    private fun finishAdjustment() {
        val pending = activeAdjustment ?: return
        activeAdjustment = null
        if (pending.startSnapshot != _snapshot.value) {
            pushUndo(pending.startSnapshot, pending.kind.title)
            publishUndoState()
        }
    }

    // endregion

    // region Preset, Canvas & Background

    fun selectPreset(preset: PublicationPreset) {
        if (preset == current.preset) return
        edit("切换预设") { state ->
            if (preset == PublicationPreset.Custom) {
                state.copy(preset = preset)
            } else {
                state.copy(
                    preset = preset,
                    canvas = preset.defaultCanvas,
                    arrangement = preset.defaultArrangement,
                )
            }
        }
    }

    fun setCanvasWidth(width: Int) {
        edit("调整输出尺寸") { state ->
            val nextCanvas = if (state.preset == PublicationPreset.Custom) {
                PixelSize(width = width, height = state.canvas.height).clamped
            } else {
                state.preset.canvasForWidth(width)
            }
            state.copy(canvas = nextCanvas)
        }
    }

    fun setCanvasHeight(height: Int) {
        if (current.preset != PublicationPreset.Custom) return
        edit("调整输出尺寸") { state ->
            state.copy(canvas = PixelSize(width = state.canvas.width, height = height).clamped)
        }
    }

    fun applyCustomPreset(
        canvas: PixelSize,
        arrangement: Arrangement,
        background: BackgroundColor,
        material: CanvasMaterial,
        paperStrength: Double?,
    ) {
        edit("应用自定义预设") { state ->
            state.copy(
                preset = PublicationPreset.Custom,
                canvas = canvas.clamped,
                arrangement = arrangement,
                background = background.clamped(),
                material = material,
                paperStrength = paperStrength?.coerceIn(0.0, 1.0)?.takeUnless { it == 1.0 },
            )
        }
    }

    fun fitCanvasToPhoto(photo: PixelSize) {
        if (photo.width <= 0 || photo.height <= 0) return
        val scale = min(1.0, 6144.0 / max(photo.width, photo.height).toDouble())
        edit("画布适应照片") { state ->
            state.copy(
                preset = PublicationPreset.Custom,
                canvas = PixelSize(
                    width = (photo.width.toDouble() * scale).roundToInt(),
                    height = (photo.height.toDouble() * scale).roundToInt(),
                ).clamped,
                arrangement = Arrangement(topInset = 0.0, bottomInset = 0.0, gap = 0.0),
            )
        }
    }

    fun setSpacing(edge: SpacingEdge, pixels: Double) {
        if (!pixels.isFinite()) return
        val canvasHeight = current.canvas.height.toDouble().coerceAtLeast(1.0)
        val normalized = (pixels / canvasHeight).coerceIn(0.0, PageLayout.MAX_SPACING)
        val nextArrangement = when (edge) {
            SpacingEdge.Top -> current.arrangement.copy(topInset = normalized)
            SpacingEdge.Gap -> current.arrangement.copy(gap = normalized)
            SpacingEdge.Bottom -> current.arrangement.copy(bottomInset = normalized)
        }
        val next = current.copy(arrangement = nextArrangement)
        if (activeAdjustment?.kind == AdjustmentKind.Spacing) {
            applySnapshotInternal(next)
        } else {
            commit(next, AdjustmentKind.Spacing.title)
        }
    }

    /** Sets the base background and drops [pageId]'s photo-derived one so the choice shows at once. */
    fun setBackground(color: BackgroundColor, pageId: String) {
        edit("背景色") { state ->
            state.copy(background = color.clamped())
                .withUpdatedPage(pageId) { it.copy(photoBackground = null) }
        }
    }

    /** Gives one page a background derived from its own photos (eyedropper or 智能填充). */
    fun setPhotoBackground(background: PhotoBackground, pageId: String) {
        if (!background.isValid || current.page(pageId)?.hasPhotos != true) return
        edit(if (background.backdrop == null) "取色背景" else "智能填充") { state ->
            state.withUpdatedPage(pageId) { it.copy(photoBackground = background) }
        }
    }

    fun setMaterial(material: CanvasMaterial) {
        edit("画布材质") { it.copy(material = material) }
    }

    fun setTextureStrength(value: Double) {
        if (!value.isFinite()) return
        val strength = value.coerceIn(0.0, 1.0)
        val next = current.copy(paperStrength = if (strength == 1.0) null else strength)
        if (activeAdjustment?.kind == AdjustmentKind.PaperStrength) {
            applySnapshotInternal(next)
        } else {
            commit(next, AdjustmentKind.PaperStrength.title)
        }
    }

    fun setPreserveHdr(enabled: Boolean) {
        edit("设置 HDR 输出") { it.copy(preserveHdr = enabled) }
    }

    // endregion

    // region Template, Slots & Free Layout

    fun setTemplate(template: PageTemplate, pageId: String): Boolean {
        val page = current.page(pageId) ?: return false
        val occupied = page.slots.filter { it.assetId != null }
        if (occupied.size > template.slotLimit) return false

        val currentPlacements = page.placements(current.canvas, current.arrangement, emptyMap())
        edit("切换版式") { state ->
            state.withUpdatedPage(pageId) { target ->
                var slots = target.slots
                if (slots.size > template.slotLimit) {
                    val emptySlots = slots.filter { it.assetId == null }
                        .take(template.slotLimit - occupied.size)
                    slots = occupied + emptySlots
                }
                while (slots.size < template.initialCount) {
                    slots = slots + PhotoSlot()
                }
                if (template == PageTemplate.Free) {
                    slots = slots.map { slot ->
                        if (slot.freeFrame != null) {
                            slot
                        } else {
                            val guide = currentPlacements.firstOrNull { it.id == slot.id }?.guide
                            if (guide != null) {
                                slot.copy(freeFrame = FreePhotoFrame.fromRect(guide, state.canvas))
                            } else {
                                slot
                            }
                        }
                    }
                }
                target.copy(template = template, slots = slots)
            }
        }
        return true
    }

    fun addSlot(pageId: String): String? {
        val page = current.page(pageId) ?: return null
        if (page.slots.size >= page.template.slotLimit) return null
        val frame = if (page.template == PageTemplate.Free) {
            freeFrameNear(
                normX = 0.56,
                normY = 0.56,
                photo = PixelSize(4, 3),
                canvas = current.canvas,
            )
        } else {
            null
        }
        val newSlot = PhotoSlot(freeFrame = frame)
        edit("添加照片位") { state ->
            state.withUpdatedPage(pageId) { target ->
                if (target.slots.size >= target.template.slotLimit) target
                else target.copy(slots = target.slots + newSlot)
            }
        }
        return newSlot.id
    }

    fun removeSlot(slotId: String, pageId: String) {
        edit("删除照片位") { state ->
            state.withUpdatedPage(pageId) { target ->
                if (target.slots.size <= target.template.initialCount) target
                else target.copy(slots = target.slots.filterNot { it.id == slotId })
            }
        }
    }

    fun placeInFreeSpace(
        assetId: String,
        assetSize: PixelSize,
        normX: Double,
        normY: Double,
        pageId: String,
    ) {
        val expected = current.page(pageId) ?: return
        if (expected.template != PageTemplate.Free) return
        val frame = freeFrameNear(normX, normY, assetSize, current.canvas)
        edit("在画布放置照片") { state ->
            state.withUpdatedPage(pageId) { target ->
                val emptyIdx = target.slots.indexOfFirst { it.assetId == null }
                if (emptyIdx >= 0) {
                    val updated = target.slots.toMutableList()
                    updated[emptyIdx] = updated[emptyIdx].copy(assetId = assetId, freeFrame = frame)
                    target.copy(slots = updated)
                } else if (target.slots.size < target.template.slotLimit) {
                    target.copy(slots = target.slots + PhotoSlot(assetId = assetId, freeFrame = frame))
                } else {
                    target
                }
            }
        }
    }

    fun setFreeFrame(
        frame: FreePhotoFrame,
        pageId: String,
        slotId: String,
    ) {
        if (!frame.isValid) return
        val page = current.page(pageId) ?: return
        if (page.template != PageTemplate.Free) return
        val next = current.withUpdatedPage(pageId) { target ->
            val idx = target.slots.indexOfFirst { it.id == slotId }
            if (idx < 0) target else {
                val updated = target.slots.toMutableList()
                updated[idx] = updated[idx].copy(freeFrame = frame)
                target.copy(slots = updated)
            }
        }
        if (activeAdjustment?.kind == AdjustmentKind.FreeTransform) {
            applySnapshotInternal(next)
        } else {
            commit(next, AdjustmentKind.FreeTransform.title)
        }
    }

    fun applyFrames(frames: Map<String, FreePhotoFrame>, pageId: String, actionName: String) {
        val page = current.page(pageId) ?: return
        if (page.template != PageTemplate.Free || frames.isEmpty()) return
        if (!frames.values.all { it.isValid }) return
        val slotIds = page.slots.mapTo(HashSet()) { it.id }
        if (!slotIds.containsAll(frames.keys)) return
        edit(actionName) { state ->
            state.withUpdatedPage(pageId) { target ->
                target.copy(
                    slots = target.slots.map { slot ->
                        val nextFrame = frames[slot.id]
                        if (nextFrame != null) slot.copy(freeFrame = nextFrame) else slot
                    },
                )
            }
        }
    }

    fun moveLayer(slotId: String, pageId: String, toFront: Boolean) {
        val page = current.page(pageId) ?: return
        if (page.template != PageTemplate.Free) return
        val placements = page.placements(current.canvas, current.arrangement, emptyMap())
        val canvas = current.canvas
        edit("调整叠放顺序") { state ->
            state.withUpdatedPage(pageId) { target ->
                val materialized = target.slots.map { slot ->
                    if (slot.freeFrame != null) slot else {
                        val rect = placements.firstOrNull { it.id == slot.id }?.slot
                        if (rect != null) slot.copy(freeFrame = FreePhotoFrame.fromRect(rect, canvas)) else slot
                    }
                }.toMutableList()
                val idx = materialized.indexOfFirst { it.id == slotId }
                if (idx < 0) return@withUpdatedPage target
                val item = materialized.removeAt(idx)
                materialized.add(if (toFront) materialized.size else 0, item)
                target.copy(slots = materialized)
            }
        }
    }

    /**
     * Rearranges the page to [definition]. An imported template's [canvas] also sets the canvas
     * proportion and base background, all as one undoable step.
     */
    fun applyPageTemplate(definition: PageTemplateDefinition, pageId: String, canvas: TemplateCanvas? = null): Boolean {
        val page = current.page(pageId) ?: return false
        if (!definition.isValid || canvas?.isValid == false) return false
        val placedCount = page.slots.count { it.assetId != null }
        if (placedCount > definition.frames.size) return false

        val keptPrefix = page.slots.take(definition.frames.size)
        val fitsInPlace = keptPrefix.count { it.assetId != null } == placedCount
        val reusable = if (fitsInPlace) keptPrefix else page.slots.filter { it.assetId != null }

        edit(if (canvas == null) "应用版式模板" else "应用版式") { state ->
            (canvas?.let(state::withCanvas) ?: state).withUpdatedPage(pageId) { target ->
                val nextSlots = definition.frames.mapIndexed { index, frame ->
                    val base = reusable.getOrNull(index) ?: PhotoSlot()
                    base.copy(freeFrame = frame)
                }
                target.copy(
                    template = definition.layout,
                    slots = nextSlots,
                    photoBackground = if (canvas?.background != null) null else target.photoBackground,
                )
            }
        }
        return true
    }

    // endregion

    // region Photo Placement, Cross-Page Swap, Pairing & Staging

    fun place(assetId: String?, pageId: String, slotId: String) {
        edit(if (assetId == null) "移除照片" else "放置照片") { state ->
            state.withAsset(assetId, SlotAddress(pageId, slotId))
        }
    }

    fun swap(source: SlotAddress, destination: SlotAddress): Boolean {
        if (source == destination) return false
        val sourcePhoto = current.assetAt(source) ?: return false
        val destPage = current.page(destination.pageId) ?: return false
        if (destPage.slots.none { it.id == destination.slotId }) return false
        val destPhoto = current.assetAt(destination)

        edit("交换照片") { state ->
            state
                .withAsset(destPhoto, source)
                .withAsset(sourcePhoto, destination)
        }
        return true
    }

    /** A new set of photos starts on the base background, never on the previous set's colours. */
    fun applyPair(photos: Map<String, String>, pageId: String, actionName: String) {
        if (photos.isEmpty()) return
        edit(actionName) { state ->
            state.withUpdatedPage(pageId) { target ->
                target.copy(
                    photoBackground = null,
                    slots = target.slots.map { slot ->
                        val nextAsset = photos[slot.id]
                        if (nextAsset != null) slot.copy(assetId = nextAsset) else slot
                    },
                )
            }
        }
    }

    fun clearPage(pageId: String) {
        edit("清空画布") { state ->
            state.withUpdatedPage(pageId) { target ->
                target.copy(slots = target.slots.map { it.copy(assetId = null) })
            }
        }
    }

    fun stageDraft(): Boolean {
        if (!current.draft.isComplete) return false
        edit("加入待渲染") { state ->
            val nextDraft = CollagePage(
                slots = state.draft.slots.map { PhotoSlot(freeFrame = it.freeFrame) },
                template = state.draft.template,
            )
            state.copy(
                stagedPages = state.stagedPages + state.draft,
                draft = nextDraft,
            )
        }
        return true
    }

    fun deleteStagedPage(pageId: String) {
        edit("删除拼图") { state ->
            state.copy(stagedPages = state.stagedPages.filterNot { it.id == pageId })
        }
    }

    fun moveStagedPage(pageId: String, offset: Int) {
        val index = current.stagedPages.indexOfFirst { it.id == pageId }
        val targetIndex = index + offset
        if (index < 0 || targetIndex !in current.stagedPages.indices) return
        edit("调整渲染顺序") { state ->
            val list = state.stagedPages.toMutableList()
            val moved = list.removeAt(index)
            list.add(targetIndex, moved)
            state.copy(stagedPages = list)
        }
    }

    fun clearStaging() {
        if (current.stagedPages.isEmpty()) return
        edit("清空待渲染") { it.copy(stagedPages = emptyList()) }
    }

    fun relinkAssets(replacements: Map<String, String>) {
        if (replacements.isEmpty()) return
        edit("重新定位照片") { it.withReplacedAssets(replacements) }
    }

    fun installProject(project: CompositionSnapshot) {
        activeAdjustment = null
        undoStack.clear()
        redoStack.clear()
        applySnapshotInternal(project)
        publishUndoState()
    }

    // endregion

    // region Internals

    private fun edit(actionName: String, change: (CompositionSnapshot) -> CompositionSnapshot) {
        finishAdjustment()
        val next = change(_snapshot.value)
        commit(next, actionName)
    }

    private fun commit(next: CompositionSnapshot, actionName: String) {
        val prev = _snapshot.value
        if (next == prev) return
        pushUndo(prev, actionName)
        applySnapshotInternal(next)
        publishUndoState()
    }

    private fun pushUndo(previous: CompositionSnapshot, actionName: String) {
        undoStack.addLast(HistoryEntry(snapshot = previous, actionName = actionName))
        while (undoStack.size > maxHistory) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    private fun applySnapshotInternal(next: CompositionSnapshot) {
        val prevPages = _snapshot.value.stagedPages
        _snapshot.value = next
        if (next.stagedPages != prevPages) {
            _stagedUsage.value = StagedPhotoUsage.fromPages(next.stagedPages)
        }
    }

    private fun publishUndoState() {
        _undoState.value = UndoState(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            undoActionName = undoStack.lastOrNull()?.actionName,
            redoActionName = redoStack.lastOrNull()?.actionName,
        )
    }

    private fun freeFrameNear(
        normX: Double,
        normY: Double,
        photo: PixelSize,
        canvas: PixelSize,
    ): FreePhotoFrame {
        val maxW = canvas.width.toDouble() * 0.46
        val maxH = canvas.height.toDouble() * 0.46
        val safeW = photo.width.coerceAtLeast(1).toDouble()
        val safeH = photo.height.coerceAtLeast(1).toDouble()
        val scale = min(maxW / safeW, maxH / safeH)
        val width = safeW * scale
        val height = safeH * scale
        val x = (normX * canvas.width.toDouble() - width / 2.0)
            .coerceIn(0.0, max(0.0, canvas.width.toDouble() - width))
        val y = (normY * canvas.height.toDouble() - height / 2.0)
            .coerceIn(0.0, max(0.0, canvas.height.toDouble() - height))
        return FreePhotoFrame.fromRect(RectD(x, y, width, height), canvas)
    }

    // endregion
}
