# Armper v1 — приложение

Финальная v1: офлайн-приложение для распознавания армянского текста и перевода на
русский или английский. Пакет `dev.armper`, `minSdk 28`, `targetSdk 36`, только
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

- OCR-модель Calfa `hye-calfa-n` лежит в `app/src/main/assets/tessdata/hye.traineddata`
  и копируется в `filesDir/tessdata/` при первом запуске.
- OPUS-MT `hy-ru` и `hy-en` — отдельные model packs, не в APK. Положить в
  app-specific storage:

```text
/storage/emulated/0/Android/data/dev.armper/files/models/nmt/hy-ru/
  model.bin
  config.json
  shared_vocabulary.json
  source.spm
  target.spm
/storage/emulated/0/Android/data/dev.armper/files/models/nmt/hy-en/
  ... те же файлы
```

Без model pack приложение всё равно запускается: OCR и детерминированный разбор
чеков работают, свободный текст остаётся без перевода с пояснением в карточке.

## Перевод

В v1 используется OPUS-MT (Apache 2.0, CTranslate2 INT8, 133.2 МБ на обе пары).
Для локальной отладки можно положить `app/libs/offline-translator.aar`; он
**не коммитится** и является release blocker: у AAR нет лицензии, он только
`arm64-v8a` и содержит 4 KB LOAD alignment (риск для 16 KB page devices).
Чистая замена — CTranslate2 JNI (вариант A) или ONNX Runtime (вариант B), см.
design doc.

## Архитектура

- `image/` — загрузка bitmap с EXIF, downscale до 1536, grayscale + Otsu.
- `ocr/` — `OcrEngine`, `TesseractOcrEngine` (bbox/confidence через
  `ResultIterator`), `BlockSegmenter`, `TessdataManager`.
- `text/` — `TextNormalizer`, `ReceiptParser`, `Glossary`, `ReceiptRenderer`,
  `ProtectedText` (защита чисел/дат/телефонов перед NMT).
- `translate/` — `Translator`, `ReflectiveOfflineTranslator` (временный AAR),
  `BlockTranslator`, `TranslationCache`, `ModelLocator`.
- `ui/` — `MainActivity`, `ArmperViewModel`, `BlockAdapter`, `PhotoBoxView`.
- `domain/` — `Language`, `BlockInput`, `TranslatedBlock`, `UiState`.

## Тесты

78 JVM-тестов:

```bash
ANDROID_HOME=/home/o/android-sdk ./gradlew :app:testDebugUnitTest
```

Покрыты: OCR-геометрия и Otsu, нормализация текста, парсер чеков (суммы, даты,
телефоны, НДС, скидки, товары), глоссарий, защита/восстановление чисел, рендер
чека, кэш переводов, поиск model pack, стратегии `BlockTranslator`.

## Ограничения

- Нет проверки на реальном устройстве в этой сессии (adb не запускался).
- Временный AAR без лицензии нельзя шипить.
- OPUS-MT слаб на чековых строках; поэтому суммы/даты/телефоны/валюту
  обрабатывает `ReceiptParser`, а NMT — только свободный текст.
- Один реальный чек в OCR-бенчмарке; нужен корпус 20–30 фото.
- Calfa `hye-calfa-n` — CC BY-NC 4.0, только некоммерческое использование.
- Название приложения, `applicationId` и лицензия кода ещё не утверждены.
