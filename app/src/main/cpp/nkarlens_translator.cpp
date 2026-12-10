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
    // Per-pack decode config, optionally loaded from <modelDir>/decode.txt.
    // When the file is absent these keep the values that have been in production
    // for the Marian OPUS-MT EN pack — EN behaviour is therefore bit-identical
    // to the previous hardcoded constants.
    int beam_size = 4;
    float repetition_penalty = 1.2f;
    int no_repeat_ngram_size = 3;
    int max_decoding_length = 512;
    bool max_decoding_length_fixed = false;
    // When > 0, source tokens (including the appended </s>) are truncated to this
    // many entries before translation. NLLB's shared SPM produces very long
    // sequences for noisy OCR input, so the RU pack caps at 400.
    int max_source_tokens = 0;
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

struct PreparedInput {
    std::vector<std::string> tokens;
    size_t rawTokenCount = 0;
};

PreparedInput prepareInput(Handle& handle, const std::string& text) {
    PreparedInput input;
    auto status = handle.source.Encode(text, &input.tokens);
    if (!status.ok()) {
        throw std::runtime_error("SentencePiece source encode failed: " + status.ToString());
    }
    input.rawTokenCount = input.tokens.size();

    // Per-pack source-token cap (decode.txt max_source_tokens). When set, truncate
    // the RAW encoded tokens BEFORE appending the source tag and </s>, so the
    // sentinel tokens are always present (matching the Python reference in
    // nllb_corpus.py:60-61: spm.encode(text)[:400] then [SRC_TAG] + toks + ["</s>"]).
    // Budget = exactly max_source_tokens raw source tokens; tag+eos are additional.
    if (handle.max_source_tokens > 0 &&
        static_cast<int>(input.tokens.size()) > handle.max_source_tokens) {
        input.tokens.resize(static_cast<size_t>(handle.max_source_tokens));
    }

    if (handle.nllb_mode) {
        input.tokens.insert(input.tokens.begin(), handle.source_tag);
    }
    if (handle.append_source_eos) {
        input.tokens.emplace_back("</s>");
    }
    return input;
}

ctranslate2::TranslationOptions makeOptions(
    Handle& handle,
    int beam_size_override,
    size_t source_token_count) {
    ctranslate2::TranslationOptions options;
    int effective_beam = handle.beam_size;
    if (beam_size_override > 0) {
        effective_beam = std::clamp(beam_size_override, 1, 16);
    }
    options.beam_size = effective_beam;
    // NLLB battery ran with fixed max_decoding_length (no src+64 dynamic cap);
    // when the pack supplies it via decode.txt we use the value as-is.
    // Marian packs (no decode.txt) keep the original dynamic behaviour:
    // min(512, sourceTokenCount + 64) — bit-identical to the hardcoded constant.
    if (handle.max_decoding_length_fixed) {
        options.max_decoding_length = handle.max_decoding_length;
    } else {
        options.max_decoding_length = static_cast<int>(
            std::min<size_t>(
                static_cast<size_t>(handle.max_decoding_length),
                source_token_count + 64));
    }
    // Repetition caps: garbage OCR lines otherwise produce long runaway tails
    // (device 2026-11-21: "CHRISTOPHER:" x6). Verified content-neutral on the
    // golden corpus (docs/research/2026-11-21-en-translation-spike.md).
    options.repetition_penalty = handle.repetition_penalty;
    options.no_repeat_ngram_size = handle.no_repeat_ngram_size;
    return options;
}

std::string decodeOutput(Handle& handle, std::vector<std::string> outputTokens) {
    if (handle.nllb_mode && !outputTokens.empty() && outputTokens.front() == handle.target_tag) {
        outputTokens.erase(outputTokens.begin());
    }
    std::string output;
    auto status = handle.target.Decode(outputTokens, &output);
    if (!status.ok()) {
        throw std::runtime_error("SentencePiece target decode failed: " + status.ToString());
    }
    return output;
}

std::vector<std::string> translateTexts(
    Handle& handle,
    const std::vector<std::string>& texts,
    int beam_size_override = 0) {
    std::vector<std::vector<std::string>> batch;
    batch.reserve(texts.size());
    size_t maxSourceTokenCount = 0;
    for (const auto& text : texts) {
        PreparedInput input = prepareInput(handle, text);
        maxSourceTokenCount = std::max(maxSourceTokenCount, input.rawTokenCount);
        batch.emplace_back(std::move(input.tokens));
    }
    if (batch.empty()) {
        return {};
    }

    auto options = makeOptions(handle, beam_size_override, maxSourceTokenCount);
    std::vector<std::vector<std::string>> targetPrefix;
    if (handle.nllb_mode) {
        targetPrefix.resize(batch.size(), std::vector<std::string>{handle.target_tag});
    }

    auto results = handle.translator->translate_batch(batch, targetPrefix, options);
    if (results.size() != batch.size()) {
        throw std::runtime_error("CTranslate2 returned an unexpected number of results");
    }
    std::vector<std::string> outputs;
    outputs.reserve(results.size());
    for (auto& result : results) {
        outputs.emplace_back(decodeOutput(handle, result.output()));
    }
    return outputs;
}

std::string translateText(Handle& handle, const std::string& text, int beam_size_override = 0) {
    std::vector<std::string> outputs = translateTexts(handle, {text}, beam_size_override);
    if (outputs.empty()) {
        throw std::runtime_error("CTranslate2 returned no translation result");
    }
    return outputs.front();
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

        // Optional per-pack decode config: key=value lines, one per setting.
        // Unknown keys are ignored so old packs keep working against newer
        // binaries. A missing file leaves the Handle fields at their defaults,
        // which match the previously-hardcoded constants exactly — so the
        // existing Marian OPUS-MT EN pack keeps bit-identical behaviour.
        // All numeric values are clamped to safe ranges to prevent absurd
        // decode behaviour from a malformed/corrupted config file.
        {
            std::ifstream decodeFile(dir + "/decode.txt");
            if (decodeFile.is_open()) {
                std::string line;
                while (std::getline(decodeFile, line)) {
                    // Trim trailing whitespace / CR.
                    line.erase(line.find_last_not_of(" \t\r\n") + 1);
                    if (line.empty() || line[0] == '#') continue;
                    auto eq = line.find('=');
                    if (eq == std::string::npos) continue;
                    std::string key = line.substr(0, eq);
                    std::string value = line.substr(eq + 1);
                    key.erase(key.find_last_not_of(" \t") + 1);
                    key.erase(0, key.find_first_not_of(" \t"));
                    value.erase(value.find_last_not_of(" \t") + 1);
                    value.erase(0, value.find_first_not_of(" \t"));
                    if (key.empty() || value.empty()) continue;
                    try {
                        if (key == "beam_size") {
                            int parsed = std::stoi(value);
                            handle->beam_size = std::clamp(parsed, 1, 16);
                        } else if (key == "repetition_penalty") {
                            float parsed = std::stof(value);
                            handle->repetition_penalty = std::clamp(parsed, 0.1f, 10.0f);
                        } else if (key == "no_repeat_ngram_size") {
                            int parsed = std::stoi(value);
                            handle->no_repeat_ngram_size = std::clamp(parsed, 0, 10);
                        } else if (key == "max_decoding_length") {
                            int parsed = std::stoi(value);
                            if (parsed > 0 && parsed <= 512) {
                                handle->max_decoding_length = parsed;
                                // Pack supplied an explicit cap → use as-is (fixed),
                                // bypassing the default min(512, src+64) dynamic.
                                handle->max_decoding_length_fixed = true;
                            }
                        } else if (key == "max_source_tokens") {
                            int parsed = std::stoi(value);
                            handle->max_source_tokens = std::clamp(parsed, 0, 1000);
                        }
                        // Unknown keys are silently ignored.
                    } catch (...) {
                        // Malformed numbers are ignored; the default stays.
                    }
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
    jstring text,
    jint beam_size) {
    Handle* handle = asHandle(handle_value);
    if (handle == nullptr) {
        throwIllegalState(env, "Translation handle is closed");
        return nullptr;
    }
    try {
        std::lock_guard<std::mutex> lock(handle->mutex);
        return toJString(env, translateText(*handle, toString(env, text), beam_size));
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
    jobjectArray lines,
    jint beam_size) {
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
        std::vector<std::string> inputs;
        inputs.reserve(static_cast<size_t>(count));
        for (jsize i = 0; i < count; ++i) {
            auto line = reinterpret_cast<jstring>(env->GetObjectArrayElement(lines, i));
            inputs.emplace_back(toString(env, line));
            env->DeleteLocalRef(line);
        }

        std::vector<std::string> translated;
        {
            std::lock_guard<std::mutex> lock(handle->mutex);
            translated = translateTexts(*handle, inputs, beam_size);
        }

        for (jsize i = 0; i < count; ++i) {
            jstring value = toJString(env, translated[static_cast<size_t>(i)]);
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
