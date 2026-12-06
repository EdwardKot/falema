#ifndef COLLAGE_MOZJPEG_BRIDGE_H
#define COLLAGE_MOZJPEG_BRIDGE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

bool CollageEncodeSDRJPEG(
    const uint8_t *rgbx, size_t width, size_t height, size_t bytesPerRow,
    const uint8_t *icc, unsigned int iccLength, const char *path
);

#endif
