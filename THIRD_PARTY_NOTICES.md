# Third-party notices — Nkarlens (`dev.nkarlens`)

**English** | [Русский](THIRD_PARTY_NOTICES.ru.md)

Date: 2026-11-10, updated 2026-12-15. This file records the third-party
components used by Nkarlens. It does not replace the license for the Nkarlens
code: the code license has not been selected and there is no `LICENSE` file, so
the code remains all rights reserved. See `README.md` for the exact status.

License texts and NOTICE files are bundled in the APK:
`app/src/main/assets/licenses/`. The app shows them under “About” →
“Licenses”.

## Components in the APK

### PP-OCRv5 mobile (detection)

- Copyright: PaddlePaddle authors.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx
- File: `app/src/main/assets/ocr/det.onnx` (4,826,518 bytes,
  md5 `198253963920c4aecfb7a491095963ca`).
- Use: text detection in the on-device OCR engine.

### Calfa tiny (recognition)

- Copyright: © Calfa.
- License: **CC BY-NC 4.0** (Attribution-NonCommercial 4.0 International),
  https://creativecommons.org/licenses/by-nc/4.0/; text —
  `assets/licenses/LICENSE-CC-BY-NC-4.0.txt`.
- Source: https://github.com/calfa-co/hye-paddle (v1.0.0)
- Model: https://huggingface.co/calfa-co/hye-paddle
- File: `app/src/main/assets/ocr/rec.onnx` (2,354,562 bytes,
  md5 `bdd1a186ed2523adeab95b5e44832ef2`); dictionary
  `app/src/main/assets/ocr/calfa_dict.txt` (397 lines,
  md5 `a1c3d57b86f96a3673da15f59eaed4be`).
- Use: Armenian text recognition (CTC). **Shipped in the APK.**
- Attribution: "Armenian OCR model © Calfa, licensed under CC BY-NC 4.0."
- Changes: model used as published; no retraining by Nkarlens.

### ONNX Runtime (Android)

- Copyright: Microsoft Corporation.
- License: **MIT**; text — `assets/licenses/LICENSE-MIT.txt`.
- Source: https://github.com/microsoft/onnxruntime
- Use: on-device inference runtime for PP-OCRv5 and Calfa tiny.

### CTranslate2

- Copyright: 2018- SYSTRAN; 2019- The OpenNMT Authors.
- License: **MIT**; text — `assets/licenses/LICENSE-MIT.txt`.
- Source: https://github.com/OpenNMT/CTranslate2
- Use: inference runtime for the NLLB-200 and Tatoeba translation model packs.

### SentencePiece

- Copyright: Google Inc.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://github.com/google/sentencepiece
- Use: tokenization for the NLLB-200 and Tatoeba translation model packs.

### Ruy

- Copyright: Google LLC.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://github.com/google/ruy
- Use: CPU matrix multiplication backend linked into the Android CTranslate2 build.

### cpu_features

- Copyright: Google LLC.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://github.com/google/cpu_features
- Use: CPU feature detection linked into the Android CTranslate2 build.

### Abseil

- Copyright: The Abseil Authors.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://github.com/abseil/abseil-cpp
- Use: status/string utilities linked into the Android SentencePiece build.

### LLVM libc++ (Android NDK runtime)

- Copyright: The LLVM Project.
- License: **Apache 2.0 with LLVM Exceptions**; texts —
  `assets/licenses/LICENSE-APACHE-2.0.txt` and
  `assets/licenses/LICENSE-LLVM-EXCEPTION.txt`.
- Source: https://libcxx.llvm.org/
- Use: C++ runtime (`libc++_shared.so`) required by the native translation
  libraries.

### AndroidX / AppCompat / RecyclerView / Lifecycle / Activity / CameraX / ExifInterface

- Copyright: The Android Open Source Project.
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Source: https://developer.android.com/jetpack/androidx
- Use: Android UI, lifecycle, camera and image-orientation libraries.

### Tetrak `easyocr-armenian` wordlist (CC BY-SA 4.0)

- Copyright: Tetrak Armenian OCR project.
- License: wordlist **CC BY-SA 4.0** (recognizer weights are Apache 2.0 and
  are **not** shipped); text — `assets/licenses/LICENSE-CC-BY-SA-4.0.txt`.
- Source: https://huggingface.co/tetrak/easyocr-armenian
- Shipped: `app/app/src/main/assets/spell/freq.tsv.gz` (573,286 bytes) —
  130,762 word forms with frequencies, used only to rank spelling-correction
  candidates and to build the protected-word lists. Changes: normalized to
  lowercase, sorted, deterministic gzip. The derived list remains
  **CC BY-SA 4.0**. Attribution: Tetrak Armenian OCR project.
- Status: wordlist shipped 2026-12-02 as part of the safe normalizer; the
  recognizer weights were evaluated and rejected for v1.

### HySpell Armenian dictionaries (MIT)

- License: **MIT**; `Copyright (c) 2017 hyspell.com`; text —
  `assets/licenses/LICENSE-MIT.txt`. The full author's memo and MIT permission
  notice are reproduced in `tools/spell-assets/HYSPELL-LICENSE.md`.
- Source: https://github.com/hyspell/HySpell_3.0.1 (`hy-r`, reformed
  orthography).
- Shipped: word forms derived from `hy-r.dic` are included in the exact
  front-coded list `app/app/src/main/assets/spell/forms.bin` (2,102,952
  bytes, 273,333 forms together with the Tetrak list) and in the Bloom
  fallback `app/app/src/main/assets/spell/forms.bloom` (341,679 bytes).
  Only the list of valid word forms is used; no HySpell code is linked.
- Changes: word forms extracted and front-coded.

### ArmTDP-NER (Apache 2.0)

- License: **Apache 2.0**; full text in
  `assets/licenses/LICENSE-APACHE-2.0.txt` and
  `tools/spell-assets/ARMTDP-LICENSE`.
- Source: https://github.com/myavrum/ArmTDP-NER (ArmTDP named-entity corpus,
  Eastern Armenian).
- Shipped: token lists extracted from PERSON, ORGANIZATION, FACILITY and
  PRODUCT annotations, lowercased and filtered:
  `app/app/src/main/assets/spell/protected_names.bin` (1,803 words) and
  `app/app/src/main/assets/spell/protected_brands.bin` (1,970 words).
  Changes: annotation spans split into tokens, filtered, sorted, front-coded.
- Status: shipped 2026-12-02 as part of the safe normalizer.

### Android `TextToSpeech` (system service) — wrapper only

- Part of the Android platform API (`android.speech.tts.TextToSpeech`).
- **No engine and no voice model is bundled.** RHVoice, eSpeak NG, SherpaTTS
  and Piper remain external, user-installed engines selected in Android
  settings, each under its own license; Nkarlens only calls the system
  service, and the user-installed engine and Armenian voice are separate apps
  under their own licenses.
- Candidate for offline Armenian: **RHVoice** (Eastern Armenian), a separate
  app. RHVoice core is LGPL-2.1+; builds with MAGE are GPL-3.0+, and individual
  voices have separate licenses, including CC BY-NC-ND 4.0 for some RHVoice Lab
  voices. Do not bundle it without a license review.
- **eSpeak NG** supports Armenian but is **GPL-3.0+**; not planned to bundle it
  without a separate decision about copyleft obligations.

## Translation model packs (separate download, not in APK)

### NLLB-200 distilled 600M — Armenian → Russian

- Copyright: Meta AI / the NLLB team.
- License: **CC BY-NC 4.0** (Attribution-NonCommercial 4.0 International),
  https://creativecommons.org/licenses/by-nc/4.0/; text —
  `assets/licenses/LICENSE-CC-BY-NC-4.0.txt`.
- Base model: https://huggingface.co/facebook/nllb-200-distilled-600M
- CTranslate2 INT8 conversion used by Nkarlens:
  https://huggingface.co/luigi000/nllb-200-distilled-600M-ct2-int8
- Pack: `hy-ru/` with `model.bin` (622,596,105 bytes,
  md5 `b0379febb651d0ee947d0e5a97702ab3`), `config.json`,
  `shared_vocabulary.json`, `source.spm`, `target.spm`, `nllb_tags.txt`
  (`hye_Armn` / `rus_Cyrl`) and optional `decode.txt`.
- Use: offline Armenian → Russian translation. Model files are distributed as
  a separate model pack, not embedded in the APK. Commercial use is not
  permitted without a separate license from the model rights holder.
- Changes: converted to CTranslate2 INT8 by the conversion publisher; Nkarlens
  adds the language tags and decoding settings required by its JNI wrapper.

### Tatoeba-Challenge `hye-eng-bt` (Neurora, 2025) — Armenian → English

- Copyright: Neurora; training data — Tatoeba-Challenge (CC0/individual
  sentence licenses, see model card).
- License: **Apache 2.0**; text — `assets/licenses/LICENSE-APACHE-2.0.txt`.
- Sources:
  - https://huggingface.co/Neurora/opus-tatoeba-hye-eng-bt (back-translated)
  - Base model: https://huggingface.co/Neurora/opus-tatoeba-hye-eng
- Pack: `hy-en/` with `model.bin` (76,187,345 bytes), `config.json`,
  `shared_vocabulary.json`, `source.spm`, `target.spm`.
- Use: offline Armenian → English translation. Model files are distributed as
  a separate model pack, not embedded in the APK.
- Changes: converted to CTranslate2 INT8 by the Nkarlens project on
  2026-11-21 from the published safetensors release; recipe and corpus
  evaluation: `docs/research/2026-11-21-en-translation-spike.md`.

## Development-only, not included in the app

### Noto Sans Armenian

- Copyright: Google LLC.
- License: **SIL Open Font License 1.1**.
- Source: https://fonts.google.com/noto/specimen/Noto+Sans+Armenian
- Use: rendering the synthetic OCR corpus in `tools/ocr-bench/`.

### Calfa `hye-calfa-n` (evaluated; removed from the repository 2026-11-20)

- Copyright: © Calfa.
- License: **CC BY-NC 4.0** (Attribution-NonCommercial 4.0 International),
  https://creativecommons.org/licenses/by-nc/4.0/.
- Source: https://github.com/calfa-co/hye-tesseract
- Model card: https://huggingface.co/calfa-ai/hye-tesseract
- History: the Tesseract-format model was kept at
  `tools/ocr-models/hye-calfa.traineddata` (3,546,877 bytes, md5
  `9552c282177fc74d9191fadd4e3cb3ae`) for manual comparison; after the
  25-photo corpus benchmark (2026-11-20) rejected the drop-in, the file and
  its switch tooling were removed from the repository. It was never packaged
  into the APK. Commercial use is not permitted under this license.
- Note: the Paddle-format `paddle-calfa-tiny` from the same authors is the
  model shipped in the APK (see "Calfa tiny (recognition)" above).

### Wikidata — brand and name labels (CC0 1.0)

- License: **CC0 1.0** (public-domain dedication).
- Source: https://query.wikidata.org/ (company/brand and given/family-name
  labels in Armenian; retrieval script
  `tools/spell-assets/fetch_wikidata.py`, 2026-12-02).
- Shipped: **no Wikidata data is currently shipped.** The SPARQL endpoint
  returned 502 on 2026-12-02, so `sources/brands_wikidata.txt` and
  `sources/names_wikidata.txt` are empty. The shipped
  `protected_brands.bin` / `protected_names.bin` contain only the manual
  seed and ArmTDP-NER extracts.
- Status: CC0, attribution not required; not currently redistributed.

### Tesseract4Android / Tesseract OCR — removed

- Previously used as the Android wrapper around Tesseract 5 and the v1
  recognition engine; removed in the Paddle OCR migration, no longer shipped.

### Whisper / Armenian ASR (research only)

- OpenAI Whisper code and model weights: **MIT**.
- `Chillarmo/whisper-base-armenian`: **Apache 2.0** per model card, ~72.6M
  parameters. Verify the model card and training-data terms before shipping.
- Vosk: **Apache 2.0**, but no official Armenian model; not selected.
- Not included in the app; the voice translator is still a research spike.

## Explicitly not distributed

- The temporary `offline-translator` AAR used by `spike/`: no license file was
  found in its source repository, so it must not be committed or shipped.
- The real receipt photo used for OCR experiments: contains personal data and
  must never be committed or included in reports.
- Desktop OCR corpora, test photos and host-side model copies: used only for
  testing, not part of the application or its model packs.

## Release license checklist

Before publishing an APK/model pack, confirm and record:

- [ ] Nkarlens source-code license: **not selected**; no `LICENSE` file, so the
      code is all rights reserved. A license will be selected separately;
- [x] bundled OCR models in the APK: PP-OCRv5 mobile det (**Apache 2.0**) and
      Calfa tiny `paddle-calfa-tiny` (**CC BY-NC 4.0**,
      https://creativecommons.org/licenses/by-nc/4.0/) — attribution in
      “About” and here; Apache 2.0 and CC BY-NC 4.0 texts included in the
      distribution; do not use Calfa in a commercial build without a separate
      license;
- [x] Calfa `hye-calfa-n` (**CC BY-NC 4.0**): removed from the repo 2026-11-20
      (drop-in rejected by the 25-photo benchmark); never included in the
      APK/model packs; do not use Calfa in a commercial build without a separate
      license;
- [x] licenses for NLLB-200 distilled 600M (**CC BY-NC 4.0**) and
      Tatoeba-Challenge `hye-eng-bt` (**Apache 2.0**) and model-pack
      distribution terms: attribution and license texts included;
- [x] native dependency licenses: ONNX Runtime (MIT), CTranslate2 (MIT),
      SentencePiece, Ruy, cpu_features, Abseil (Apache 2.0), LLVM libc++
      (Apache 2.0 with LLVM Exceptions);
- [x] AndroidX/AppCompat/RecyclerView/Lifecycle (Apache 2.0);
- [x] include license texts and NOTICE files required by Apache 2.0 components
      in the distribution;
- [x] verify model packs are not inside the APK and that users receive them
      separately under terms compatible with the model licenses;
- [x] TTS: confirm Nkarlens only calls the system engine; if RHVoice/eSpeak NG
      is embedded, complete GPL/LGPL and voice license review;
- [ ] ASR: confirm Whisper and `whisper-base-armenian` licenses, model-card
      terms and training-data terms before including the model in a build;
- [ ] transliteration: if tables come from an external source, record its
      license; if written from scratch, record authorship;
- [ ] record the date and commit at which the audit was completed.
