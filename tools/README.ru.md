# app/tools

[English](README.md) | **Русский** · [README приложения](../README.ru.md)

Скрипты, которые нужны для сборки, проверки и пересборки Nkarlens. Каталог
входит в публикуемую папку `app/`, поэтому команды ниже работают и в полном
репозитории (из `app/`), и в отдельном репозитории, где `app/` — корень.

## `check-release.sh`

Полный локальный и CI-gate. Запускать из корня `app/`:

```bash
./tools/check-release.sh
```

Что делает:

1. `:app:testDebugUnitTest` и `:app:lintDebug`.
2. `:app:assembleDebug`.
3. Проверяет, что в APK нет `INTERNET`/`ACCESS_NETWORK_STATE`.
4. Проверяет `dev.nkarlens`, `minSdk 28`, `targetSdk 36`, `arm64-v8a`.
5. Проверяет OCR/spell/license-ассеты, отсутствие лишних ассетов, ORT/JNI.
6. Сверяет md5 `det.onnx`, `rec.onnx`, `calfa_dict.txt`.
7. Проверяет 16 KB alignment нативных библиотек и `zipalign`.
8. Печатает размер, md5 и sha256 APK.

Требования: JDK 17, Android SDK с `build-tools;36.0.0`, `unzip`, `readelf`,
`md5sum`, `sha256sum`.

## `check-native-alignment.sh`

Проверяет, что все `LOAD`-сегменты `lib/*/*.so` выровнены на `0x4000`:

```bash
./tools/check-native-alignment.sh app/build/outputs/apk/debug/app-debug.apk
```

Вызывается из `check-release.sh`; отдельно нужен для диагностики.

## `native/`

Скрипты пересборки нативных библиотек. Подробная инструкция — в
[`../REBUILDING.ru.md`](../REBUILDING.ru.md). Кратко:

```bash
./tools/native/build-ctranslate2-android.sh
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
./tools/native/build-nkarlens-translator.sh
```

Третий скрипт копирует `libctranslate2.so`, `libsentencepiece.so`,
`libnkarlens_translator.so` и `libc++_shared.so` в
`app/src/main/jniLibs/arm64-v8a/`. Нормальная сборка APK использует уже
закоммиченные `.so`; пересборка нужна только при смене CTranslate2,
SentencePiece, NDK или JNI-кода.

## `models/make-model-pack.sh`

Собирает ZIP-пак для импорта через SAF:

```bash
./tools/models/make-model-pack.sh nkarlens-models.zip /path/to/hy-ru [/path/to/hy-en]
```

Каталог должен называться `hy-ru` или `hy-en` и содержать `model.bin`,
`config.json`, `shared_vocabulary.json`, `source.spm`, `target.spm`.
Для NLLB дополнительно нужен `nllb_tags.txt`; `decode.txt` необязателен.
Скрипт добавляет `manifest.sha256` с SHA-256 каждого файла.

## Совместимость с полным репозиторием

В полном репозитории в `tools/` остались тонкие обёртки на эти же скрипты,
поэтому старые команды `./tools/check-release.sh`,
`./tools/native/...` и `./tools/models/...` продолжают работать.
