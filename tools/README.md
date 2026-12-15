# app/tools

**English** | [Русский](README.ru.md)

Scripts used to build, verify and rebuild Nkarlens. This directory is part of the
published `app/` folder, so the commands below work both in the full repository
(from `app/`) and in a standalone repository where `app/` is the root.

## `check-release.sh`

The full local and CI gate. Run it from the `app/` root:

```bash
./tools/check-release.sh
```

What it does:

1. Runs `:app:testDebugUnitTest` and `:app:lintDebug`.
2. Runs `:app:assembleDebug`.
3. Checks that the APK has no `INTERNET`/`ACCESS_NETWORK_STATE`.
4. Checks `dev.nkarlens`, `minSdk 28`, `targetSdk 36`, `arm64-v8a`.
5. Checks OCR/spell/license assets, rejects extra assets, and checks ORT/JNI.
6. Verifies md5 for `det.onnx`, `rec.onnx`, `calfa_dict.txt`.
7. Checks 16 KB alignment of native libraries and `zipalign`.
8. Prints APK size, md5 and sha256.

Requirements: JDK 17, Android SDK with `build-tools;36.0.0`, `unzip`, `readelf`,
`md5sum`, `sha256sum`.

## `check-native-alignment.sh`

Checks that every `LOAD` segment of `lib/*/*.so` is aligned to `0x4000`:

```bash
./tools/check-native-alignment.sh app/build/outputs/apk/debug/app-debug.apk
```

It is called by `check-release.sh`; run it separately for diagnostics.

## `native/`

Native library rebuild scripts. Full instructions are in
[`../REBUILDING.md`](../REBUILDING.md). In short:

```bash
./tools/native/build-ctranslate2-android.sh
PROTOC=/path/to/protoc FLATC=/path/to/flatc \
  ./tools/native/build-sentencepiece-android.sh
./tools/native/build-nkarlens-translator.sh
```

The third script copies `libctranslate2.so`, `libsentencepiece.so`,
`libnkarlens_translator.so` and `libc++_shared.so` into
`app/src/main/jniLibs/arm64-v8a/`. A normal APK build uses the already committed
`.so` files; a rebuild is needed only when CTranslate2, SentencePiece, the NDK or
JNI code changes.

## `models/make-model-pack.sh`

Builds a ZIP pack for import through SAF:

```bash
./tools/models/make-model-pack.sh nkarlens-models.zip /path/to/hy-ru [/path/to/hy-en]
```

The directory must be named `hy-ru` or `hy-en` and contain `model.bin`,
`config.json`, `shared_vocabulary.json`, `source.spm`, `target.spm`.
NLLB additionally needs `nllb_tags.txt`; `decode.txt` is optional. The script
adds `manifest.sha256` with the SHA-256 of every file.

## Compatibility with the full repository

The full repository keeps thin wrappers in `tools/`, so older commands
`./tools/check-release.sh`, `./tools/native/...` and `./tools/models/...` keep
working.
