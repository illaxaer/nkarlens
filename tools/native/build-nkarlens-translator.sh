#!/usr/bin/env bash
set -euo pipefail

# Build the small JNI wrapper that connects Kotlin to CTranslate2 + SentencePiece.
#
# Prerequisites:
#   - CTranslate2 built for Android arm64-v8a (see build-ctranslate2-android.sh)
#   - SentencePiece built for Android arm64-v8a (see build-sentencepiece-android.sh)
#
# All paths can be overridden with environment variables.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
NDK="${NDK:-/home/o/android-sdk/ndk/27.0.12077973}"
CT2_SRC="${CT2_SRC:-/tmp/opencode/ct2-android/CTranslate2}"
CT2_BUILD="${CT2_BUILD:-/tmp/opencode/ct2-android/build-ct2}"
SPM_SRC="${SPM_SRC:-/tmp/opencode/ct2-android/sentencepiece}"
SPM_BUILD="${SPM_BUILD:-/tmp/opencode/ct2-android/build-sp}"
ABSL_INCLUDE="${ABSL_INCLUDE:-$SPM_BUILD/_deps/abseil-cpp-src}"
INSTALL_DIR="${INSTALL_DIR:-/tmp/opencode/ct2-android/install}"
JNI_BUILD="${JNI_BUILD:-/tmp/opencode/ct2-android/build-nkarlens-translator}"
JNI_OUT="$ROOT_DIR/app/src/main/jniLibs/arm64-v8a"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"

find_first() {
    for candidate in "$@"; do
        if [[ -f "$candidate" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

CT2_LIBRARY="$(find_first \
    "$CT2_BUILD/libctranslate2.so" \
    "$INSTALL_DIR/lib/libctranslate2.so")" || {
    echo "libctranslate2.so not found; build CTranslate2 first" >&2
    exit 1
}

SPM_LIBRARY="$(find_first \
    "$SPM_BUILD/src/libsentencepiece.so" \
    "$SPM_BUILD/libsentencepiece.so" \
    "$INSTALL_DIR/lib/libsentencepiece.so")" || {
    echo "libsentencepiece.so not found; build SentencePiece first" >&2
    exit 1
}

if [[ ! -f "$CT2_SRC/include/ctranslate2/translator.h" ]]; then
    echo "CTranslate2 headers not found at $CT2_SRC/include" >&2
    exit 1
fi
if [[ ! -f "$SPM_SRC/src/sentencepiece_processor.h" ]]; then
    echo "SentencePiece headers not found at $SPM_SRC/src" >&2
    exit 1
fi
if [[ ! -d "$ABSL_INCLUDE/absl" ]]; then
    echo "Abseil headers not found at $ABSL_INCLUDE" >&2
    exit 1
fi

cmake -S "$ROOT_DIR/app/src/main/cpp" -B "$JNI_BUILD" \
    -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release \
    -DCT2_INCLUDE_DIR="$CT2_SRC/include" \
    -DCT2_LIBRARY="$CT2_LIBRARY" \
    -DSPM_INCLUDE_DIR="$SPM_SRC/src" \
    -DSPM_LIBRARY="$SPM_LIBRARY" \
    -DABSL_INCLUDE_DIR="$ABSL_INCLUDE"

cmake --build "$JNI_BUILD" --target nkarlens_translator -j2

mkdir -p "$JNI_OUT"
cp "$CT2_LIBRARY" "$JNI_OUT/libctranslate2.so"
cp "$SPM_LIBRARY" "$JNI_OUT/libsentencepiece.so"
cp "$JNI_BUILD/libnkarlens_translator.so" "$JNI_OUT/libnkarlens_translator.so"

# The app no longer gets libc++_shared.so from the old AAR, but the new
# CTranslate2/SentencePiece libraries are built against it.
LIBCXX="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
if [[ ! -f "$LIBCXX" ]]; then
    echo "libc++_shared.so not found at $LIBCXX" >&2
    exit 1
fi
cp "$LIBCXX" "$JNI_OUT/libc++_shared.so"

STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
if [[ -x "$STRIP" ]]; then
    "$STRIP" --strip-unneeded "$JNI_OUT/libctranslate2.so" \
        "$JNI_OUT/libsentencepiece.so" "$JNI_OUT/libnkarlens_translator.so"
fi

echo "Built native translation libraries:"
ls -lh "$JNI_OUT"/*.so

if [[ -x "$READELF" ]]; then
    for lib in "$JNI_OUT"/*.so; do
        echo "--- $lib"
        "$READELF" -h "$lib" | grep -E 'Class:|Machine:'
        "$READELF" -l "$lib" | grep LOAD
    done
fi
