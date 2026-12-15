#!/usr/bin/env bash
set -euo pipefail

fail() {
    echo "FAIL: $*" >&2
    exit 1
}

ok() {
    echo "OK: $*"
}

TOOLS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$TOOLS_DIR/.." && pwd)"
# Works both in the full repository (`<root>/app/tools/...`) and when the
# contents of `app/` are published as the root of a standalone repository
# (`<root>/tools/...`).
if [[ -f "$ROOT_DIR/settings.gradle.kts" && -f "$ROOT_DIR/app/build.gradle.kts" ]]; then
    APP_DIR="$ROOT_DIR"
elif [[ -f "$ROOT_DIR/app/settings.gradle.kts" && -f "$ROOT_DIR/app/app/build.gradle.kts" ]]; then
    APP_DIR="$ROOT_DIR/app"
else
    fail "cannot locate the Gradle project from $TOOLS_DIR"
fi
APK="$APP_DIR/app/build/outputs/apk/debug/app-debug.apk"
ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/home/o/android-sdk}}"
BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/36.0.0"
if [[ ! -x "$BUILD_TOOLS_DIR/aapt" ]]; then
    BUILD_TOOLS_DIR="$(
        find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null \
            | sort -V | tail -n 1 || true
    )"
fi
[[ -n "$BUILD_TOOLS_DIR" ]] || fail "Android build-tools not found under $ANDROID_HOME"
AAPT="$BUILD_TOOLS_DIR/aapt"
ZIPALIGN="$BUILD_TOOLS_DIR/zipalign"

[[ -x "$APP_DIR/gradlew" ]] || fail "gradlew not executable: $APP_DIR/gradlew"
[[ -x "$AAPT" ]] || fail "aapt not found: $AAPT"
[[ -x "$ZIPALIGN" ]] || fail "zipalign not found: $ZIPALIGN"
ALIGN_SCRIPT="$TOOLS_DIR/check-native-alignment.sh"
[[ -x "$ALIGN_SCRIPT" ]] || fail "alignment script not executable: $ALIGN_SCRIPT"

echo "== Unit tests and lint =="
(
    cd "$APP_DIR"
    ANDROID_HOME="$ANDROID_HOME" ./gradlew :app:testDebugUnitTest :app:lintDebug
)
ok "Unit tests and lint passed"

echo "== Assemble debug APK =="
(
    cd "$APP_DIR"
    ANDROID_HOME="$ANDROID_HOME" ./gradlew :app:assembleDebug
)
ok "APK assembled"

[[ -f "$APK" ]] || fail "APK not found: $APK"

echo "== Permissions =="
PERMISSIONS="$("$AAPT" dump permissions "$APK")"
printf '%s\n' "$PERMISSIONS"
if grep -q 'android.permission.INTERNET' <<< "$PERMISSIONS"; then
    fail "APK requests INTERNET"
fi
if grep -q 'android.permission.ACCESS_NETWORK_STATE' <<< "$PERMISSIONS"; then
    fail "APK requests ACCESS_NETWORK_STATE"
fi
ok "No INTERNET / ACCESS_NETWORK_STATE"

echo "== Badging =="
BADGING="$("$AAPT" dump badging "$APK")"
grep -E '^(package|sdkVersion|targetSdkVersion|native-code):' <<< "$BADGING" || true
if ! grep -q "package: name='dev.nkarlens'" <<< "$BADGING"; then
    fail "unexpected package name"
fi
if ! grep -q "sdkVersion:'28'" <<< "$BADGING"; then
    fail "unexpected minSdk"
fi
if ! grep -q "targetSdkVersion:'36'" <<< "$BADGING"; then
    fail "unexpected targetSdk"
fi
if ! grep -q "native-code: 'arm64-v8a'" <<< "$BADGING"; then
    fail "unexpected native-code"
fi
ok "Package, SDK and ABI are correct"

echo "== Bundled files =="
LISTING="$(unzip -l "$APK")"
for f in det.onnx rec.onnx calfa_dict.txt; do
    if ! grep -q "assets/ocr/$f" <<< "$LISTING"; then
        fail "OCR model missing from APK: assets/ocr/$f"
    fi
done
# AAPT2 transparently unpacks .gz assets and drops the suffix, so the
# packaged frequency file is spell/freq.tsv.
for f in exclude.txt forms.bin forms.bloom freq.tsv \
    protected_edge.bin protected_homoglyph.bin protected_service.bin \
    protected_brands.bin protected_names.bin; do
    if ! grep -q "assets/spell/$f$" <<< "$LISTING"; then
        fail "safe-normalizer asset missing from APK: assets/spell/$f"
    fi
done
for f in THIRD_PARTY_NOTICES.md NOTICE.txt LICENSE-APACHE-2.0.txt \
    LICENSE-MIT.txt LICENSE-CC-BY-NC-4.0.txt LICENSE-CC-BY-SA-4.0.txt \
    LICENSE-LLVM-EXCEPTION.txt; do
    if ! grep -q "assets/licenses/$f$" <<< "$LISTING"; then
        fail "license asset missing from APK: assets/licenses/$f"
    fi
    if [[ "$(unzip -p "$APK" "assets/licenses/$f" | wc -c)" -eq 0 ]]; then
        fail "empty license asset in APK: assets/licenses/$f"
    fi
done
if ! grep -q 'lib/arm64-v8a/libonnxruntime.so' <<< "$LISTING"; then
    fail "ONNX Runtime missing from APK"
fi
if ! grep -q 'lib/arm64-v8a/libnkarlens_translator.so' <<< "$LISTING"; then
    fail "translator JNI missing from APK"
fi
# Only the OCR models and safe-normalizer assets are allowed. This rejects
# translation model packs in any layout (hy-ru/, hy-en/, nmt/, models/) and
# any stray bundled file.
EXTRA_ASSETS="$(
    grep -E 'assets/' <<< "$LISTING" \
        | grep -Ev 'assets/(ocr/(det\.onnx|rec\.onnx|calfa_dict\.txt)|spell/(exclude\.txt|forms\.bin|forms\.bloom|freq\.tsv|protected_(brands|edge|homoglyph|names|service)\.bin)|licenses/(THIRD_PARTY_NOTICES\.md|NOTICE\.txt|LICENSE-APACHE-2\.0\.txt|LICENSE-MIT\.txt|LICENSE-CC-BY-NC-4\.0\.txt|LICENSE-CC-BY-SA-4\.0\.txt|LICENSE-LLVM-EXCEPTION\.txt))$' \
        || true
)"
if [[ -n "$EXTRA_ASSETS" ]]; then
    fail "unexpected assets bundled: $(printf '%s' "$EXTRA_ASSETS" | tr '\n' ' ')"
fi
verify_asset_md5() {
    local asset="$1" expected="$2"
    local md5
    md5="$(unzip -p "$APK" "$asset" | md5sum | cut -d' ' -f1)"
    if [[ "$md5" != "$expected" ]]; then
        fail "unexpected md5 for $asset: $md5 (expected $expected)"
    fi
}
# PP-OCRv5 mobile det (Apache 2.0) + Calfa tiny rec (CC BY-NC 4.0).
verify_asset_md5 assets/ocr/det.onnx 198253963920c4aecfb7a491095963ca
verify_asset_md5 assets/ocr/rec.onnx bdd1a186ed2523adeab95b5e44832ef2
verify_asset_md5 assets/ocr/calfa_dict.txt a1c3d57b86f96a3673da15f59eaed4be
ok "OCR models, safe-normalizer and license assets present, no extra assets, ORT + JNI present"

echo "== Native alignment =="
"$ALIGN_SCRIPT" "$APK"
ok "Native libraries are 16 KB aligned"

echo "== zipalign =="
"$ZIPALIGN" -c -P 16 4 "$APK"
ok "16 KB zipalign"

echo "== Size and hashes =="
SIZE="$(stat -c '%s' "$APK")"
[[ "$SIZE" -gt 0 ]] || fail "APK is empty"
echo "APK size: $SIZE bytes"
md5sum "$APK"
sha256sum "$APK"
ok "All release checks passed"
