package local.collage.workspace.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.layout.PixelSize
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max

data class RasterizedPage(
    val bitmap: Bitmap,
    val isHdr: Boolean,
    val maxHeadroom: Float,
)

/**
 * Full-resolution page rasterizer consuming the exact floating-point PageLayout geometry.
 * Allocates one page at a time, recycles every source bitmap immediately, and preserves
 * Android 17 Ultra HDR / ISO 21496-1 Gainmaps when enabled and present in source photos.
 */
class PageRasterizer(
    private val assetLibrary: AssetLibraryStore,
) {
    suspend fun rasterize(
        page: CollagePage,
        snapshot: CompositionSnapshot,
        assetSizes: Map<String, PixelSize>,
    ): RasterizedPage = withContext(Dispatchers.Default) {
        // Defensive: never allocate beyond the 6144 px working cap even if a stale snapshot slips through.
        @Suppress("NAME_SHADOWING")
        val snapshot = snapshot.copy(canvas = snapshot.canvas.clamped)
        val canvasWidth = snapshot.canvas.width
        val canvasHeight = snapshot.canvas.height

        // Resolve exact sizes before computing final floating-point placements.
        val resolvedSizes = HashMap(assetSizes)
        val decodedSources = LinkedHashMap<String, Bitmap>()

        try {
            val slotAssetIds = page.slots.mapNotNull { it.assetId }.distinct()
            val preliminaryPlacements = page.placements(snapshot.canvas, snapshot.arrangement, resolvedSizes)

            for (assetId in slotAssetIds) {
                coroutineContext.ensureActive()
                val slotMaxEdge = preliminaryPlacements
                    .filterIndexed { idx, _ -> page.slots.getOrNull(idx)?.assetId == assetId }
                    .maxOfOrNull { max(it.slot.width, it.slot.height) }
                    ?: max(canvasWidth, canvasHeight).toDouble()

                val targetMaxSide = ceil(slotMaxEdge * 1.15).toInt()
                    .coerceIn(512, max(canvasWidth, canvasHeight))

                val decoded = decodeForExport(assetId, targetMaxSide)
                    ?: throw IllegalStateException("无法解码照片素材：$assetId")
                decodedSources[assetId] = decoded
                resolvedSizes[assetId] = PixelSize(decoded.width, decoded.height)
            }

            val placements = page.placements(snapshot.canvas, snapshot.arrangement, resolvedSizes)

            val outputBitmap = Bitmap.createBitmap(
                canvasWidth,
                canvasHeight,
                Bitmap.Config.ARGB_8888,
                false,
                ColorSpace.get(ColorSpace.Named.SRGB),
            )
            val canvas = Canvas(outputBitmap)
            val fullBounds = RectF(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())

            // 1. Page background (solid or soft gradient) + procedural paper grain
            CanvasPaper.drawBackground(
                canvas = canvas,
                bounds = fullBounds,
                background = snapshot.backgroundFor(page),
                material = snapshot.material,
                strength = snapshot.textureStrength,
                backdrop = snapshot.backdropFor(page),
                canvasSize = snapshot.canvas,
                lightFrames = snapshot.backdropFor(page)?.lightFrames(page, placements).orEmpty(),
                backdropMaxPixels = BackdropPainter.EXPORT_MAX_PIXELS,
            )

            // 2. Placed full-frame photos using exact floating-point geometry
            val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            var anyHdr = false
            var bestHeadroom = 1f
            var referenceGainmap: Gainmap? = null

            for ((slot, placement) in page.slots.zip(placements)) {
                coroutineContext.ensureActive()
                val assetId = slot.assetId ?: continue
                val src = decodedSources[assetId] ?: continue
                val imageRect = placement.image ?: continue

                val dstRect = RectF(
                    imageRect.minX.toFloat(),
                    imageRect.minY.toFloat(),
                    imageRect.maxX.toFloat(),
                    imageRect.maxY.toFloat(),
                )
                val srcRect = Rect(0, 0, src.width, src.height)
                canvas.drawBitmap(src, srcRect, dstRect, photoPaint)

                if (snapshot.preserveHdr && src.hasGainmap()) {
                    val gm = src.gainmap
                    if (gm != null) {
                        anyHdr = true
                        val maxR = gm.ratioMax.maxOrNull() ?: 1f
                        if (maxR > bestHeadroom) {
                            bestHeadroom = maxR
                            referenceGainmap = gm
                        }
                    }
                }
            }

            // 3. Synthesize page-level Ultra HDR Gainmap when HDR is enabled and present.
            // Re-normalizes every HDR photo into unified [1.0, bestHeadroom] (gamma = 1.0) space
            // and masks SDR occluders back to 1.0x gain so mixed-headroom & free-layout pages stay accurate.
            var producedHdr = false
            if (snapshot.preserveHdr && anyHdr && bestHeadroom > 1.001f && referenceGainmap != null) {
                val gmWidth = max(1, canvasWidth / 2)
                val gmHeight = max(1, canvasHeight / 2)
                val gmScaleX = gmWidth.toFloat() / canvasWidth.toFloat()
                val gmScaleY = gmHeight.toFloat() / canvasHeight.toFloat()

                val gainmapBitmap = Bitmap.createBitmap(gmWidth, gmHeight, Bitmap.Config.ARGB_8888)
                val gmCanvas = Canvas(gainmapBitmap)
                // Black (0) means gain = ratioMin (1.0x SDR) so paper background stays strictly SDR.
                gmCanvas.drawColor(Color.BLACK)
                val sdrMaskPaint = Paint().apply {
                    color = Color.BLACK
                    style = Paint.Style.FILL
                }

                for ((slot, placement) in page.slots.zip(placements)) {
                    val assetId = slot.assetId ?: continue
                    val src = decodedSources[assetId] ?: continue
                    val imageRect = placement.image ?: continue
                    val dstGmRect = RectF(
                        imageRect.minX.toFloat() * gmScaleX,
                        imageRect.minY.toFloat() * gmScaleY,
                        imageRect.maxX.toFloat() * gmScaleX,
                        imageRect.maxY.toFloat() * gmScaleY,
                    )
                    if (!src.hasGainmap()) {
                        // Paint SDR photo region black so an SDR photo stacked over an HDR photo occludes HDR highlights.
                        gmCanvas.drawRect(dstGmRect, sdrMaskPaint)
                        continue
                    }
                    val srcGm = src.gainmap ?: continue
                    val srcGmContent = srcGm.gainmapContents
                    val targetW = max(1, dstGmRect.width().toInt())
                    val targetH = max(1, dstGmRect.height().toInt())

                    val remapped = remapGainmapSlice(
                        srcContent = srcGmContent,
                        srcGainmap = srcGm,
                        targetWidth = targetW,
                        targetHeight = targetH,
                        pageRatioMax = bestHeadroom,
                    )
                    try {
                        gmCanvas.drawBitmap(
                            remapped,
                            Rect(0, 0, remapped.width, remapped.height),
                            dstGmRect,
                            photoPaint,
                        )
                    } finally {
                        if (!remapped.isRecycled) remapped.recycle()
                    }
                }

                val pageGainmap = Gainmap(gainmapBitmap).apply {
                    val ref = referenceGainmap
                    setRatioMin(1f, 1f, 1f)
                    setRatioMax(bestHeadroom, bestHeadroom, bestHeadroom)
                    setGamma(1f, 1f, 1f)
                    setEpsilonSdr(ref.epsilonSdr[0], ref.epsilonSdr[1], ref.epsilonSdr[2])
                    setEpsilonHdr(ref.epsilonHdr[0], ref.epsilonHdr[1], ref.epsilonHdr[2])
                    setMinDisplayRatioForHdrTransition(1f)
                    setDisplayRatioForFullHdr(bestHeadroom)
                }
                outputBitmap.gainmap = pageGainmap
                producedHdr = true
            }

            RasterizedPage(
                bitmap = outputBitmap,
                isHdr = producedHdr,
                maxHeadroom = if (producedHdr) bestHeadroom else 1f,
            )
        } finally {
            decodedSources.values.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    private fun remapGainmapSlice(
        srcContent: Bitmap,
        srcGainmap: Gainmap,
        targetWidth: Int,
        targetHeight: Int,
        pageRatioMax: Float,
    ): Bitmap {
        val scaled = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val scaleCanvas = Canvas(scaled)
        val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        scaleCanvas.drawBitmap(
            srcContent,
            Rect(0, 0, srcContent.width, srcContent.height),
            Rect(0, 0, targetWidth, targetHeight),
            scalePaint,
        )

        val rMin = srcGainmap.ratioMin
        val rMax = srcGainmap.ratioMax
        val gamma = srcGainmap.gamma
        val lutR = HdrGainmapRemap.buildChannelLut(rMin[0], rMax[0], gamma[0], pageRatioMax)
        val lutG = HdrGainmapRemap.buildChannelLut(rMin[1], rMax[1], gamma[1], pageRatioMax)
        val lutB = HdrGainmapRemap.buildChannelLut(rMin[2], rMax[2], gamma[2], pageRatioMax)

        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        for (i in pixels.indices) {
            pixels[i] = HdrGainmapRemap.remapPixel(pixels[i], lutR, lutG, lutB)
        }
        scaled.setPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        return scaled
    }

    private fun decodeForExport(assetId: String, maxSidePx: Int): Bitmap? {
        val source = assetLibrary.createImageDecoderSource(assetId) ?: return null
        return runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSidePx && maxSidePx > 0) {
                    val scale = maxSidePx.toDouble() / longest.toDouble()
                    val w = max(1, (info.size.width * scale).toInt())
                    val h = max(1, (info.size.height * scale).toInt())
                    decoder.setTargetSize(w, h)
                }
            }
        }.getOrNull()
    }
}
