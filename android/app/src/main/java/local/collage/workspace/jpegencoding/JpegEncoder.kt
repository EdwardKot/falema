package local.collage.workspace.jpegencoding

import android.content.Context
import android.graphics.Bitmap
import local.collage.workspace.imaging.RasterizedPage
import java.io.OutputStream

enum class OutputDynamicRange(val label: String) {
    Sdr("SDR"),
    UltraHdr("Ultra HDR"),
}

enum class EncoderBackend(val label: String) {
    MozJpeg444("MozJPEG 4:4:4"),
    AndroidUltraHdr("Android Ultra HDR"),
    AndroidSdrFallback("Android JPEG"),
}

data class EncodedPageReport(
    val dynamicRange: OutputDynamicRange,
    val maxHeadroom: Float,
    val backend: EncoderBackend,
)

/**
 * Sole owner of JPEG encoding:
 * - SDR pages use NDK MozJPEG 4.1.5 (quality 100, 4:4:4 chroma, progressive, embedded sRGB ICC),
 *   matching macOS MozJPEGBridge.c pixel-for-pixel in encoding parameters.
 * - Ultra HDR pages (preserving multi-headroom HdrGainmapRemap Gainmap) use Android 17 native
 *   ISO 21496-1 / Ultra HDR Gainmap JPEG encoding.
 */
class JpegEncoder(
    context: Context,
    private val quality: Int = 100,
) {
    private val appContext = context.applicationContext

    private val srgbIccProfile: ByteArray? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching {
            appContext.assets.open(SRGB_ICC_ASSET_PATH).use { it.readBytes() }
        }.getOrNull()
    }

    fun encode(page: RasterizedPage, output: OutputStream): EncodedPageReport {
        val clampedQuality = quality.coerceIn(85, 100)

        // 1. Ultra HDR path when HDR is enabled and page carries a valid Gainmap
        if (page.isHdr && page.bitmap.hasGainmap()) {
            val ok = page.bitmap.compress(Bitmap.CompressFormat.JPEG, clampedQuality, output)
            if (!ok) {
                throw IllegalStateException("Ultra HDR JPEG 编码写出失败")
            }
            return EncodedPageReport(
                dynamicRange = OutputDynamicRange.UltraHdr,
                maxHeadroom = page.maxHeadroom,
                backend = EncoderBackend.AndroidUltraHdr,
            )
        }

        // 2. High-quality SDR path: MozJPEG 4.1.5 (4:4:4 + progressive + trellis + sRGB ICC)
        if (MozJpegNative.isAvailable && page.bitmap.config == Bitmap.Config.ARGB_8888) {
            val encoded = MozJpegNative.encodeBitmap(
                bitmap = page.bitmap,
                quality = clampedQuality,
                iccProfile = srgbIccProfile,
            )
            if (encoded != null && encoded.isNotEmpty()) {
                output.write(encoded)
                return EncodedPageReport(
                    dynamicRange = OutputDynamicRange.Sdr,
                    maxHeadroom = 1f,
                    backend = EncoderBackend.MozJpeg444,
                )
            }
        }

        // 3. Fallback SDR path
        val ok = page.bitmap.compress(Bitmap.CompressFormat.JPEG, clampedQuality, output)
        if (!ok) {
            throw IllegalStateException("JPEG 编码写出失败")
        }
        return EncodedPageReport(
            dynamicRange = OutputDynamicRange.Sdr,
            maxHeadroom = 1f,
            backend = EncoderBackend.AndroidSdrFallback,
        )
    }

    companion object {
        private const val SRGB_ICC_ASSET_PATH = "srgb.icc"
    }
}
