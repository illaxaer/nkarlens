#!/usr/bin/env bash
set -euo pipefail

# Build SentencePiece (Apache 2.0) for Android arm64-v8a.
#
# Verified versions: SentencePiece v0.2.3, NDK 27.0.12077973, CMake 3.31.6.
# Cross-compiling protobuf needs host `protoc` and `flatc` binaries. Point the
# script at them with PROTOC=... and FLATC=..., or put them on PATH.

WORK_DIR="${WORK_DIR:-/tmp/opencode/ct2-android}"
SPM_VERSION="${SPM_VERSION:-v0.2.3}"
NDK="${NDK:-/home/o/android-sdk/ndk/27.0.12077973}"
CMAKE_BIN="${CMAKE_BIN:-/home/o/android-sdk/cmake/3.31.6/bin/cmake}"
SRC="$WORK_DIR/sentencepiece"
BUILD="$WORK_DIR/build-sp"
OUT="$WORK_DIR/out/arm64-v8a"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"

PROTOC="${PROTOC:-$(command -v protoc || true)}"
FLATC="${FLATC:-$(command -v flatc || true)}"
if [[ -z "$PROTOC" || ! -x "$PROTOC" ]]; then
    echo "protoc not found; set PROTOC=/path/to/protoc" >&2
    exit 1
fi
if [[ -z "$FLATC" || ! -x "$FLATC" ]]; then
    echo "flatc not found; set FLATC=/path/to/flatc" >&2
    exit 1
fi

if [[ ! -d "$SRC/.git" ]]; then
    mkdir -p "$WORK_DIR"
    git clone --depth 1 --branch "$SPM_VERSION" \
        https://github.com/google/sentencepiece.git "$SRC"
fi

"$CMAKE_BIN" -S "$SRC" -B "$BUILD" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release \
    -DSPM_ENABLE_SHARED=ON \
    -DSPM_ENABLE_TCMALLOC=OFF \
    -DSPM_ENABLE_BENCHMARK=OFF \
    -DSPM_BUILD_TEST=OFF \
    -DSPM_ABSL_PROVIDER=module \
    -DSPM_PROTOBUF_PROVIDER=module \
    -DCMAKE_DISABLE_FIND_PACKAGE_OpenMP=ON \
    -DSPM_PROTOC_EXECUTABLE="$PROTOC" \
    -DSPM_FLATC_EXECUTABLE="$FLATC" \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_INSTALL_PREFIX="$WORK_DIR/install"

"$CMAKE_BIN" --build "$BUILD" --target sentencepiece -j2

SPM_LIBRARY="$(find "$BUILD" -maxdepth 3 -name 'libsentencepiece.so' -print -quit)"
if [[ -z "$SPM_LIBRARY" ]]; then
    echo "libsentencepiece.so was not produced" >&2
    exit 1
fi

mkdir -p "$OUT"
cp "$SPM_LIBRARY" "$OUT/libsentencepiece.so"

READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
if [[ -x "$READELF" ]]; then
    "$READELF" -h "$OUT/libsentencepiece.so" | grep -E 'Class:|Machine:'
    "$READELF" -l "$OUT/libsentencepiece.so" | grep LOAD
fi
ls -lh "$OUT/libsentencepiece.so"
