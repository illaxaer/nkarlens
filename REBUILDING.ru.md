# Пересборка Nkarlens

[English](REBUILDING.md) | **Русский** · [README](README.ru.md)

Обычная сборка APK не требует пересборки моделей: OCR-модели и нативные
библиотеки уже лежат в репозитории. Этот документ — для случаев, когда нужно
обновить CTranslate2/SentencePiece, пересобрать JNI, собрать новый model pack
или воспроизвести OCR-ассеты.

Команды ниже выполняются из корня `app/` (в полном репозитории — из
`<полный-репозиторий>/app`, в отдельном репозитории — из его корня).

## Что нужно

- JDK 17;
- Android SDK: `platforms;android-36`, `build-tools;36.0.0`;
- Android NDK `27.0.12077973`;
- CMake `3.31.6`;
- Python 3.10+ и `pip` для конвертации моделей;
- `git`, `unzip`, `readelf`, `keytool`, `base64`.

Пути к SDK/NDK/CMake можно переопределить переменными `ANDROID_HOME`, `NDK`,
`CMAKE_BIN`.

## 1. Нативные библиотеки

Скрипты лежат в `tools/native/`. Они собирают CTranslate2 и SentencePiece под
`arm64-v8a`, Android API 28, `c++_shared`, с 16 KB page alignment.

### CTranslate2

```bash
./tools/native/build-ctranslate2-android.sh
```

По умолчанию: CTranslate2 `v4.8.5`, рабочая папка
`/tmp/opencode/ct2-android`, результат
`/tmp/opencode/ct2-android/out/arm64-v8a/libctranslate2.so`.
Переопределения: `WORK_DIR`, `CT2_VERSION`, `NDK`, `CMAKE_BIN`.

### SentencePiece

Нужны host-бинарники `protoc` и `flatc`:

```bash
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
```

По умолчанию: SentencePiece `v0.2.3`, результат
`/tmp/opencode/ct2-android/out/arm64-v8a/libsentencepiece.so`.
Переопределения: `WORK_DIR`, `SPM_VERSION`, `NDK`, `CMAKE_BIN`, `PROTOC`,
`FLATC`.

### JNI-обёртка

```bash
./tools/native/build-nkarlens-translator.sh
```

Скрипт собирает `app/src/main/cpp` и копирует в
`app/src/main/jniLibs/arm64-v8a/`:

```text
libctranslate2.so
libsentencepiece.so
libnkarlens_translator.so
libc++_shared.so
```

Затем библиотеки strip-ятся и проверяются через `llvm-readelf`. Если менялись
исходники JNI, CTranslate2, SentencePiece или NDK — пересоберите все три шага
по порядку и проверьте APK:

```bash
./tools/check-release.sh
```

## 2. Перевод: model packs

Переводчики не входят в APK. Это отдельные ZIP-паки, которые устанавливаются
на телефоне через SAF. В репозитории лежат только скрипт сборки ZIP и
описание формата; сами веса моделей не коммитятся.

### Формат пака

```text
hy-ru/
  model.bin
  config.json
  shared_vocabulary.json
  source.spm
  target.spm
  nllb_tags.txt        # только NLLB: hye_Armn, rus_Cyrl
  decode.txt           # необязательно
hy-en/
  model.bin
  config.json
  shared_vocabulary.json
  source.spm
  target.spm
```

`config.json` — это конфиг CTranslate2, а не Hugging Face. Для NLLB-пака:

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

JNI сам добавляет `</s>` к source tokens и языковые теги NLLB.

### RU: NLLB-200 distilled 600M

Источник: `facebook/nllb-200-distilled-600M` (CC BY-NC 4.0).
Готовая INT8-конверсия, которая использовалась в приложении:
`luigi000/nllb-200-distilled-600M-ct2-int8`.

Вариант A — взять готовый CT2-пак `luigi000/...` и разложить файлы в `hy-ru/`.
Вариант B — сконвертировать самому:

```bash
pip install ctranslate2 transformers sentencepiece
ct2-transformers-converter \
  --model facebook/nllb-200-distilled-600M \
  --output_dir hy-ru \
  --quantization int8
```

Конвертер не всегда копирует tokenizer-файлы. В `hy-ru/` должны лежать
`source.spm`, `target.spm`, `shared_vocabulary.json`. У NLLB один
SentencePiece-файл `sentencepiece.bpe.model` (flores200); скопируйте его
дважды — как `source.spm` и `target.spm`. `shared_vocabulary.json` даёт
конвертер. В готовом паке `luigi000/...` уже есть
`sentencepiece.bpe.model`; переименуйте/скопируйте его в оба имени.
Проверенный файл: 4 852 054 байта, md5
`05c551ae7955b3980d5a9d044eb09d70` (он же лежит как `source.spm` и
`target.spm`).

Добавьте `hy-ru/nllb_tags.txt`:

```text
hye_Armn
rus_Cyrl
```

Рекомендуемый `hy-ru/decode.txt`:

```text
beam_size=4
repetition_penalty=1.1
no_repeat_ngram_size=3
max_decoding_length=256
max_source_tokens=400
```

Проверенные параметры `model.bin`: 622 596 105 байт, md5
`b0379febb651d0ee947d0e5a97702ab3`. Пак ~647 МБ. Лицензия весов —
CC BY-NC 4.0: коммерческое использование требует отдельного разрешения.

### EN: Tatoeba `hye-eng-bt`

Источник: `Neurora/opus-tatoeba-hye-eng-bt` (Tatoeba-Challenge, Apache 2.0),
~105M параметров, Marian/OPUS-формат.

```bash
ct2-transformers-converter \
  --model Neurora/opus-tatoeba-hye-eng-bt \
  --output_dir hy-en \
  --quantization int8
```

Скопируйте `source.spm` и `target.spm` из исходной модели. `nllb_tags.txt`
для EN не нужен: приложение определяет NLLB по наличию этого файла и
использует Marian-режим для `hy-en`. `config.json` должен иметь
`add_source_eos: false`; JNI добавляет `</s>` сам.

Проверенный `hy-en/model.bin`: 76 187 345 байт.

### Сборка ZIP

```bash
./tools/models/make-model-pack.sh \
  /tmp/opencode/nkarlens-models.zip \
  /path/to/hy-ru /path/to/hy-en
```

Скрипт проверяет обязательные файлы, складывает каталоги в ZIP и пишет
`manifest.sha256` с SHA-256 каждого файла. Имя каталога должно быть ровно
`hy-ru` или `hy-en`.

## 3. OCR-ассеты

OCR-модели — фиксированные ассеты APK, а не model pack. Обычная сборка их не
пересоздаёт. Проверенные файлы:

| Файл | Источник | Лицензия | Размер | md5 |
|---|---|---|---|---|
| `assets/ocr/det.onnx` | `PaddlePaddle/PP-OCRv5_mobile_det_onnx` | Apache 2.0 | 4 826 518 | `198253963920c4aecfb7a491095963ca` |
| `assets/ocr/rec.onnx` | `calfa-co/hye-paddle` v1.0.0, Calfa tiny | CC BY-NC 4.0 | 2 354 562 | `bdd1a186ed2523adeab95b5e44832ef2` |
| `assets/ocr/calfa_dict.txt` | словарь из `inference.yml` Calfa | CC BY-NC 4.0 | 397 строк | `a1c3d57b86f96a3673da15f59eaed4be` |

Для воспроизведения `rec.onnx` нужен Paddle-инференс Calfa tiny и
`paddle2onnx` (opset 11–17; проверялся opset 16). Это исследовательская
операция, а не обязательный шаг сборки. После замены файлов обязательно
сверьте md5 и прогоните:

```bash
./tools/check-release.sh
```

`det.onnx` можно взять готовым из Hugging Face
`PaddlePaddle/PP-OCRv5_mobile_det_onnx`; `rec.onnx` и `calfa_dict.txt` —
из релиза `calfa-co/hye-paddle` v1.0.0. Calfa tiny распространяется по
CC BY-NC 4.0; модифицированные версии должны сохранять атрибуцию и
некоммерческий характер.

Полный протокол конверсии Calfa/PP-OCRv5, скрипты сравнения и
desktop-reference лежат в полном репозитории:
`docs/research/2026-11-20-paddle-ocr-engine-design.md`,
`docs/superpowers/specs/2026-11-20-paddle-ocr-engine-design.md` и
`tools/ocr-eval/`. В отдельный репозиторий приложения они не входят, потому
что не нужны для обычной сборки.

## 4. Spell-ассеты

`assets/spell/` — не нейросеть, а словари и бинарные формы HySpell. Они
закоммичены; для обычной сборки пересборка не нужна. Источники и лицензии:

- Tetrak wordlist — CC BY-SA 4.0 (`freq.tsv.gz`);
- HySpell forms — MIT (`forms.bin`, `forms.bloom`, `protected_*.bin`);
- ArmTDP-NER списки — Apache 2.0 (`protected_names.bin`, `protected_brands.bin`).

Скрипты генерации и проверки лежат в полном репозитории в
`tools/spell-assets/`; в публикуемую папку `app/` они не входят, потому что
готовые ассеты уже лежат в `assets/spell/`.

## 5. Проверка после пересборки

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./tools/check-release.sh
```

`check-release.sh` проверит APK, лицензионные ассеты, md5 OCR-моделей,
16 KB alignment и zipalign. Подписанный release собирается отдельно:

```bash
NKARLENS_RELEASE_STORE_FILE=... \
NKARLENS_RELEASE_STORE_PASSWORD=... \
NKARLENS_RELEASE_KEY_ALIAS=... \
NKARLENS_RELEASE_KEY_PASSWORD=... \
./gradlew :app:assembleRelease
```

Ключи и пароли не коммитятся; см. раздел «Подписанный release» в
[`README.ru.md`](README.ru.md).
