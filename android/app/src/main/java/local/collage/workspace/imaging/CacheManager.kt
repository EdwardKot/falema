package local.collage.workspace.imaging

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import local.collage.workspace.colorassist.ColorAssistEngine
import java.io.File

data class CacheUsageSnapshot(
    val memoryImageBytes: Long = 0L,
    val memoryImageCount: Int = 0,
    val colorProfileCount: Int = 0,
    val diskCacheBytes: Long = 0L,
    val isCleaning: Boolean = false,
)

/**
 * Sole owner of inspecting and clearing transient runtime caches (in-memory thumbnail/preview
 * buffers, color analysis profiles, and app cacheDir / externalCacheDir).
 * Never touches user presets, page templates, or saved project data in filesDir.
 */
class CacheManager(
    context: Context,
    private val imageCache: PreviewImageCache,
    private val colorAssist: ColorAssistEngine,
) {
    private val appContext = context.applicationContext

    private val _usage = MutableStateFlow(CacheUsageSnapshot())
    val usage: StateFlow<CacheUsageSnapshot> = _usage.asStateFlow()

    suspend fun refreshUsage(): CacheUsageSnapshot = withContext(Dispatchers.IO) {
        val diskBytes = directoryBytes(appContext.cacheDir) +
            (appContext.externalCacheDir?.let(::directoryBytes) ?: 0L)
        val snap = CacheUsageSnapshot(
            memoryImageBytes = imageCache.memoryUsageBytes(),
            memoryImageCount = imageCache.cachedImageCount(),
            colorProfileCount = colorAssist.cachedProfileCount(),
            diskCacheBytes = diskBytes,
            isCleaning = false,
        )
        _usage.value = snap
        snap
    }

    suspend fun clearAllCaches(): CacheUsageSnapshot = withContext(Dispatchers.IO) {
        _usage.value = _usage.value.copy(isCleaning = true)
        imageCache.clear()
        colorAssist.clear()
        deleteChildren(appContext.cacheDir)
        appContext.externalCacheDir?.let(::deleteChildren)
        refreshUsage()
    }

    private fun directoryBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) directoryBytes(child) else child.length()
        }
        return total
    }

    private fun deleteChildren(dir: File?) {
        if (dir == null || !dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }
}
