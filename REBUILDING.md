# Rebuilding Nkarlens

**English** | [Русский](REBUILDING.ru.md)

A normal APK build does not require rebuilding models: OCR models and native
libraries are already in the repository. This document is for updating
CTranslate2/SentencePiece, rebuilding the JNI library, creating a new model pack,
or reproducing the OCR assets.

Run the commands below from the `app/` root (in the full repository:
`<full-repo>/app`; in a standalone repository: its root).

## Requirements

- JDK 17
- Android SDK: `platforms;android-36`, `build-tools;36.0.0`
- Android NDK `27.0.12077973`
- CMake `3.31.6`
- Python 3.10+ and `pip` for model conversion
- `git`, `unzip`, `readelf`, `keytool`, `base64`

SDK/NDK/CMake paths can be overridden with `ANDROID_HOME`, `NDK` and
`CMAKE_BIN`.

## 1. Native libraries

The scripts are in `tools/native/`. They build CTranslate2 and SentencePiece for
`arm64-v8a`, Android API 28, `c++_shared`, with 16 KB page alignment.

### CTranslate2

```bash
./tools/native/build-ctranslate2-android.sh
```

Defaults: CTranslate2 `v4.8.5`, work directory `/tmp/opencode/ct2-android`,
output `/tmp/opencode/ct2-android/out/arm64-v8a/libctranslate2.so`.
Overrides: `WORK_DIR`, `CT2_VERSION`, `NDK`, `CMAKE_BIN`.

### SentencePiece

Host `protoc` and `flatc` binaries are required:

```bash
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
```

Defaults: SentencePiece `v0.2.3`, output
`/tmp/opencode/ct2-android/out/arm64-v8a/libsentencepiece.so`.
Overrides: `WORK_DIR`, `SPM_VERSION`, `NDK`, `CMAKE_BIN`, `PROTOC`, `FLATC`.

### JNI wrapper

```bash
./tools/native/build-nkarlens-translator.sh
```

The script builds `app/src/main/cpp` and copies the following into
`app/src/main/jniLibs/arm64-v8a/`:

```text
libctranslate2.so
libsentencepiece.so
libnkarlens_translator.so
libc++_shared.so
```

The libraries are then stripped and checked with `llvm-readelf`. If you changed
JNI sources, CTranslate2, SentencePiece or the NDK, rebuild all three steps in
order and verify the APK:

```bash
./tools/check-release.sh
```

## 2. Translation model packs

Translators are not part of the APK. They are separate ZIP packs installed on
the phone through SAF. The repository contains only the ZIP builder and the
format description; model weights are not committed.

### Pack format

```text
hy-ru/
  model.bin
  config.json
  shared_vocabulary.json
  source.spm
  target.spm
  nllb_tags.txt        # NLLB only: hye_Armn, rus_Cyrl
  decode.txt           # optional
hy-en/
  model.bin
  config.json
  shared_vocabulary.json
  source.spm
  target.spm
```

`config.json` is a CTranslate2 config, not a Hugging Face config. For an NLLB
pack:

```json
{
  "add_source_bos": false,
  "add_source_eos": false,
  "bos_token": "<s>",
  "decoder_start_token": "</s>",
  "eos_token": "</s>",
  "unk_token": "<unk>"
}
```

JNI adds `</s>` to the source tokens and the NLLB language tags itself.

### RU: NLLB-200 distilled 600M

Source: `facebook/nllb-200-distilled-600M` (CC BY-NC 4.0).
The ready INT8 conversion used by the app:
`luigi000/nllb-200-distilled-600M-ct2-int8`.

Option A — use the ready CT2 pack from `luigi000/...` and lay out the files in
`hy-ru/`. Option B — convert it yourself:

```bash
pip install ctranslate2 transformers sentencepiece
ct2-transformers-converter \
  --model facebook/nllb-200-distilled-600M \
  --output_dir hy-ru \
  --quantization int8
```

The converter does not always copy tokenizer files. `hy-ru/` must contain
`source.spm`, `target.spm` and `shared_vocabulary.json`. NLLB has one
SentencePiece file, `sentencepiece.bpe.model` (flores200); copy it twice as
`source.spm` and `target.spm`. `shared_vocabulary.json` is produced by the
converter. The ready `luigi000/...` pack already contains
`sentencepiece.bpe.model`; rename/copy it to both names.
Verified file: 4,852,054 bytes, md5
`05c551ae7955b3980d5a9d044eb09d70` (also stored as `source.spm` and
`target.spm`).

Add `hy-ru/nllb_tags.txt`:

```text
hye_Armn
rus_Cyrl
```

Recommended `hy-ru/decode.txt`:

```text
beam_size=4
repetition_penalty=1.1
no_repeat_ngram_size=3
max_decoding_length=256
max_source_tokens=400
```

Verified `model.bin`: 622,596,105 bytes, md5
`b0379febb651d0ee947d0e5a97702ab3`. Pack size is ~647 MB. Model weights are
CC BY-NC 4.0: commercial use requires a separate permission.

### EN: Tatoeba `hye-eng-bt`

Source: `Neurora/opus-tatoeba-hye-eng-bt` (Tatoeba-Challenge, Apache 2.0),
~105M parameters, Marian/OPUS format.

```bash
ct2-transformers-converter \
  --model Neurora/opus-tatoeba-hye-eng-bt \
  --output_dir hy-en \
  --quantization int8
```

Copy `source.spm` and `target.spm` from the source model. `nllb_tags.txt` is not
needed for EN: the app detects NLLB by the presence of this file and uses Marian
mode for `hy-en`. `config.json` must have `add_source_eos: false`; JNI adds
`</s>` itself.

Verified `hy-en/model.bin`: 76,187,345 bytes.

### Building the ZIP

```bash
./tools/models/make-model-pack.sh \
  /tmp/opencode/nkarlens-models.zip \
  /path/to/hy-ru /path/to/hy-en
```

The script checks required files, puts the directories into a ZIP and writes
`manifest.sha256` with the SHA-256 of every file. Directory names must be exactly
`hy-ru` or `hy-en`.

## 3. OCR assets

OCR models are fixed APK assets, not a model pack. A normal build does not
regenerate them. Verified files:

| File | Source | License | Size | md5 |
|---|---|---|---|---|
| `assets/ocr/det.onnx` | `PaddlePaddle/PP-OCRv5_mobile_det_onnx` | Apache 2.0 | 4,826,518 | `198253963920c4aecfb7a491095963ca` |
| `assets/ocr/rec.onnx` | `calfa-co/hye-paddle` v1.0.0, Calfa tiny | CC BY-NC 4.0 | 2,354,562 | `bdd1a186ed2523adeab95b5e44832ef2` |
| `assets/ocr/calfa_dict.txt` | dictionary from Calfa `inference.yml` | CC BY-NC 4.0 | 397 lines | `a1c3d57b86f96a3673da15f59eaed4be` |

Reproducing `rec.onnx` requires Paddle inference for Calfa tiny and
`paddle2onnx` (opset 11–17; tested with opset 16). This is a research operation,
not a required build step. After replacing files, verify md5 and run:

```bash
./tools/check-release.sh
```

`det.onnx` can be taken ready-made from Hugging Face
`PaddlePaddle/PP-OCRv5_mobile_det_onnx`; `rec.onnx` and `calfa_dict.txt` are
from the `calfa-co/hye-paddle` v1.0.0 release. Calfa tiny is distributed under
CC BY-NC 4.0; modified versions must preserve attribution and the
non-commercial character.

The full Calfa/PP-OCRv5 conversion protocol, comparison scripts and desktop
reference live in the full repository:
`docs/research/2026-11-20-paddle-ocr-engine-design.md`,
`docs/superpowers/specs/2026-11-20-paddle-ocr-engine-design.md` and
`tools/ocr-eval/`. They are not included in a standalone app repository because
they are not needed for a normal build.

## 4. Spell assets

`assets/spell/` is not a neural model; it contains dictionaries and binary
HySpell forms. They are committed, so a normal build does not need to rebuild
them. Sources and licenses:

- Tetrak wordlist — CC BY-SA 4.0 (`freq.tsv.gz`);
- HySpell forms — MIT (`forms.bin`, `forms.bloom`, `protected_*.bin`);
- ArmTDP-NER lists — Apache 2.0 (`protected_names.bin`,
  `protected_brands.bin`).

Generation and verification scripts live in the full repository under
`tools/spell-assets/`; they are not included in the published `app/` directory
because the ready assets are already in `assets/spell/`.

## 5. Post-rebuild verification

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./tools/check-release.sh
```

`check-release.sh` verifies the APK, license assets, OCR model md5, 16 KB
alignment and zipalign. A signed release is built separately:

```bash
NKARLENS_RELEASE_STORE_FILE=... \
NKARLENS_RELEASE_STORE_PASSWORD=... \
NKARLENS_RELEASE_KEY_ALIAS=... \
NKARLENS_RELEASE_KEY_PASSWORD=... \
./gradlew :app:assembleRelease
```

Keys and passwords are never committed; see the “Signed release” section in
[`README.md`](README.md).
