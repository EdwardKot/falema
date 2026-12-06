package local.collage.workspace.imaging

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.layout.PixelSize
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hardware-accelerated preview & thumbnail decode cache with strict byte-size LruCache bounds,
 * consumer ref-counted request deduplication (ported from macOS PreviewImages), EXIF orientation
 * handling, and HDR Gainmap metadata enrichment.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PreviewImageCache(
    private val assetLibrary: AssetLibraryStore,
    hardwareBudgetBytes: Int = 96 * 1024 * 1024,
    softwareBudgetBytes: Int = 12 * 1024 * 1024,
) {
    private data class CacheKey(
        val assetId: String,
        val maxSidePx: Int,
        val software: Boolean,
    )

    private class InFlightEntry(
        val attemptId: Long,
        val deferred: Deferred<Bitmap?>,
        val consumers: MutableSet<Long>,
    )

    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val decodeScope = CoroutineScope(SupervisorJob() + decodeDispatcher)
    private val idGenerator = AtomicLong(1L)
    private val inflightLock = Any()
    private val inflight = HashMap<CacheKey, InFlightEntry>()

    private val hardwareCache = object : LruCache<CacheKey, Bitmap>(hardwareBudgetBytes) {
        override fun sizeOf(key: CacheKey, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private val softwareCache = object : LruCache<CacheKey, Bitmap>(softwareBudgetBytes) {
        override fun sizeOf(key: CacheKey, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    fun getCached(assetId: String, maxSidePx: Int, software: Boolean = false): Bitmap? {
        val key = CacheKey(assetId, maxSidePx, software)
        return if (software) softwareCache.get(key) else hardwareCache.get(key)
    }

    suspend fun load(
        assetId: String,
        maxSidePx: Int,
        software: Boolean = false,
    ): Bitmap? {
        val key = CacheKey(assetId, maxSidePx, software)
        getCached(assetId, maxSidePx, software)?.let { return it }

        val consumerId = idGenerator.getAndIncrement()
        val deferred = synchronized(inflightLock) {
            getCached(assetId, maxSidePx, software)?.let { return it }
            val existing = inflight[key]
            if (existing != null && !existing.deferred.isCancelled) {
                existing.consumers.add(consumerId)
                existing.deferred
            } else {
                val attemptId = idGenerator.getAndIncrement()
                val created = decodeScope.async {
                    try {
                        decodeInternal(assetId = assetId, maxSidePx = maxSidePx, software = software)
                    } finally {
                        synchronized(inflightLock) {
                            if (inflight[key]?.attemptId == attemptId) {
                                inflight.remove(key)
                            }
                        }
                    }
                }
                inflight[key] = InFlightEntry(
                    attemptId = attemptId,
                    deferred = created,
                    consumers = mutableSetOf(consumerId),
                )
                created
            }
        }

        return try {
            deferred.await()
        } finally {
            var toCancel: Deferred<Bitmap?>? = null
            synchronized(inflightLock) {
                val entry = inflight[key]
                if (entry != null && entry.consumers.remove(consumerId) && entry.consumers.isEmpty()) {
                    inflight.remove(key)
                    toCancel = entry.deferred
                }
            }
            toCancel?.cancel()
        }
    }

    fun memoryUsageBytes(): Long =
        hardwareCache.size().toLong() + softwareCache.size().toLong()

    fun cachedImageCount(): Int =
        hardwareCache.snapshot().size + softwareCache.snapshot().size

    fun clear() {
        val toCancel = synchronized(inflightLock) {
            inflight.values.map { it.deferred }.also { inflight.clear() }
        }
        toCancel.forEach { it.cancel() }
        hardwareCache.evictAll()
        softwareCache.evictAll()
    }

    private suspend fun decodeInternal(
        assetId: String,
        maxSidePx: Int,
        software: Boolean,
    ): Bitmap? = withContext(decodeDispatcher) {
        val source = assetLibrary.createImageDecoderSource(assetId) ?: return@withContext null
        var fullWidth = 0
        var fullHeight = 0

        val bitmap = runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                fullWidth = info.size.width
                fullHeight = info.size.height

                decoder.allocator = if (software) {
                    ImageDecoder.ALLOCATOR_SOFTWARE
                } else {
                    ImageDecoder.ALLOCATOR_HARDWARE
                }
                if (software) {
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                }
                decoder.isMutableRequired = false

                val longest = max(fullWidth, fullHeight)
                if (longest > maxSidePx && maxSidePx > 0) {
                    val scale = maxSidePx.toDouble() / longest.toDouble()
                    val targetW = max(1, (fullWidth * scale).roundToInt())
                    val targetH = max(1, (fullHeight * scale).roundToInt())
                    decoder.setTargetSize(targetW, targetH)
                }
            }
        }.getOrNull() ?: return@withContext null

        val isHdr = runCatching { bitmap.hasGainmap() }.getOrDefault(false)
        if (fullWidth > 0 && fullHeight > 0) {
            assetLibrary.updateAssetMetadata(
                assetId = assetId,
                orientedSize = PixelSize(width = fullWidth, height = fullHeight),
                isHdr = isHdr,
            )
        }

        val key = CacheKey(assetId, maxSidePx, software)
        if (software) {
            softwareCache.put(key, bitmap)
        } else {
            hardwareCache.put(key, bitmap)
        }
        bitmap
    }

    companion object {
        const val THUMBNAIL_MAX_PX = 360
        const val CANVAS_PREVIEW_MAX_PX = 1440
        const val ANALYSIS_MAX_PX = 96
    }
}
