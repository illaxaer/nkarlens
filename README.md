# Nkarlens — приложение

Nkarlens: офлайн-приложение для распознавания армянского текста и перевода на
русский или английский; режимы «Список» (фото → блоки) и «Lens» (живое превью
с оверлеем). Название — Nkarlens; пакет `dev.nkarlens`,
`minSdk 28`, `targetSdk 36`, только
`arm64-v8a`, JDK 17. В APK **нет** разрешения `INTERNET`.

## Сборка

```bash
cd /home/o/work/armper/app
ANDROID_HOME=/home/o/android-sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Локальная проверка:

```bash
ANDROID_HOME=/home/o/android-sdk ./gradlew :app:lintDebug
```

## Модели

- OCR-модели — PP-OCRv5 mobile det (Apache 2.0) + Calfa tiny rec (CC BY-NC 4.0,
  https://creativecommons.org/licenses/by-nc/4.0/) через ONNX Runtime 1.25.1
  (intraOp=2/interOp=1); лежат в `app/src/main/assets/ocr/` (`det.onnx`,
  `rec.onnx`, `calfa_dict.txt`), зафиксированы в git, md5 проверяются релизным
  гейтом. Фото — 2000 px по длинной стороне, Lens — 960 px.
- OPUS-MT `hy-ru` и `hy-en` — отдельные model packs, не в APK.
- Установка с телефона: нажмите «Установить модель» и выберите ZIP-архив.
  В архиве должны быть каталоги `hy-ru/` и/или `hy-en/` (можно внутри одной
  обёрточной папки). В каждом каталоге обязательны:

```text
model.bin
config.json
shared_vocabulary.json
source.spm
target.spm
```

Приложение проверяет набор, распаковывает его во временный каталог и атомарно
заменяет старую модель в
`/storage/emulated/0/Android/data/dev.nkarlens/files/models/nmt/`. adb не нужен.

Собрать ZIP из уже скачанных каталогов:

```bash
./tools/models/make-model-pack.sh nkarlens-models.zip /path/to/hy-ru [/path/to/hy-en]
```

Можно и вручную положить каталоги `hy-ru/` и `hy-en/` в
`Android/data/dev.nkarlens/files/models/nmt/` — приложение увидит их при
следующем запуске.

Без model pack приложение всё равно запускается: OCR и детерминированный разбор
чеков работают, свободный текст остаётся без перевода с пояснением в карточке.

## Перевод

В v1 используется OPUS-MT (Apache 2.0, CTranslate2 INT8, 133.2 МБ на обе пары).
Перевод идёт через собственный JNI-слой `libnkarlens_translator.so`, собранный из
исходников CTranslate2 v4.8.5 (MIT) и SentencePiece v0.2.3 (Apache 2.0).
Готовые `arm64-v8a` библиотеки лежат в `app/src/main/jniLibs/arm64-v8a/` и
упакованы в APK; все ELF-библиотеки имеют `LOAD` alignment `0x4000` (16 КБ).
Старый `offline-translator.aar` больше не используется.

Пересборка нативных библиотек (нужны NDK 27.0.12077973 и CMake 3.31.6):

```bash
./tools/native/build-ctranslate2-android.sh
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
./tools/native/build-nkarlens-translator.sh
```

## TTS

Озвучка выделенного блока работает через системный TTS Android. Nkarlens сам
не содержит ни движка, ни голосовой модели, не запрашивает разрешение
`INTERNET`; разрешения в APK — `CAMERA` (режим Lens) и внутреннее
`dev.nkarlens.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.

Как включить озвучку:

1. Установите движок с армянским голосом:
   - **RHVoice** (голос Arpi, восточноармянский) — Google Play;
   - или **eSpeak NG** (армянский) — F-Droid.
2. В настройках Android сделайте его основным TTS-движком
   («Речь» / Text-to-speech engine), можно через кнопку «Настройки TTS»
   в панели озвучки.
3. В Nkarlens нажмите на карточку блока — внизу появится панель с текстом —
   и нажмите «Озвучить». Там же «Стоп», выбор «Голос» и «Повторить поиск».

Если армянского голоса нет, панель покажет подсказку установить RHVoice или
eSpeak NG. Голоса, требующие сеть, отфильтровываются в
`SystemTtsEngine.voices()`, поэтому остаются только офлайн-голоса.

Слой озвучки — пакет `tts/` (`TtsEngine`, `TtsVoice`,
`ArmenianVoiceSelector`, `TtsPreferences`, `TtsEngineRegistry`,
`TtsController`, `SystemTtsEngine`). Выделение слов/строк и транскрипция
(латиница/русская) реализованы в режиме Lens v1.2 и панели выделения.
Проверка на реальном устройстве с RHVoice (Arpi) и eSpeak NG пока не
выполнялась.

## Архитектура

- `image/` — `BitmapLoader`: загрузка bitmap с EXIF, точный downscale
  (кап 4096 по длинной стороне).
- `ocr/` — `OcrEngine`, `BlockSegmenter`, `OcrModels`; `ocr/paddle/` —
  `PaddleOcrEngine` (ONNX Runtime: det + rec, закрытие тензоров, откат
  частичной инициализации), `DetPreprocess`/`DetPostprocess` (порог 0.3,
  box_thresh 0.6 по компоненте, unclip 1.5, packed-ресайзы),
  `RecPreprocess` (h=48, поворот высоких строк), `CtcDecoder`,
  `OcrModelAssets`.
- `lens/` — анализ кадров CameraX (YUV→RGB, детектор изменения кадра,
  троттлинг ~5 с), сборка `LensState`.
- `selection/` — `SelectionController` (hit-testing слов/строк).
- `text/` — `TextNormalizer`, `ReceiptParser`, `Glossary`, `ReceiptRenderer`,
  `ProtectedText` (защита чисел/дат/телефонов перед NMT),
  `ArmenianTransliterator` (ISO 9985 + практическая русская),
  `ProperNounDetector`.
- `translate/` — `Translator`, `NativeTranslator`, `NativeBridge`,
  `JniNativeBridge`, `NativeTranslatorFactory`, `BlockTranslator`,
  `TextChunker`, `TranslationCache`, `ModelLocator`, `ModelPackInstaller`.
- `tts/` — `TtsEngine`, `TtsVoice`, `ArmenianVoiceSelector`, `TtsPreferences`,
  `TtsEngineRegistry`, `TtsController`, `SystemTtsEngine` (нижняя панель
  озвучки в `ui/MainActivity`).
- `app/src/main/cpp/` — JNI-обёртка CTranslate2 + SentencePiece.
- `ui/` — `MainActivity`, `NkarlensViewModel`, `BlockAdapter`, `PhotoBoxView`,
  `OverlayView` (Lens), `CoordinateMapper`, `JobCoordinator`.
- `domain/` — `Language`, `BlockInput`, `TranslatedBlock`, `LensState`,
  `UiState`.
- `common/` — `CloseableGate` (сериализация работы против `close()`).

## Тесты

272 JVM-теста (v1 + TTS-слой + Lens + OCR/Paddle + чанкинг перевода +
абзацная сегментация + concurrency seams + golden-кроссчек
дет-постпроцесса):

```bash
ANDROID_HOME=/home/o/android-sdk ./gradlew :app:testDebugUnitTest
```

Покрыты: препроцессинг/постпроцессинг Paddle (точные границы unclip, кап
кандидатов, идентичность пикселей, компонентное среднее, бит-в-бит
packed-ресайзы), CTC-декодер, golden-кроссчек дет-постпроцесса против
десктопного reference (≤2 px), нормализация текста, парсер чеков (суммы, даты,
телефоны, НДС, скидки, товары), глоссарий, защита/восстановление чисел, рендер
чека, транслитерация, кэш переводов, поиск model pack, установка model pack
из ZIP (включая path traversal и замену старой модели),
`NativeTranslator`/`NativeBridge` (на fake bridge), чанкинг длинных блоков,
стратегии `BlockTranslator`, Lens (гейтинг кадров, hit-testing) и TTS-слой
(`ArmenianVoiceSelector`, `TtsEngineRegistry`, `TtsController` на
fake-движке), concurrency (`CloseableGate`, `JobCoordinator`).

## Ограничения

- Проверено на Sony CQ30015DPE (Android 9, `arm64-v8a`); нужен более
  широкий парк устройств и проверка 16 KB page size.
- Нативные библиотеки собраны; на устройстве (Tesseract-эпоха) проверены
  реальные OPUS-MT pack `hy-ru`/`hy-en`, оба направления переводят, длинные
  блоки чанкуются. После замены OCR на Paddle перевод на устройстве не
  перепроверялся — в планах manual-чеклист. Качество на шумных
  исторических страницах остаётся низким.
- OPUS-MT слаб на чековых строках; поэтому суммы/даты/телефоны/валюту
  обрабатывает `ReceiptParser`, а NMT — только свободный текст.
- OCR сверен с десктопным reference на контрольных фото и корпусе 25 фото
  (`docs/testing/e2e-matched-reference.md`); систематической метрики
  CER/WER по корпусу нет.
- Фото-OCR на устройстве: ~9–12 с на фото (Sony Android 9) — отложенный
  вопрос производительности.
- Calfa tiny rec (CC BY-NC 4.0) поставляется в APK с атрибуцией;
  дистрибуция приложения некоммерческая, для коммерческой сборки нужна
  отдельная лицензия Calfa.
- Лицензионный аудит всех компонентов и model packs ещё не завершён; см.
  `THIRD_PARTY_NOTICES.md`.
- Название — Nkarlens, `applicationId` — `dev.nkarlens`; лицензия кода ещё не утверждена.
