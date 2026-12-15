<p align="center">
  <img src="docs/icon.png" width="96" height="96" alt="Nkarlens app icon">
</p>

# Nkarlens

**English** | [Русский](README.ru.md)

Nkarlens is an offline Android app for recognizing Armenian text and translating
it into Russian or English. It has two modes: **List** (photo → text blocks) and
**Lens** (live camera preview with an overlay). The name comes from the Armenian
«նկար» (*nkar* — picture, image) plus *lens*.

- Package: `dev.nkarlens`
- `minSdk 28`, `targetSdk 36`, `arm64-v8a`, JDK 17
- No `INTERNET` permission in the APK

## Screenshots

| List mode: OCR + translation | Lens mode: live overlay |
|---|---|
| <img src="docs/screenshots/01-list-translation.png" width="320" alt="List mode with a receipt, OCR blocks and Russian translation"> | <img src="docs/screenshots/02-lens-overlay.png" width="320" alt="Lens mode with Armenian text and Russian translation overlays"> |
| **Empty state** | **Menu** |
| <img src="docs/screenshots/03-empty-state.png" width="320" alt="Empty List screen with camera and gallery buttons"> | <img src="docs/screenshots/04-menu.png" width="320" alt="Overflow menu with settings, About and Debug"> |
| **About / licenses** | **English empty state** |
| <img src="docs/screenshots/05-about.png" width="320" alt="About dialog with version, model attribution and license links"> | <img src="docs/screenshots/06-empty-state-en.png" width="320" alt="English empty List screen with camera and gallery buttons"> |
| **Lens: recognizing** | **Lens: translated overlay** |
| <img src="docs/screenshots/07-lens-recognizing.png" width="320" alt="Lens camera scanning an Armenian poster, status Armenian found, recognizing"> | <img src="docs/screenshots/08-lens-translated.png" width="320" alt="Lens overlay with recognized Armenian blocks and English translation for the selected block"> |
| **List mode (English)** | **Settings** |
| <img src="docs/screenshots/09-list-translation-en.png" width="320" alt="List mode on an Armenian poster with numbered OCR boxes and English translation"> | <img src="docs/screenshots/10-settings.png" width="320" alt="Settings dialog with app language, model packs, safe normalizer and translation quality"> |

Screenshots are from a Sony Xperia XA2 Plus (Android 9); the UI is localized in
Russian and English.

## Documentation

- [`ARCHITECTURE.md`](ARCHITECTURE.md) — idea, goals/non-goals, data flows,
  layers and privacy. Russian: [`ARCHITECTURE.ru.md`](ARCHITECTURE.ru.md).
- [`REBUILDING.md`](REBUILDING.md) — rebuilding CTranslate2, SentencePiece,
  the JNI library, OCR assets and translation model packs. Russian:
  [`REBUILDING.ru.md`](REBUILDING.ru.md).
- [`tools/README.md`](tools/README.md) — release gate and helper scripts.
  Russian: [`tools/README.ru.md`](tools/README.ru.md).
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — third-party licenses and
  attribution. Russian: [`THIRD_PARTY_NOTICES.ru.md`](THIRD_PARTY_NOTICES.ru.md).
  The copy bundled into the APK is
  [`app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md`](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md).

## Build

### Requirements

- JDK 17
- Android SDK with `platforms;android-36` and `build-tools;36.0.0`
- `ANDROID_HOME` or `local.properties` pointing to the SDK
- Linux/macOS shell; the NDK is only needed for native rebuilds

The normal APK build uses the committed OCR models, native libraries and
license assets. It does not download models and does not need a network
connection.

### Debug APK

```bash
git clone <your-repository-url> nkarlens
cd nkarlens

export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Full local gate (tests, lint, APK checks, permissions, assets, model md5,
16 KB native alignment, zipalign):

```bash
./tools/check-release.sh
```

Lint only:

```bash
./gradlew :app:lintDebug
```

The same commands work in the full monorepo from its `app/` directory, or in a
standalone repository whose root is the contents of `app/`. `check-release.sh`
detects both layouts.

### Signed release

`assembleRelease` without signing environment variables produces an unsigned
APK. Signing requires your own Android keystore (GitHub does not create one):

```bash
export NKARLENS_RELEASE_STORE_FILE="$HOME/.android/keystores/nkarlens-release.jks"
export NKARLENS_RELEASE_STORE_PASSWORD='...'
export NKARLENS_RELEASE_KEY_ALIAS='nkarlens'
export NKARLENS_RELEASE_KEY_PASSWORD='...'
./gradlew :app:assembleRelease
```

## Models

- **OCR models** — PP-OCRv5 mobile detection (Apache 2.0) and Calfa tiny
  recognition (CC BY-NC 4.0,
  <https://creativecommons.org/licenses/by-nc/4.0/>) through ONNX Runtime
  1.25.1 (`intraOp=2`/`interOp=1`). They live in
  [`app/src/main/assets/ocr/`](app/src/main/assets/ocr/) (`det.onnx`,
  `rec.onnx`, `calfa_dict.txt`), are committed to git, and their md5 sums are
  checked by the release gate. Photo OCR uses 2000 px on the long side; Lens
  uses 960 px.
- **Translation** — separate model packs, not embedded in the APK:
  - Russian: NLLB-200 distilled 600M, CTranslate2 INT8, CC BY-NC 4.0.
  - English: Tatoeba-Challenge `hye-eng-bt` (Neurora), CTranslate2 INT8,
    Apache 2.0.
- **Install on the phone**: tap “Install model” and choose a ZIP archive. The
  archive must contain `hy-ru/` and/or `hy-en/` directories (optionally inside
  one wrapper directory). Every model directory must contain:

```text
model.bin
config.json
shared_vocabulary.json
source.spm
target.spm
```

An NLLB pack also needs `nllb_tags.txt` (two lines: `hye_Armn` and `rus_Cyrl`);
without it the app does not enable NLLB mode. The optional `decode.txt` sets
decoding parameters.

The app validates the pack, extracts it into a temporary directory, and
atomically replaces the previous model in
`/storage/emulated/0/Android/data/dev.nkarlens/files/models/nmt/`. No adb is
needed.

Build a ZIP from downloaded directories:

```bash
./tools/models/make-model-pack.sh nkarlens-models.zip /path/to/hy-ru [/path/to/hy-en]
```

You can also put `hy-ru/` and `hy-en/` manually into
`Android/data/dev.nkarlens/files/models/nmt/`; the app will find them on the
next start.

Without a model pack the app still starts: OCR and the deterministic receipt
parser work, while free text remains untranslated with an explanation in the
card.

## Translation

Russian uses NLLB-200 distilled 600M (CC BY-NC 4.0, CTranslate2 INT8, pack
~647 MB); English uses Tatoeba-Challenge `hye-eng-bt` (Apache 2.0, ~105M
parameters). Both packs are installed separately and are not part of the APK.
Translation runs through the project JNI layer `libnkarlens_translator.so`,
built from CTranslate2 v4.8.5 (MIT) and SentencePiece v0.2.3 (Apache 2.0).

Prebuilt `arm64-v8a` libraries are in
[`app/src/main/jniLibs/arm64-v8a/`](app/src/main/jniLibs/arm64-v8a/) and are
packaged into the APK; every ELF library has `LOAD` alignment `0x4000` (16 KB).
The old `offline-translator.aar` is no longer used.

Native rebuild (NDK 27.0.12077973 and CMake 3.31.6 required; details in
[`REBUILDING.md`](REBUILDING.md)):

```bash
./tools/native/build-ctranslate2-android.sh
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
./tools/native/build-nkarlens-translator.sh
```

## TTS

Speech playback uses the Android system TTS. Nkarlens does not bundle a TTS
engine or voice model and does not request `INTERNET`. APK permissions are
`CAMERA` (Lens) and the internal
`dev.nkarlens.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.

To enable Armenian speech:

1. Install an engine with an Armenian voice:
   - **RHVoice** (Arpi voice, Eastern Armenian) — Google Play;
   - or **eSpeak NG** (Armenian) — F-Droid.
2. Select it as the default TTS engine in Android settings (“Speech” /
   “Text-to-speech engine”); the “TTS settings” button in the playback panel
   opens the same screen.
3. In Nkarlens tap a block card — a playback panel appears — then tap “Speak”.
   The panel also has “Stop”, voice selection and “Search again”.

If no Armenian voice is installed, the panel shows a hint to install RHVoice or
eSpeak NG. Network-only voices are filtered out in
`SystemTtsEngine.voices()`, so only offline voices remain.

The TTS layer is the `tts/` package (`TtsEngine`, `TtsVoice`,
`ArmenianVoiceSelector`, `TtsPreferences`, `TtsEngineRegistry`, `TtsController`,
`SystemTtsEngine`). Word/line selection and transliteration (Latin/Russian) are
implemented in Lens v1.2 and the selection panel. Testing on a real device with
RHVoice (Arpi) and eSpeak NG has not been performed yet.

## Architecture

The idea, boundaries, data flows and key decisions are in
[`ARCHITECTURE.md`](ARCHITECTURE.md). Below is the package map.

- `image/` — `BitmapLoader`: bitmap loading with EXIF, exact downscale (cap
  4096 px on the long side).
- `ocr/` — `OcrEngine`, `BlockSegmenter`, `OcrModels`; `ocr/paddle/` —
  `PaddleOcrEngine` (ONNX Runtime: det + rec, tensor cleanup, partial-init
  rollback), `DetPreprocess`/`DetPostprocess` (threshold 0.3, box_thresh 0.6 per
  component, unclip 1.5, packed resizes), `RecPreprocess` (h=48, rotation of
  tall lines), `CtcDecoder`, `OcrModelAssets`.
- `lens/` — CameraX frame analysis (YUV→RGB, frame-change detector, ~5 s
  throttling), `LensState` assembly.
- `selection/` — `SelectionController` (word/line hit-testing).
- `text/` — `TextNormalizer`, `ReceiptParser`, `Glossary`, `ReceiptRenderer`,
  `ProtectedText` (protects numbers/dates/phones before NMT),
  `ArmenianTransliterator` (ISO 9985 + practical Russian),
  `ProperNounDetector`.
- `translate/` — `Translator`, `NativeTranslator`, `NativeBridge`,
  `JniNativeBridge`, `NativeTranslatorFactory`, `BlockTranslator`,
  `TextChunker`, `TranslationCache`, `ModelLocator`, `ModelPackInstaller`.
- `tts/` — `TtsEngine`, `TtsVoice`, `ArmenianVoiceSelector`, `TtsPreferences`,
  `TtsEngineRegistry`, `TtsController`, `SystemTtsEngine` (bottom playback
  panel in `ui/MainActivity`).
- `app/src/main/cpp/` — JNI wrapper for CTranslate2 + SentencePiece.
- `ui/` — `MainActivity`, `NkarlensViewModel`, `BlockAdapter`, `PhotoBoxView`,
  `OverlayView` (Lens), `CoordinateMapper`, `JobCoordinator`.
- `domain/` — `Language`, `BlockInput`, `TranslatedBlock`, `LensState`,
  `UiState`.
- `common/` — `CloseableGate` (serializes work against `close()`).

## Tests

749 JVM tests (v1 + TTS layer + Lens + OCR/Paddle + translation chunking +
paragraph segmentation + concurrency seams + golden cross-check of detection
post-processing + license assets):

```bash
./gradlew :app:testDebugUnitTest
```

Covered: Paddle preprocessing/post-processing (exact unclip boundaries,
candidate cap, pixel identity, component mean, bit-identical packed resizes),
CTC decoder, golden cross-check of detection post-processing against the desktop
reference (≤2 px), text normalization, receipt parser (amounts, dates, phones,
VAT, discounts, items), glossary, number protection/restoration, receipt
rendering, transliteration, translation cache, model-pack discovery, model-pack
installation from ZIP (including path traversal and replacement of the old
model), `NativeTranslator`/`NativeBridge` (with a fake bridge), long-block
chunking, `BlockTranslator` strategies, Lens (frame gating, hit-testing) and the
TTS layer (`ArmenianVoiceSelector`, `TtsEngineRegistry`, `TtsController` with a
fake engine), concurrency (`CloseableGate`, `JobCoordinator`).

## Limitations

- Tested on a Sony Xperia XA2 Plus (Android 9, `arm64-v8a`); a wider device matrix
  and 16 KB page-size verification are still needed.
- Native libraries are built; NLLB-200 `hy-ru` and Tatoeba `hy-en` packs have
  been tested on the device, both directions translate and long blocks are
  chunked. NLLB is noticeably heavier: on the Sony Android 9 it takes about
  2.7 s/block on a cold receipt and 0.9 s/block when warm. Quality on noisy
  historical pages remains low.
- NMT is weak on receipt lines; `ReceiptParser` handles amounts, dates, phones
  and currency, while NMT translates only free text.
- OCR was compared with the desktop reference on control photos and a
  25-photo corpus (`docs/testing/e2e-matched-reference.md` in the full
  repository); there is no systematic CER/WER metric for the corpus.
- Photo OCR on the device takes ~9–12 s per photo (Sony Android 9); performance
  remains an open issue.
- Calfa tiny rec (CC BY-NC 4.0) ships in the APK with attribution; the Russian
  NLLB-200 pack is also distributed under CC BY-NC 4.0. App distribution is
  non-commercial; a commercial build needs separate Calfa and NLLB licenses.
- License texts and NOTICE files are bundled in the APK (`assets/licenses/`)
  and shown in the app under “About” → “Licenses”. See
  [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
- The Nkarlens source-code license has not been selected: there is no `LICENSE`
  file, so the code remains all rights reserved by default. This does not
  prevent publishing the source, but it does not grant others rights to reuse
  it.
- Name: Nkarlens; `applicationId`: `dev.nkarlens`.

## License

The Nkarlens source code is currently published **without an open-source
license**. The exact status is:

```text
Copyright (c) 2026 illaxaer
All rights reserved.
The source code is publicly available for viewing and forking under GitHub's Terms of Service.
No license is currently granted to use, modify, redistribute, or incorporate this software into other projects.
A license will be selected and published separately.
```

Third-party components and model packs remain under their own licenses; see
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md). In particular, Calfa tiny and
the Russian NLLB-200 model pack are CC BY-NC 4.0 and are not covered by the
statement above.

## Publishing only the `app/` directory

`app/` is self-contained for building the APK and rebuilding native
libraries/model packs. It contains the Gradle wrapper, sources, assets,
`jniLibs`, tests, `.gitignore`, `tools/` with check/native/model-pack scripts,
English/Russian documentation pairs, screenshots and the app icon in
`app/docs/`, and ready GitHub workflows in `app/.github/`.

If the contents of `app/` become the root of a new repository:

- the workflows are already in `.github/workflows/` and call
  `./tools/check-release.sh`;
- `LICENSE` is optional; without it the code remains all rights reserved. If a
  license is chosen later, add it at the repository root;
- the full repository's `docs/` (research and benchmarks), `spike/` and the
  research `tools/ocr-*` scripts are not needed; `app/docs/` with the icon and
  screenshots is part of the app documentation and must be kept;
- `tools/native/` and `tools/models/` are already inside `app/`.

In the full repository the workflows live in the root `.github/` and call
`./app/tools/check-release.sh`; `app/.github/` contains the standalone copy for
publication. `check-release.sh` detects the layout: full repository or a
standalone `app/`.
