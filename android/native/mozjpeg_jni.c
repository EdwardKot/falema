#include <android/bitmap.h>
#include <jni.h>
#include <setjmp.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

#include "jpeglib.h"

struct FlmJpegError {
    struct jpeg_error_mgr manager;
    jmp_buf recovery;
};

static void flm_jpeg_error_exit(j_common_ptr cinfo) {
    struct FlmJpegError *err = (struct FlmJpegError *)cinfo->err;
    longjmp(err->recovery, 1);
}

/**
 * Encodes an Android ARGB_8888 Bitmap directly via zero-copy AndroidBitmap_lockPixels
 * using MozJPEG 4.1.5 with exact macOS parity:
 * - JCP_MAX_COMPRESSION (progressive scans + trellis quantization + Huffman optimization)
 * - 4:4:4 chroma subsampling (h_samp_factor = 1, v_samp_factor = 1)
 * - Embedded sRGB ICC profile when supplied
 */
JNIEXPORT jbyteArray JNICALL
Java_local_collage_workspace_jpegencoding_MozJpegNative_encodeBitmap(
    JNIEnv *env,
    jclass clazz,
    jobject bitmap,
    jint quality,
    jbyteArray iccProfile
) {
    (void)clazz;
    if (bitmap == NULL) {
        return NULL;
    }

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return NULL;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        info.width == 0 || info.height == 0 ||
        info.width > JPEG_MAX_DIMENSION || info.height > JPEG_MAX_DIMENSION ||
        info.stride < info.width * 4) {
        return NULL;
    }

    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || pixels == NULL) {
        return NULL;
    }

    jbyte *iccBytes = NULL;
    jsize iccLen = 0;
    if (iccProfile != NULL) {
        iccLen = (*env)->GetArrayLength(env, iccProfile);
        if (iccLen > 0) {
            iccBytes = (*env)->GetByteArrayElements(env, iccProfile, NULL);
        }
    }

    struct jpeg_compress_struct cinfo;
    struct FlmJpegError jerr;
    unsigned char *outBuffer = NULL;
    unsigned long outSize = 0;
    jbyteArray result = NULL;

    cinfo.err = jpeg_std_error(&jerr.manager);
    jerr.manager.error_exit = flm_jpeg_error_exit;

    if (setjmp(jerr.recovery) == 0) {
        jpeg_create_compress(&cinfo);
        jpeg_mem_dest(&cinfo, &outBuffer, &outSize);

        cinfo.image_width = (JDIMENSION)info.width;
        cinfo.image_height = (JDIMENSION)info.height;
        cinfo.input_components = 4;
        cinfo.in_color_space = JCS_EXT_RGBX;

        int clampedQuality = quality < 85 ? 85 : (quality > 100 ? 100 : quality);
        jpeg_c_set_int_param(&cinfo, JINT_COMPRESS_PROFILE, JCP_MAX_COMPRESSION);
        jpeg_set_defaults(&cinfo);
        jpeg_set_quality(&cinfo, clampedQuality, TRUE);

        // Enforce 4:4:4 chroma subsampling (matching macOS MozJPEGBridge.c)
        for (int comp = 0; comp < cinfo.num_components; ++comp) {
            cinfo.comp_info[comp].h_samp_factor = 1;
            cinfo.comp_info[comp].v_samp_factor = 1;
        }

        jpeg_start_compress(&cinfo, TRUE);

        if (iccBytes != NULL && iccLen > 0) {
            jpeg_write_icc_profile(&cinfo, (const JOCTET *)iccBytes, (unsigned int)iccLen);
        }

        const uint8_t *base = (const uint8_t *)pixels;
        while (cinfo.next_scanline < cinfo.image_height) {
            JSAMPROW row = (JSAMPROW)(base + (size_t)cinfo.next_scanline * (size_t)info.stride);
            if (jpeg_write_scanlines(&cinfo, &row, 1) != 1) {
                break;
            }
        }

        if (cinfo.next_scanline == cinfo.image_height) {
            jpeg_finish_compress(&cinfo);
            if (outBuffer != NULL && outSize > 0 && outSize <= 0x7fffffffUL) {
                result = (*env)->NewByteArray(env, (jsize)outSize);
                if (result != NULL) {
                    (*env)->SetByteArrayRegion(env, result, 0, (jsize)outSize, (const jbyte *)outBuffer);
                }
            }
        }
    }

    jpeg_destroy_compress(&cinfo);
    if (outBuffer != NULL) {
        free(outBuffer);
    }
    if (iccBytes != NULL) {
        (*env)->ReleaseByteArrayElements(env, iccProfile, iccBytes, JNI_ABORT);
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return result;
}
