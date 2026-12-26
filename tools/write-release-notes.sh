#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "Usage: $0 <version> <output-file>" >&2
    exit 2
fi

VERSION="$1"
OUTPUT="$2"
TOOLS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$TOOLS_DIR/.." && pwd)"
CHANGELOG="$ROOT_DIR/CHANGELOG.md"
[[ -f "$CHANGELOG" ]] || {
    echo "CHANGELOG not found: $CHANGELOG" >&2
    exit 1
}

CHANGES="$(
    awk -v version="$VERSION" '
        index($0, "## " version) == 1 { inside = 1; next }
        inside && substr($0, 1, 3) == "## " { exit }
        inside { print }
    ' "$CHANGELOG"
)"
CHANGES="$(printf '%s\n' "$CHANGES" | sed -e '/./,$!d' | tac | sed -e '/./,$!d' | tac)"
if [[ -z "$CHANGES" ]]; then
    echo "No CHANGELOG.md section found for version $VERSION" >&2
    exit 1
fi

{
    printf 'Nkarlens %s — offline Armenian OCR and translation into Russian and English.\n\n' "$VERSION"
    printf '%s\n\n' "$CHANGES"
    printf '%s\n' \
        "- Signed APK: nkarlens-${VERSION}.apk" \
        "- SHA-256: nkarlens-${VERSION}.apk.sha256" \
        "- Separate model packs (hy-ru / hy-en) may be attached to this release." \
        "" \
        "Source code is published without an open-source license; all rights reserved." \
        "Third-party components: see THIRD_PARTY_NOTICES.md. The Russian NLLB-200 model pack" \
        "is CC BY-NC 4.0; the English Tatoeba hye-eng-bt pack is Apache 2.0."
} > "$OUTPUT"
