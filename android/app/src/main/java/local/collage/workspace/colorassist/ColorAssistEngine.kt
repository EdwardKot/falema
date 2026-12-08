package local.collage.workspace.colorassist

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.layout.RectD
import local.collage.workspace.pairingassist.NearDuplicate
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Sole owner of photo color profiling, the tone-on-tone backdrop,
 * and canvas eyedropper pixel sampling.
 */
class ColorAssistEngine(
    private val imageCache: PreviewImageCache,
) {
    data class Contribution(
        val assetId: String,
        val area: Double,
        /** The photo's frame on the canvas (pixels, top-left origin); with it 智能填充 adds edge light. */
        val frame: RectD? = null,
    )

    private val profileCache = ConcurrentHashMap<String, SoftBackgroundMath.PhotoProfile>()
    private val signatureCache = ConcurrentHashMap<String, NearDuplicate.Signature>()

    /** Near-duplicate signature computed alongside [profileOf] from the same 48 × 48 pixels. */
    fun signatureOf(assetId: String): NearDuplicate.Signature? = signatureCache[assetId]

    fun cachedProfileCount(): Int = profileCache.size

    fun hasProfile(assetId: String): Boolean = profileCache.containsKey(assetId)

    fun clear() {
        profileCache.clear()
        signatureCache.clear()
    }

    suspend fun profileOf(assetId: String): SoftBackgroundMath.PhotoProfile? {
        profileCache[assetId]?.let { return it }
        val bitmap = imageCache.load(
            assetId = assetId,
            maxSidePx = PreviewImageCache.ANALYSIS_MAX_PX,
            software = true,
        ) ?: return null
        coroutineContext.ensureActive()

        val (profile, signature) = withContext(Dispatchers.Default) {
            val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
            val analysis = try {
                val pixels = IntArray(48 * 48)
                scaled.getPixels(pixels, 0, 48, 0, 0, 48, 48)
                SoftBackgroundMath.analyzeArgbPixels(pixels) to NearDuplicate.signature(pixels, 48, 48)
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) {
                    scaled.recycle()
                }
            }
            // Edge strips need the photo's real aspect, so they come from a second 96 px thumbnail.
            val (edgeW, edgeH) = EdgeStrips.thumbnailSize(bitmap.width, bitmap.height)
            val edgeBitmap = Bitmap.createScaledBitmap(bitmap, edgeW, edgeH, true)
            val edges = try {
                val pixels = IntArray(edgeW * edgeH)
                edgeBitmap.getPixels(pixels, 0, edgeW, 0, 0, edgeW, edgeH)
                EdgeStrips.sample(pixels, edgeW, edgeH)
            } finally {
                if (edgeBitmap !== bitmap && !edgeBitmap.isRecycled) {
                    edgeBitmap.recycle()
                }
            }
            analysis.first?.copy(edges = edges) to analysis.second
        }
        if (profile == null) return null

        if (profileCache.size >= 1024) {
            profileCache.clear()
            signatureCache.clear()
        }
        profileCache[assetId] = profile
        signature?.let { signatureCache[assetId] = it }
        return profile
    }

    /** Tone-on-tone gallery mat for the placed photos; `null` if any photo cannot be read. */
    suspend fun adaptiveBackdrop(
        contributions: List<Contribution>,
        flipped: Boolean,
        canvas: PixelSize? = null,
    ): SoftBackgroundMath.BackdropResult? {
        if (contributions.isEmpty()) return null
        val weighted = ArrayList<SoftBackgroundMath.WeightedProfile>(contributions.size)
        for (item in contributions) {
            coroutineContext.ensureActive()
            val profile = profileOf(item.assetId) ?: return null
            weighted.add(SoftBackgroundMath.WeightedProfile(profile = profile, area = item.area))
        }
        val placements = contributions.map { item ->
            item.frame?.let { SoftBackgroundMath.LightPlacement(photo = item.assetId, frame = it) }
        }
        return SoftBackgroundMath.adaptiveBackdrop(weighted, flipped, placements, canvas)
    }

    /**
     * Samples a single pixel area (3x3 average) from the software preview bitmap using normalized [0, 1] coordinates.
     */
    suspend fun samplePixel(assetId: String, normX: Double, normY: Double): BackgroundColor? {
        val bitmap = imageCache.load(
            assetId = assetId,
            maxSidePx = 720,
            software = true,
        ) ?: return null
        coroutineContext.ensureActive()

        return withContext(Dispatchers.Default) {
            val cx = (normX * (bitmap.width - 1)).toInt().coerceIn(0, bitmap.width - 1)
            val cy = (normY * (bitmap.height - 1)).toInt().coerceIn(0, bitmap.height - 1)
            var rSum = 0.0
            var gSum = 0.0
            var bSum = 0.0
            var count = 0
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val px = (cx + dx).coerceIn(0, bitmap.width - 1)
                    val py = (cy + dy).coerceIn(0, bitmap.height - 1)
                    val c = bitmap.getPixel(px, py)
                    rSum += Color.red(c) / 255.0
                    gSum += Color.green(c) / 255.0
                    bSum += Color.blue(c) / 255.0
                    count++
                }
            }
            if (count == 0) null else BackgroundColor(rSum / count, gSum / count, bSum / count)
        }
    }
}
