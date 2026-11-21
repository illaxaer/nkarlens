#include <jni.h>

#include <algorithm>
#include <cstdint>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>

#include <fstream>

namespace {

struct Handle {
    std::unique_ptr<ctranslate2::Translator> translator;
    sentencepiece::SentencePieceProcessor source;
    sentencepiece::SentencePieceProcessor target;
    std::mutex mutex;
    bool append_source_eos = true;
    // NLLB-style mode: activated by an optional nllb_tags.txt in the model dir
    // (line 1 = source lang tag, line 2 = target lang tag). Marian packs ship
    // without the file and keep the default flow.
    bool nllb_mode = false;
    std::string source_tag;
    std::string target_tag;
};

void throwIllegalState(JNIEnv* env, const std::string& message) {
    jclass clazz = env->FindClass("java/lang/IllegalStateException");
    if (clazz != nullptr) {
        env->ThrowNew(clazz, message.c_str());
        env->DeleteLocalRef(clazz);
    }
}

std::string toString(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

jstring toJString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

std::string translateText(Handle& handle, const std::string& text) {
    std::vector<std::string> tokens;
    auto status = handle.source.Encode(text, &tokens);
    if (!status.ok()) {
        throw std::runtime_error("SentencePiece source encode failed: " + status.ToString());
    }
    const size_t sourceTokenCount = tokens.size();
    if (handle.nllb_mode) {
        tokens.insert(tokens.begin(), handle.source_tag);
    }
    if (handle.append_source_eos) {
        tokens.emplace_back("</s>");
    }

    ctranslate2::TranslationOptions options;
    options.beam_size = 4;
    options.max_decoding_length = static_cast<int>(std::min<size_t>(512, sourceTokenCount + 64));
    // Repetition caps: garbage OCR lines otherwise produce long runaway tails
    // (device 2026-11-21: "CHRISTOPHER:" x6). Verified content-neutral on the
    // golden corpus (docs/research/2026-11-21-en-translation-spike.md).
    options.repetition_penalty = 1.2f;
    options.no_repeat_ngram_size = 3;

    std::vector<std::vector<std::string>> batch;
    batch.emplace_back(std::move(tokens));
    std::vector<std::vector<std::string>> targetPrefix;
    if (handle.nllb_mode) {
        targetPrefix.emplace_back(1, handle.target_tag);
    }

    auto results = handle.translator->translate_batch(batch, targetPrefix, options);
    if (results.empty()) {
        throw std::runtime_error("CTranslate2 returned no translation result");
    }

    std::vector<std::string> outputTokens = results.front().output();
    if (handle.nllb_mode && !outputTokens.empty() && outputTokens.front() == handle.target_tag) {
        outputTokens.erase(outputTokens.begin());
    }
    std::string output;
    status = handle.target.Decode(outputTokens, &output);
    if (!status.ok()) {
        throw std::runtime_error("SentencePiece target decode failed: " + status.ToString());
    }
    return output;
}

Handle* asHandle(jlong value) {
    return reinterpret_cast<Handle*>(static_cast<intptr_t>(value));
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_dev_nkarlens_translate_JniNativeBridge_nativeCreate(
    JNIEnv* env,
    jobject /* thiz */,
    jstring model_dir,
    jint n_threads,
    jboolean append_source_eos) {
    try {
        const std::string dir = toString(env, model_dir);
        if (dir.empty()) {
            throw std::runtime_error("Model directory is empty");
        }

        auto handle = std::make_unique<Handle>();

        auto status = handle->source.Load(dir + "/source.spm");
        if (!status.ok()) {
            throw std::runtime_error("Could not load source.spm: " + status.ToString());
        }
        status = handle->target.Load(dir + "/target.spm");
        if (!status.ok()) {
            throw std::runtime_error("Could not load target.spm: " + status.ToString());
        }

        // Optional NLLB mode: a two-line nllb_tags.txt (source tag, target tag)
        // switches the token flow to [src_tag] tokens [eos] with a target
        // prefix. Marian packs do not ship the file.
        {
            std::ifstream tagsFile(dir + "/nllb_tags.txt");
            std::string sourceTag;
            std::string targetTag;
            if (tagsFile.is_open() && std::getline(tagsFile, sourceTag) &&
                std::getline(tagsFile, targetTag)) {
                sourceTag.erase(sourceTag.find_last_not_of(" \t\r\n") + 1);
                targetTag.erase(targetTag.find_last_not_of(" \t\r\n") + 1);
                if (!sourceTag.empty() && !targetTag.empty()) {
                    handle->nllb_mode = true;
                    handle->source_tag = sourceTag;
                    handle->target_tag = targetTag;
                }
            }
        }

        ctranslate2::ReplicaPoolConfig config;
        config.num_threads_per_replica =
            static_cast<size_t>(std::max(1, static_cast<int>(n_threads)));

        handle->translator = std::make_unique<ctranslate2::Translator>(
            dir,
            ctranslate2::Device::CPU,
            ctranslate2::ComputeType::INT8,
            std::vector<int>{0},
            false,
            config);
        handle->append_source_eos = append_source_eos == JNI_TRUE;

        return static_cast<jlong>(reinterpret_cast<intptr_t>(handle.release()));
    } catch (const std::exception& error) {
        throwIllegalState(env, error.what());
        return 0;
    } catch (...) {
        throwIllegalState(env, "Unknown error while loading the translation model");
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_nkarlens_translate_JniNativeBridge_nativeTranslate(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle_value,
    jstring text) {
    Handle* handle = asHandle(handle_value);
    if (handle == nullptr) {
        throwIllegalState(env, "Translation handle is closed");
        return nullptr;
    }
    try {
        std::lock_guard<std::mutex> lock(handle->mutex);
        return toJString(env, translateText(*handle, toString(env, text)));
    } catch (const std::exception& error) {
        throwIllegalState(env, error.what());
        return nullptr;
    } catch (...) {
        throwIllegalState(env, "Unknown error while translating");
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_nkarlens_translate_JniNativeBridge_nativeTranslateBatch(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle_value,
    jobjectArray lines) {
    Handle* handle = asHandle(handle_value);
    if (handle == nullptr) {
        throwIllegalState(env, "Translation handle is closed");
        return nullptr;
    }

    const jsize count = lines == nullptr ? 0 : env->GetArrayLength(lines);
    jclass string_class = env->FindClass("java/lang/String");
    if (string_class == nullptr) {
        return nullptr;
    }

    jobjectArray output = env->NewObjectArray(count, string_class, nullptr);
    env->DeleteLocalRef(string_class);
    if (output == nullptr) {
        return nullptr;
    }

    try {
        std::lock_guard<std::mutex> lock(handle->mutex);
        for (jsize i = 0; i < count; ++i) {
            auto line = reinterpret_cast<jstring>(env->GetObjectArrayElement(lines, i));
            std::string translated = translateText(*handle, toString(env, line));
            env->DeleteLocalRef(line);

            jstring value = toJString(env, translated);
            if (value == nullptr) {
                return output;
            }
            env->SetObjectArrayElement(output, i, value);
            env->DeleteLocalRef(value);
        }
        return output;
    } catch (const std::exception& error) {
        throwIllegalState(env, error.what());
        return nullptr;
    } catch (...) {
        throwIllegalState(env, "Unknown error while translating a batch");
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_nkarlens_translate_JniNativeBridge_nativeClose(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle_value) {
    delete asHandle(handle_value);
}
