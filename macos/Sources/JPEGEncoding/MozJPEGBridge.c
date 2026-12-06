#include "MozJPEGBridge.h"

#include <setjmp.h>
#include <stdio.h>
#include <stdlib.h>

#include "jpeglib.h"

struct JPEGError {
    struct jpeg_error_mgr manager;
    jmp_buf recovery;
};

struct JPEGWriteState {
    struct jpeg_compress_struct compressor;
    struct JPEGError error;
};

static void jpegWriteError(j_common_ptr compressor) {
    struct JPEGError *error = (struct JPEGError *)compressor->err;
    longjmp(error->recovery, 1);
}

static bool encode(
    struct JPEGWriteState *state, FILE *file,
    const uint8_t *rgbx, size_t width, size_t height, size_t bytesPerRow,
    const uint8_t *icc, unsigned int iccLength
) {
    struct jpeg_compress_struct *jpeg = &state->compressor;
    jpeg->err = jpeg_std_error(&state->error.manager);
    jpeg->err->error_exit = jpegWriteError;
    if (setjmp(state->error.recovery)) {
        return false;
    }

    jpeg_create_compress(jpeg);
    jpeg_stdio_dest(jpeg, file);
    jpeg->image_width = (JDIMENSION)width;
    jpeg->image_height = (JDIMENSION)height;
    jpeg->input_components = 4;
    jpeg->in_color_space = JCS_EXT_RGBX;
    jpeg_c_set_int_param(jpeg, JINT_COMPRESS_PROFILE, JCP_MAX_COMPRESSION);
    jpeg_set_defaults(jpeg);
    jpeg_set_quality(jpeg, 100, TRUE);
    for (int component = 0; component < jpeg->num_components; ++component) {
        jpeg->comp_info[component].h_samp_factor = 1;
        jpeg->comp_info[component].v_samp_factor = 1;
    }

    jpeg_start_compress(jpeg, TRUE);
    jpeg_write_icc_profile(jpeg, icc, iccLength);
    while (jpeg->next_scanline < jpeg->image_height) {
        JSAMPROW row = (JSAMPROW)(rgbx + (size_t)jpeg->next_scanline * bytesPerRow);
        if (jpeg_write_scanlines(jpeg, &row, 1) != 1) {
            return false;
        }
    }
    jpeg_finish_compress(jpeg);
    return true;
}

bool CollageEncodeSDRJPEG(
    const uint8_t *rgbx, size_t width, size_t height, size_t bytesPerRow,
    const uint8_t *icc, unsigned int iccLength, const char *path
) {
    if (!rgbx || !icc || !iccLength || !path || !width || !height ||
        width > JPEG_MAX_DIMENSION || height > JPEG_MAX_DIMENSION || bytesPerRow < width * 4) {
        return false;
    }

    struct JPEGWriteState *state = calloc(1, sizeof(*state));
    if (!state) {
        return false;
    }

    FILE *file = fopen(path, "wb");
    if (!file) {
        free(state);
        return false;
    }

    bool completed = encode(state, file, rgbx, width, height, bytesPerRow, icc, iccLength);
    jpeg_destroy_compress(&state->compressor);
    free(state);
    bool closed = fclose(file) == 0;
    return completed && closed;
}
