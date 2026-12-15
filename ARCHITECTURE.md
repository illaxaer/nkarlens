# Nkarlens: idea and architecture

**English** | [Русский](ARCHITECTURE.ru.md)

## What it is

Nkarlens is an offline app for recognizing Armenian text and translating it into
Russian or English. Typical use cases: a receipt, a menu, a sign, an instruction
or a page of a document. The user takes a photo (or points the camera in Lens
mode), gets text blocks and a translation.

The main value is **working without a network**. The APK has no `INTERNET`
permission, so the app cannot upload a photo or text to a server, even
accidentally. After a model pack is installed, everything works locally.

## Idea and scope

### Goals

- One screen for photo → recognition → translation → understandable result.
- Russian and English as target languages; Armenian as the source.
- Block-level translation with the original available on demand.
- Edit a block and re-translate it without running OCR on the whole photo
  again.
- Warn about low OCR confidence instead of pretending the result is perfect.
- Copy/share the result and speak it through the system TTS.
- Fully local operation after models are installed.
- Clean OCR/translation boundaries: the engine can be replaced without
  rewriting the UI.

### Non-goals for v1

- Document history and cloud sync.
- Automatic crop/perspective correction.
- Full real-time AR translation with perfect geometry.
- Handwriting and multilingual auto-detection.
- In-app model downloads from the internet.
- Onboarding, themes and complex settings.

### Anti-goals

- Claiming that OCR reads everything perfectly.
- Silently swapping the approved OCR/translation model.
- Sending personal photos/receipts to the network or retaining them after the
  app is closed.
- Requiring an account or internet for the basic scenario.
- Hiding a missing model behind an empty translation without explanation.

## Key decisions

1. **Offline-first, not an “offline mode”.** There is no `INTERNET` in the
   manifest; there are no network clients or model downloaders. The release
   gate checks this.
2. **Classic Android Views, not Compose.** `MainActivity` + `RecyclerView` +
   `LiveData`/`StateFlow`; fewer dependencies and easier memory control on
   low-end devices.
3. **The domain does not depend on Android.** `domain/`, `text/`, `translate/`
   contain portable logic; UI and JNI are adapters.
4. **OCR and translation are replaceable interfaces.** `OcrEngine` and
   `Translator` hide Paddle/ONNX and CTranslate2/JNI. The UI does not know which
   model is inside.
5. **Model packs are separate from the APK.** OCR models are small and shipped
   in the APK; translators weigh hundreds of megabytes and are installed via SAF
   into app-specific storage.
6. **Deterministic receipt parsing matters more than NMT.** Amounts, dates,
   phones, currency and VAT are handled by `ReceiptParser`/`Glossary`; NMT
   translates only free text. This reduces the risk of the model inventing
   numbers.
7. **Degrade instead of crash.** Without a model pack, OCR and receipt parsing
   still work; free text remains untranslated with an explanation. An error in
   one block does not kill the whole run.

## Data flows

### Photo → list of blocks

```text
URI (SAF/photo picker)
  → BitmapLoader (decode + EXIF orientation + downsample to 2000 px)
  → PaddleOcrEngine
       → det.onnx (PP-OCRv5 mobile det) — line boxes
       → rec.onnx (Calfa tiny) — CTC decoding
       → BlockSegmenter — group lines into blocks
  → OcrResult (OcrLine/OcrWord/BoundingBox)
  → SafeNormalizer — conservative spelling corrections
  → BlockTranslator
       → ReceiptParser/Glossary — for receipts
       → Translator (NLLB RU or Tatoeba EN)
  → List<TranslatedBlock>
  → RecyclerView
```

### Lens → live overlay

```text
CameraX ImageProxy
  → YuvToRgb + rotation
  → FrameSharpness / FrameChangeDetector / OcrThrottle
  → PaddleOcrEngine (det long side 960)
  → BlockSegmenter + LensStateBuilder
  → OverlayView (boxes + translation)
```

Lens does not try to recognize every frame: throttling, sharpness checks and
frame-change detection reduce the load. A still frame goes through the same OCR
pipeline as a photo.

## Layers and packages

| Layer | Packages | Responsibility |
|---|---|---|
| UI | `ui/` | Activity, ViewModel, RecyclerView, dialogs, overlay, settings |
| Domain | `domain/` | `UiState`, `LensState`, `TranslatedBlock`, block filters, language |
| OCR | `ocr/`, `ocr/paddle/` | interface, ONNX sessions, det/rec, CTC, segmentation, crops |
| Images | `image/` | decode, EXIF, rotation, ref-counted bitmap lease |
| Text | `text/` | normalization, splitter, receipt parser, glossary, transliteration |
| Translation | `translate/` | `Translator`, `BlockTranslator`, model locator/installer, JNI |
| TTS | `tts/` | system `TextToSpeech` wrapper, Armenian voice selection |
| Native | `cpp/` | JNI bridge to CTranslate2 + SentencePiece |
| Common | `common/` | logs, gate, formatting |

`NkarlensViewModel` is the coordinator: it owns the OCR engine, translator,
translation cache and coroutine lifecycle. `MainActivity` remains a thin layer:
it renders `UiState`, handles gestures and system dialogs.

## Memory and threads

- Photo bitmaps live in `RefCountedLease`; OCR and UI share one object, and it
  is released after both consumers finish.
- ONNX OCR sessions are created once and protected by `CloseableGate`/a mutex;
  re-entry during close does not crash the process.
- Heavy work runs on `Dispatchers.Default`/`IO`; UI state is updated through
  `LiveData`/`StateFlow`.
- Translation is cached by text/language; a repeated pass does not translate
  the same text again.
- On memory pressure the OCR engine can be closed and recreated; the model goes
  to `modelsLoading` instead of an infinite spinner.

## Privacy

- The APK has no `INTERNET` and no `ACCESS_NETWORK_STATE`; the app has no network
  stack for sending data.
- Photos are selected through the system picker/SAF; the app gets access only to
  the selected URI.
- OCR and translation run on the device. Model packs live in app-specific
  external storage (`Android/data/dev.nkarlens/files/models`).
- Logs are local; the user can share them only manually through the system
  share sheet.
- Personal photos/receipts are not part of the repository and must not become
  test assets.

## Errors and degradation

- No OCR model/corrupted asset → a clear error; the release gate rejects a build
  with a wrong md5.
- No model pack → OCR and the receipt parser work; translation is absent with an
  explanation, and the install-model button is available.
- Broken/incomplete pack → the installer checks required files, extracts into
  staging and atomically replaces the directory; the old pack remains as a
  backup.
- Low OCR confidence → a badge/hint, not a silent “confident” result.
- A translation error in one block → other blocks survive; the error is shown in
  the card.

## Testing

- JVM tests (`app/src/test`) cover the domain, OCR post-processing, receipt
  parser, model locator/installer, JNI contracts and license assets.
- Instrumented smoke tests (`app/src/androidTest`) cover OCR, translation and
  spell assets on a device.
- `tools/check-release.sh` is the mandatory gate: unit tests, lint, debug APK,
  permissions, assets, md5, 16 KB alignment, zipalign.
- The desktop OCR reference and corpus checks are in the full repository
  (`docs/testing/`, `tools/ocr-eval/`); they are not part of the published
  `app/` directory.

## What remains in the full repository

`app/` is enough to build the APK and rebuild native libraries/model packs.
Research material, OCR benchmarks, the photo corpus, UI mockups and design docs
remain in the full repository (`docs/`, `tools/ocr-*`, `spike/`). They are not
needed to publish the app only.
