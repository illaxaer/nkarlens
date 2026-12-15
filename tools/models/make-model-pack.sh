#!/usr/bin/env bash
set -euo pipefail

# Package CTranslate2 model directories (NLLB RU / Marian EN) into a ZIP
# that Nkarlens can import.
#
# Usage:
#   ./tools/models/make-model-pack.sh nkarlens-models.zip /path/to/hy-ru [/path/to/hy-en]
#
# Each input directory must be named hy-ru or hy-en and contain:
#   model.bin, config.json, shared_vocabulary.json, source.spm, target.spm
# NLLB packs also need nllb_tags.txt (hye_Armn / rus_Cyrl); decode.txt is optional.

if [[ $# -lt 2 ]]; then
    echo "Usage: $0 output.zip <hy-ru dir> [hy-en dir]..." >&2
    exit 1
fi

OUT="$1"
shift

python3 - "$OUT" "$@" <<'PY'
import hashlib
import pathlib
import sys
import zipfile

out = pathlib.Path(sys.argv[1])
sources = [pathlib.Path(arg) for arg in sys.argv[2:]]
required = ["model.bin", "config.json", "shared_vocabulary.json", "source.spm", "target.spm"]
allowed = {"hy-ru", "hy-en"}

for source in sources:
    if not source.is_dir():
        raise SystemExit(f"not a directory: {source}")
    if source.name not in allowed:
        raise SystemExit(f"directory must be named hy-ru or hy-en: {source}")
    for name in required:
        if not (source / name).is_file():
            raise SystemExit(f"missing {source / name}")

entries = []
for source in sources:
    for path in sorted(source.rglob("*")):
        if path.is_file():
            arcname = f"{source.name}/{path.relative_to(source).as_posix()}"
            entries.append((arcname, path))

manifest_lines = []
for arcname, path in entries:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    manifest_lines.append(f"{digest.hexdigest()}  {arcname}")

manifest_lines.sort()

out.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
    for arcname, path in entries:
        archive.write(path, arcname)
    archive.writestr("manifest.sha256", "\n".join(manifest_lines) + ("\n" if manifest_lines else ""))

print(f"Wrote {out} ({out.stat().st_size} bytes)")
PY