package local.collage.workspace.colorassist

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.imaging.PreviewImageCache
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Sole owner of photo color profiling, area-weighted muted background generation,
 * and canvas eyedropper pixel sampling.
 */
class ColorAssistEngine(
    private val imageCache: PreviewImageCache,
) {
    data class Contribution(
        val assetId: String,
        val area: Double,
    )

    private val profileCache = ConcurrentHashMap<String, SoftBackgroundMath.PhotoProfile>()

    fun cachedProfileCount(): Int = profileCache.size

    fun clear() {
        profileCache.clear()
    }

    suspend fun profileOf(assetId: String): SoftBackgroundMath.PhotoProfile? {
        profileCache[assetId]?.let { return it }
        val bitmap = imageCache.load(
            assetId = assetId,
            maxSidePx = PreviewImageCache.ANALYSIS_MAX_PX,
            software = true,
        ) ?: return null
        coroutineContext.ensureActive()

        val profile = withContext(Dispatchers.Default) {
            val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
            try {
                val pixels = IntArray(48 * 48)
                scaled.getPixels(pixels, 0, 48, 0, 0, 48, 48)
                SoftBackgroundMath.analyzeArgbPixels(pixels)
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) {
                    scaled.recycle()
                }
            }
        } ?: return null

        if (profileCache.size >= 512) {
            profileCache.clear()
        }
        profileCache[assetId] = profile
        return profile
    }

    suspend fun mutedBackground(contributions: List<Contribution>): BackgroundColor? {
        if (contributions.isEmpty()) return null
        val weighted = ArrayList<SoftBackgroundMath.WeightedProfile>(contributions.size)
        for (item in contributions) {
            coroutineContext.ensureActive()
            val profile = profileOf(item.assetId) ?: continue
            weighted.add(SoftBackgroundMath.WeightedProfile(profile = profile, area = item.area))
        }
        return SoftBackgroundMath.softBackground(weighted)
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
