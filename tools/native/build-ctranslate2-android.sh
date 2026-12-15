#!/usr/bin/env bash
set -euo pipefail

# Build CTranslate2 (MIT) for Android arm64-v8a with the Ruy CPU backend.
#
# Verified versions: CTranslate2 v4.8.5, NDK 27.0.12077973, CMake 3.31.6.
# The build is intentionally CPU-only: no CUDA, OpenBLAS, MKL or DNNL.

WORK_DIR="${WORK_DIR:-/tmp/opencode/ct2-android}"
CT2_VERSION="${CT2_VERSION:-v4.8.5}"
NDK="${NDK:-/home/o/android-sdk/ndk/27.0.12077973}"
CMAKE_BIN="${CMAKE_BIN:-/home/o/android-sdk/cmake/3.31.6/bin/cmake}"
SRC="$WORK_DIR/CTranslate2"
BUILD="$WORK_DIR/build-ct2"
OUT="$WORK_DIR/out/arm64-v8a"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"

if [[ ! -d "$SRC/.git" ]]; then
    mkdir -p "$WORK_DIR"
    git clone --depth 1 --branch "$CT2_VERSION" \
        https://github.com/OpenNMT/CTranslate2.git "$SRC"
fi

"$CMAKE_BIN" -S "$SRC" -B "$BUILD" \
    -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release \
    -DBUILD_SHARED_LIBS=ON \
    -DWITH_RUY=ON \
    -DWITH_OPENBLAS=OFF \
    -DWITH_MKL=OFF \
    -DWITH_DNNL=OFF \
    -DWITH_CUDA=OFF \
    -DWITH_CUDNN=OFF \
    -DWITH_TENSOR_PARALLEL=OFF \
    -DBUILD_TESTS=OFF \
    -DBUILD_CLI=OFF \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_INSTALL_PREFIX="$WORK_DIR/install"

"$CMAKE_BIN" --build "$BUILD" --target ctranslate2 -j2

mkdir -p "$OUT"
cp "$BUILD/libctranslate2.so" "$OUT/libctranslate2.so"

READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
if [[ -x "$READELF" ]]; then
    "$READELF" -h "$OUT/libctranslate2.so" | grep -E 'Class:|Machine:'
    "$READELF" -l "$OUT/libctranslate2.so" | grep LOAD
fi
ls -lh "$OUT/libctranslate2.so"
