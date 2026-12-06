package local.collage.workspace.jpegencoding

import android.graphics.Bitmap

/**
 * Thin JNI bridge to encoder-trimmed MozJPEG 4.1.5 (arm64-v8a, NEON SIMD, 16 KB aligned).
 * Preserved from R8 obfuscation via proguard-rules.pro.
 */
internal object MozJpegNative {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("flm_mozjpeg")
        true
    }.getOrDefault(false)

    @JvmStatic
    external fun encodeBitmap(
        bitmap: Bitmap,
        quality: Int,
        iccProfile: ByteArray?,
    ): ByteArray?
}
