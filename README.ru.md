<p align="center">
  <img src="docs/icon.png" width="96" height="96" alt="Иконка Nkarlens">
</p>

# Nkarlens — приложение

[English](README.md) | **Русский**

Nkarlens: офлайн-приложение для распознавания армянского текста и перевода на
русский или английский; режимы «Список» (фото → блоки) и «Lens» (живое превью
с оверлеем). Название — Nkarlens (от армянского «նկար» — nkar,
«рисунок/картина/изображение» + «lens»); пакет `dev.nkarlens`,
`minSdk 28`, `targetSdk 36`, только
`arm64-v8a`, JDK 17. В APK **нет** разрешения `INTERNET`.

## Скриншоты

| Список: OCR + перевод | Lens: живой оверлей |
|---|---|
| <img src="docs/screenshots/01-list-translation.png" width="320" alt="Режим списка: чек, OCR-блоки и русский перевод"> | <img src="docs/screenshots/02-lens-overlay.png" width="320" alt="Режим Lens: армянский текст и русский перевод поверх кадра"> |
| **Пустой экран** | **Меню** |
| <img src="docs/screenshots/03-empty-state.png" width="320" alt="Пустой экран списка с кнопками камеры и галереи"> | <img src="docs/screenshots/04-menu.png" width="320" alt="Меню с настройками, «О приложении» и Debug"> |
| **О приложении / лицензии** | **Пустой экран (English)** |
| <img src="docs/screenshots/05-about.png" width="320" alt="Диалог «О приложении» с версией, атрибуцией моделей и лицензиями"> | <img src="docs/screenshots/06-empty-state-en.png" width="320" alt="Английский пустой экран списка с кнопками камеры и галереи"> |
| **Lens: распознавание** | **Lens: перевод поверх кадра** |
| <img src="docs/screenshots/07-lens-recognizing.png" width="320" alt="Камера Lens сканирует армянский плакат, статус Armenian found, recognizing"> | <img src="docs/screenshots/08-lens-translated.png" width="320" alt="Оверлей Lens с распознанными армянскими блоками и английским переводом выбранного блока"> |
| **Список (English)** | **Настройки** |
| <img src="docs/screenshots/09-list-translation-en.png" width="320" alt="Режим списка на армянском плакате: пронумерованные OCR-блоки и английский перевод"> | <img src="docs/screenshots/10-settings.png" width="320" alt="Диалог настроек: язык приложения, model packs, безопасный нормализатор и качество перевода"> |

Скриншоты сделаны на Sony Xperia XA2 Plus (Android 9); интерфейс локализован на
русский и английский.

## Документация

- [`ARCHITECTURE.ru.md`](ARCHITECTURE.ru.md) — идея, цели/не-цели, потоки
  данных, слои, приватность. English: [`ARCHITECTURE.md`](ARCHITECTURE.md).
- [`REBUILDING.ru.md`](REBUILDING.ru.md) — пересборка
  CTranslate2/SentencePiece/JNI, OCR-ассетов и translation model packs.
  English: [`REBUILDING.md`](REBUILDING.md).
- [`tools/README.ru.md`](tools/README.ru.md) — релизный gate и служебные
  скрипты. English: [`tools/README.md`](tools/README.md).
- [`THIRD_PARTY_NOTICES.ru.md`](THIRD_PARTY_NOTICES.ru.md) — лицензии и
  атрибуция; копия для APK лежит в
  [`app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md`](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md).
  English: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Сборка

### Что нужно

- JDK 17;
- Android SDK: `platforms;android-36`, `build-tools;36.0.0`;
- `ANDROID_HOME` или `local.properties` с путём к SDK;
- Linux/macOS и shell; NDK нужен только для пересборки нативных библиотек.

Обычная сборка использует уже лежащие в репозитории OCR-модели, нативные
библиотеки и лицензионные ассеты. Она ничего не скачивает и не требует сети.

```bash
git clone <url-репозитория> nkarlens
cd nkarlens

export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Если это полный монорепозиторий, команды выполняются из его каталога `app/`.
Если опубликован только каталог `app/`, его содержимое — корень репозитория,
и команды те же.

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Полная локальная проверка (тесты, lint, APK, permissions, assets, md5,
16 KB alignment, zipalign):

```bash
./tools/check-release.sh
```

Только lint:

```bash
ANDROID_HOME=/path/to/android-sdk ./gradlew :app:lintDebug
```

## Подписанный release

`assembleRelease` без переменных окружения собирает unsigned APK. Для подписи
нужен собственный Android keystore (GitHub его не создаёт):

```bash
export NKARLENS_RELEASE_STORE_FILE="$HOME/.android/keystores/nkarlens-release.jks"
export NKARLENS_RELEASE_STORE_PASSWORD='...'
export NKARLENS_RELEASE_KEY_ALIAS='nkarlens'
export NKARLENS_RELEASE_KEY_PASSWORD='...'
./gradlew :app:assembleRelease
```

## Модели

- OCR-модели — PP-OCRv5 mobile det (Apache 2.0) + Calfa tiny rec (CC BY-NC 4.0,
  https://creativecommons.org/licenses/by-nc/4.0/) через ONNX Runtime 1.25.1
  (intraOp=2/interOp=1); лежат в `app/src/main/assets/ocr/` (`det.onnx`,
  `rec.onnx`, `calfa_dict.txt`), зафиксированы в git, md5 проверяются релизным
  гейтом. Фото — 2000 px по длинной стороне, Lens — 960 px.
- Перевод — отдельные model packs, не в APK:
  - русский: NLLB-200 distilled 600M, CTranslate2 INT8, CC BY-NC 4.0;
  - английский: Tatoeba-Challenge `hye-eng-bt` (Neurora), CTranslate2 INT8,
    Apache 2.0.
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

Для NLLB-пака дополнительно нужен `nllb_tags.txt` (две строки: `hye_Armn`
и `rus_Cyrl`); без него приложение не включает NLLB-режим. Необязательный
`decode.txt` задаёт параметры декодирования.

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

Для русского используется NLLB-200 distilled 600M (CC BY-NC 4.0, CTranslate2
INT8, пак ~647 МБ), для английского — Tatoeba-Challenge `hye-eng-bt`
(Apache 2.0, ~105M параметров). Оба пака устанавливаются отдельно и не входят
в APK. Перевод идёт через собственный JNI-слой `libnkarlens_translator.so`,
собранный из исходников CTranslate2 v4.8.5 (MIT) и SentencePiece v0.2.3
(Apache 2.0).
Готовые `arm64-v8a` библиотеки лежат в `app/src/main/jniLibs/arm64-v8a/` и
упакованы в APK; все ELF-библиотеки имеют `LOAD` alignment `0x4000` (16 КБ).
Старый `offline-translator.aar` больше не используется.

Пересборка нативных библиотек (нужны NDK 27.0.12077973 и CMake 3.31.6;
подробности — в [`REBUILDING.ru.md`](REBUILDING.ru.md)):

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

Идея, границы, потоки данных и ключевые решения — в
[`ARCHITECTURE.ru.md`](ARCHITECTURE.ru.md).
Ниже — краткая карта пакетов.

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

749 JVM-тестов (v1 + TTS-слой + Lens + OCR/Paddle + чанкинг перевода +
абзацная сегментация + concurrency seams + golden-кроссчек
дет-постпроцесса + лицензионные ассеты):

```bash
ANDROID_HOME=/path/to/android-sdk ./gradlew :app:testDebugUnitTest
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

- Проверено на Sony Xperia XA2 Plus (Android 9, `arm64-v8a`); нужен более
  широкий парк устройств и проверка 16 KB page size.
- Нативные библиотеки собраны; на устройстве проверены NLLB-200 `hy-ru` и
  Tatoeba `hy-en` pack, оба направления переводят, длинные блоки чанкуются.
  NLLB заметно тяжелее: на Sony Android 9 — около 2,7 с/блок на холодном
  чеке и 0,9 с/блок на тёплом. Качество на шумных исторических страницах
  остаётся низким.
- NMT слаб на чековых строках; поэтому суммы/даты/телефоны/валюту
  обрабатывает `ReceiptParser`, а NMT — только свободный текст.
- OCR сверен с десктопным reference на контрольных фото и корпусе 25 фото
  (`docs/testing/e2e-matched-reference.md` в полном репозитории);
  систематической метрики CER/WER по корпусу нет.
- Фото-OCR на устройстве: ~9–12 с на фото (Sony Android 9) — отложенный
  вопрос производительности.
- Calfa tiny rec (CC BY-NC 4.0) поставляется в APK с атрибуцией;
  русский NLLB-200 pack также распространяется по CC BY-NC 4.0. Дистрибуция
  приложения некоммерческая; для коммерческой сборки нужны отдельные
  лицензии Calfa и NLLB.
- Тексты лицензий и NOTICE входят в APK (`assets/licenses/`) и доступны в
  приложении через «О приложении» → «Лицензии». Сводка — в
  [`THIRD_PARTY_NOTICES.ru.md`](THIRD_PARTY_NOTICES.ru.md) и
  `app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md`.
- Лицензия кода самого Nkarlens не выбрана: файла `LICENSE` нет, поэтому по
  умолчанию код остаётся all rights reserved. Это не мешает публикации
  исходников, но не даёт другим прав на повторное использование.
- Название — Nkarlens, `applicationId` — `dev.nkarlens`.

## Лицензия

Исходный код Nkarlens сейчас публикуется **без open-source лицензии**.
Официальный текст (английский является определяющим):

```text
Copyright (c) 2026 illaxaer
All rights reserved.
The source code is publicly available for viewing and forking under GitHub's Terms of Service.
No license is currently granted to use, modify, redistribute, or incorporate this software into other projects.
A license will be selected and published separately.
```

Перевод для удобства: «Copyright (c) 2026 illaxaer. Все права защищены.
Исходный код доступен для просмотра и форка в рамках Условий использования
GitHub. Лицензия на использование, изменение, распространение или включение
этого ПО в другие проекты сейчас не предоставляется. Лицензия будет выбрана и
опубликована отдельно».

Сторонние компоненты и model packs остаются под своими лицензиями; см.
[`THIRD_PARTY_NOTICES.ru.md`](THIRD_PARTY_NOTICES.ru.md). В частности, Calfa
tiny и русский NLLB-200 pack распространяются по CC BY-NC 4.0 и не покрываются
этим заявлением.

## Публикация только каталога `app/`

Каталог `app/` самодостаточен для сборки APK и пересборки: внутри есть Gradle
wrapper, исходники, assets, `jniLibs`, тесты, `.gitignore`, `tools/` со
скриптами проверки/native/model-pack, пары документации на английском и
русском, скриншоты и иконка в `app/docs/`, а также готовые GitHub workflows в
`app/.github/`.

Если содержимое `app/` становится корнем нового репозитория:

- workflows уже лежат в `.github/workflows/` и вызывают `./tools/check-release.sh`;
- `LICENSE` можно не добавлять — без него код остаётся all rights reserved;
  если лицензия нужна, выберите её отдельно и положите в корень;
- `docs/` полного репозитория (исследования и бенчмарки), `spike/` и
  исследовательские `tools/ocr-*` не нужны; `app/docs/` с иконкой и
  скриншотами входит в документацию приложения и должен остаться;
- `tools/native/` и `tools/models/` уже входят в `app/`.

В полном репозитории workflows лежат в корневом `.github/` и вызывают
`./app/tools/check-release.sh`; в `app/.github/` лежит standalone-копия для
публикации. Скрипт `check-release.sh` сам определяет layout: полный репозиторий
или отдельный `app/`.
