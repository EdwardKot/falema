#!/usr/bin/env bash
set -euo pipefail

# Builds encoder-trimmed MozJPEG 4.1.5 + JNI bridge for Android 17 arm64-v8a
# with 16 KB ELF page alignment, LTO, and ARM64 NEON SIMD acceleration.

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
LOCAL_SDK_DIR=""
if [[ -f "$ANDROID_DIR/local.properties" ]]; then
  LOCAL_SDK_DIR="$(sed -n 's/^sdk\.dir=//p' "$ANDROID_DIR/local.properties" | sed -n '1p')"
fi
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LOCAL_SDK_DIR:-$HOME/Library/Android/sdk}}}"
NDK_DIR="${ANDROID_NDK_HOME:-$SDK_DIR/ndk/30.0.16248370}"
MOZJPEG_SRC="${1:?Usage: $0 <path-to-mozjpeg-4.1.5-source>}"

TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/darwin-x86_64/bin"
CC="$TOOLCHAIN/aarch64-linux-android35-clang"
READELF="$TOOLCHAIN/llvm-readelf"
OBJCOPY="$TOOLCHAIN/llvm-objcopy"
if [[ ! -x "$CC" ]]; then
  printf 'NDK compiler not found. Set ANDROID_NDK_HOME to NDK 30.0.16248370.\n' >&2
  exit 1
fi

WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

GEN_INC="$WORK_DIR/gen_include"
mkdir -p "$GEN_INC/simd/arm"

cat > "$GEN_INC/jconfig.h" <<'EOF'
#define JPEG_LIB_VERSION 62
#define LIBJPEG_TURBO_VERSION 4.1.5
#define LIBJPEG_TURBO_VERSION_NUMBER 4001005
#define C_ARITH_CODING_SUPPORTED 1
#define MEM_SRCDST_SUPPORTED 1
#define WITH_SIMD 1
#define BITS_IN_JSAMPLE 8
EOF

cat > "$GEN_INC/jconfigint.h" <<'EOF'
#define BUILD "20261206"
#undef inline
#define INLINE inline __attribute__((always_inline))
#define THREAD_LOCAL __thread
#define PACKAGE_NAME "mozjpeg"
#define VERSION "4.1.5"
#define SIZEOF_SIZE_T 8
#define HAVE_BUILTIN_CTZL 1
#define FALLTHROUGH __attribute__((fallthrough));
EOF

cat > "$GEN_INC/jversion.h" <<'EOF'
#define JVERSION "6b  27-Mar-1998"
#define JCOPYRIGHT "Copyright (C) 1991-2023 The libjpeg-turbo Project and Mozilla Corporation"
#define JCOPYRIGHT_SHORT "Copyright (C) 2023 The libjpeg-turbo Project and Mozilla Corporation"
EOF

cat > "$GEN_INC/simd/arm/neon-compat.h" <<'EOF'
#define HAVE_VLD1_S16_X3 1
#define HAVE_VLD1_U16_X2 1
#define HAVE_VLD1Q_U8_X4 1
#define BUILTIN_CLZ(x) __builtin_clz(x)
#define BUILTIN_CLZLL(x) __builtin_clzll(x)
#define BUILTIN_BSWAP64(x) __builtin_bswap64(x)
EOF

CFLAGS=(
  -O3
  -fPIC
  -flto=thin
  -ffunction-sections
  -fdata-sections
  -fvisibility=hidden
  -DNEON_INTRINSICS
  -I"$GEN_INC"
  -I"$GEN_INC/simd/arm"
  -I"$MOZJPEG_SRC"
  -I"$MOZJPEG_SRC/simd"
  -I"$MOZJPEG_SRC/simd/arm"
)

# MozJPEG 4.1.5 core + encoder + arm64 NEON SIMD sources (dead code stripped by LTO + gc-sections)
C_SRCS=(
  "$MOZJPEG_SRC/jaricom.c"
  "$MOZJPEG_SRC/jcapimin.c"
  "$MOZJPEG_SRC/jcapistd.c"
  "$MOZJPEG_SRC/jcarith.c"
  "$MOZJPEG_SRC/jccoefct.c"
  "$MOZJPEG_SRC/jccolor.c"
  "$MOZJPEG_SRC/jcdctmgr.c"
  "$MOZJPEG_SRC/jcext.c"
  "$MOZJPEG_SRC/jchuff.c"
  "$MOZJPEG_SRC/jcicc.c"
  "$MOZJPEG_SRC/jcinit.c"
  "$MOZJPEG_SRC/jcmainct.c"
  "$MOZJPEG_SRC/jcmarker.c"
  "$MOZJPEG_SRC/jcmaster.c"
  "$MOZJPEG_SRC/jcomapi.c"
  "$MOZJPEG_SRC/jcparam.c"
  "$MOZJPEG_SRC/jcphuff.c"
  "$MOZJPEG_SRC/jcprepct.c"
  "$MOZJPEG_SRC/jcsample.c"
  "$MOZJPEG_SRC/jdatadst.c"
  "$MOZJPEG_SRC/jerror.c"
  "$MOZJPEG_SRC/jfdctflt.c"
  "$MOZJPEG_SRC/jfdctfst.c"
  "$MOZJPEG_SRC/jfdctint.c"
  "$MOZJPEG_SRC/jmemmgr.c"
  "$MOZJPEG_SRC/jmemnobs.c"
  "$MOZJPEG_SRC/jutils.c"
  "$MOZJPEG_SRC/simd/arm/aarch64/jsimd.c"
  "$MOZJPEG_SRC/simd/arm/aarch64/jchuff-neon.c"
  "$MOZJPEG_SRC/simd/arm/jccolor-neon.c"
  "$MOZJPEG_SRC/simd/arm/jcgray-neon.c"
  "$MOZJPEG_SRC/simd/arm/jcphuff-neon.c"
  "$MOZJPEG_SRC/simd/arm/jcsample-neon.c"
  "$MOZJPEG_SRC/simd/arm/jfdctfst-neon.c"
  "$MOZJPEG_SRC/simd/arm/jfdctint-neon.c"
  "$MOZJPEG_SRC/simd/arm/jquanti-neon.c"
  "$MOZJPEG_SRC/simd/arm/jdcolor-neon.c"
  "$MOZJPEG_SRC/simd/arm/jdmerge-neon.c"
  "$MOZJPEG_SRC/simd/arm/jdsample-neon.c"
  "$MOZJPEG_SRC/simd/arm/jidctfst-neon.c"
  "$MOZJPEG_SRC/simd/arm/jidctint-neon.c"
  "$MOZJPEG_SRC/simd/arm/jidctred-neon.c"
  "$ANDROID_DIR/native/mozjpeg_jni.c"
)

OBJS=()
for src in "${C_SRCS[@]}"; do
  name="$(basename "$src" .c)"
  obj="$WORK_DIR/${name}_$(echo "$src" | md5 | cut -c1-6).o"
  "$CC" "${CFLAGS[@]}" -c "$src" -o "$obj"
  OBJS+=("$obj")
done

# Export ONLY the JNI entrypoint symbol so LTO + gc-sections strips every unused decoder symbol
VERSION_SCRIPT="$WORK_DIR/exports.map"
cat > "$VERSION_SCRIPT" <<'EOF'
{
  global:
    Java_local_collage_workspace_jpegencoding_MozJpegNative_encodeBitmap;
  local:
    *;
};
EOF

OUT_DIR="$ANDROID_DIR/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT_DIR"
OUT_SO="$OUT_DIR/libflm_mozjpeg.so"

"$CC" \
  -shared \
  -flto=thin \
  -Wl,--gc-sections \
  -Wl,--version-script="$VERSION_SCRIPT" \
  -Wl,--strip-all \
  -Wl,-z,max-page-size=16384 \
  -Wl,-z,common-page-size=16384 \
  "${OBJS[@]}" \
  -ljnigraphics \
  -lm \
  -o "$OUT_SO"

# Compiler identification can include local toolchain paths.
"$OBJCOPY" --remove-section=.comment "$OUT_SO"

echo "Built $OUT_SO ($(ls -lh "$OUT_SO" | awk '{print $5}'))"
"$READELF" -l "$OUT_SO" | grep -E "LOAD|Align" | head -n 8
