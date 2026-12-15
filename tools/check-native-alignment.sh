#!/usr/bin/env bash
set -euo pipefail

usage() {
    echo "Usage: $0 <apk>" >&2
}

if [[ $# -ne 1 ]]; then
    usage
    exit 2
fi

APK="$1"
[[ -f "$APK" ]] || { echo "FAIL: APK not found: $APK" >&2; exit 1; }

READELF="${READELF:-readelf}"

command -v unzip >/dev/null 2>&1 || { echo "FAIL: unzip not found" >&2; exit 1; }
command -v "$READELF" >/dev/null 2>&1 || { echo "FAIL: $READELF not found" >&2; exit 1; }

TMPDIR="$(mktemp -d)"
cleanup() { rm -rf "$TMPDIR"; }
trap cleanup EXIT INT TERM

if ! unzip -q "$APK" 'lib/*/*.so' -d "$TMPDIR"; then
    echo "FAIL: could not extract native libraries from $APK" >&2
    exit 1
fi

mapfile -t LIBS < <(find "$TMPDIR" -type f -name '*.so' | sort)
if [[ ${#LIBS[@]} -eq 0 ]]; then
    echo "FAIL: no native libraries found in $APK" >&2
    exit 1
fi

FAILED=0
for lib in "${LIBS[@]}"; do
    rel="${lib#"$TMPDIR"/}"
    # Wide mode keeps each LOAD segment on a single line with alignment last.
    segments="$("$READELF" -lW "$lib" 2>/dev/null | grep -E '^[[:space:]]+LOAD([[:space:]]|$)' || true)"
    if [[ -z "$segments" ]]; then
        echo "FAIL: no LOAD segments in $rel" >&2
        FAILED=1
        continue
    fi
    while IFS= read -r line; do
        [[ -z "$line" ]] && continue
        align="$(awk '{print $NF}' <<<"$line")"
        if [[ "$align" != "0x4000" ]]; then
            echo "FAIL: $rel has LOAD segment with alignment $align (expected 0x4000)" >&2
            echo "      $line" >&2
            FAILED=1
        fi
    done <<< "$segments"
done

if [[ "$FAILED" -ne 0 ]]; then
    echo "FAIL: native libraries are not 16 KB aligned" >&2
    exit 1
fi

echo "PASS: ${#LIBS[@]} native libraries, all LOAD segments aligned to 0x4000"