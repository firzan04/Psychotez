// Speech on the phone with sherpa-onnx: speaking (TTS), hearing that someone speaks (VAD), live captions
// (streaming recognition), a second, more careful pass (offline recognition) and punctuation.
//
// The Kotlin side checks that model files exist before it calls in, and makes sure that only one call
// at a time uses a handle.

#include <jni.h>

#include <memory>
#include <string>
#include <vector>

#include "cpu_affinity_manager.h"
#include "jni_support.h"
#include "native_log.h"
#include "sherpa-onnx/c-api/c-api.h"

using namespace assessforge;

namespace {

/** Text for the C structs, which hold plain pointers. Must outlive the call that uses them. */
struct Text {
    std::string value;
    Text(JNIEnv *env, jbyteArray bytes) : value(to_string(env, bytes)) {}
    operator const char *() const { return value.c_str(); }
};

template <typename T>
const T *checked(jlong handle, const char *what) {
    if (handle == 0) throw std::runtime_error(std::string(what) + " is closed");
    return reinterpret_cast<const T *>(handle);
}

template <typename T>
jlong opened(const T *object, const char *what) {
    if (object == nullptr) throw std::runtime_error(std::string(what) + " could not open its model files");
    return reinterpret_cast<jlong>(object);
}

std::vector<float> floats(JNIEnv *env, jfloatArray array, jint count) {
    const jsize size = array == nullptr ? 0 : env->GetArrayLength(array);
    if (count < 0 || count > size) throw std::runtime_error("wrong sample count");
    std::vector<float> out(static_cast<size_t>(count));
    if (count > 0) env->GetFloatArrayRegion(array, 0, count, out.data());
    return out;
}

jfloatArray float_array(JNIEnv *env, const float *samples, int32_t count) {
    jfloatArray out = env->NewFloatArray(count);
    if (out != nullptr && count > 0) env->SetFloatArrayRegion(out, 0, count, samples);
    return out;
}

/** Hands finished sentences to Kotlin while the rest is still being computed, so speech starts sooner. */
struct ChunkListener {
    jobject listener;  // global reference, because sherpa-onnx may call back on another thread
    jmethodID method;

    static int32_t on_chunk(const float *samples, int32_t count, float, void *data) {
        auto *self = static_cast<ChunkListener *>(data);
        JNIEnv *env = nullptr;
        bool attached = false;
        const jint state = g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
        if (state == JNI_EDETACHED) {
#ifdef __ANDROID__
            attached = g_vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
#else
            attached = g_vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr) == JNI_OK;
#endif
            if (!attached) return 0;
        } else if (state != JNI_OK) {
            return 0;
        }
        jint go_on = 0;
        if (!env->ExceptionCheck()) {
            jfloatArray chunk = float_array(env, samples, count);
            if (chunk != nullptr) {
                go_on = env->CallBooleanMethod(self->listener, self->method, chunk) == JNI_TRUE ? 1 : 0;
                env->DeleteLocalRef(chunk);
            }
            if (env->ExceptionCheck()) {
                go_on = 0;
                if (attached) env->ExceptionClear();  // no Kotlin frame on this thread could catch it
            }
        }
        if (attached) g_vm->DetachCurrentThread();
        return go_on;
    }
};

struct AudioDeleter {
    void operator()(const SherpaOnnxGeneratedAudio *audio) const { SherpaOnnxDestroyOfflineTtsGeneratedAudio(audio); }
};
struct OfflineStreamDeleter {
    void operator()(const SherpaOnnxOfflineStream *stream) const { SherpaOnnxDestroyOfflineStream(stream); }
};
struct OfflineResultDeleter {
    void operator()(const SherpaOnnxOfflineRecognizerResult *result) const { SherpaOnnxDestroyOfflineRecognizerResult(result); }
};
struct OnlineResultDeleter {
    void operator()(const SherpaOnnxOnlineRecognizerResult *result) const { SherpaOnnxDestroyOnlineRecognizerResult(result); }
};

/** A recognizer and the stream of the sentence that is being heard. */
struct StreamingAsr {
    const SherpaOnnxOnlineRecognizer *recognizer = nullptr;
    const SherpaOnnxOnlineStream *stream = nullptr;
    ~StreamingAsr() {
        if (stream != nullptr) SherpaOnnxDestroyOnlineStream(stream);
        if (recognizer != nullptr) SherpaOnnxDestroyOnlineRecognizer(recognizer);
    }
};

StreamingAsr &streaming(jlong handle) {
    if (handle == 0) throw std::runtime_error("the speech recognizer is closed");
    return *reinterpret_cast<StreamingAsr *>(handle);
}

}  // namespace

#define AF_SHERPA(name) Java_com_assessforge_proedge_core_nativeai_SherpaBridge_##name

extern "C" {

JNIEXPORT jbyteArray JNICALL AF_SHERPA(version)(JNIEnv *env, jobject) { return to_bytes(env, SherpaOnnxGetVersionStr()); }

// ---------- speaking ----------

/** kind 0 = VITS / Piper, 1 = Kokoro. Paths that a voice does not have are empty. */
JNIEXPORT jlong JNICALL AF_SHERPA(ttsOpen)(JNIEnv *env, jobject, jint kind, jbyteArray model, jbyteArray voices, jbyteArray tokens,
                                           jbyteArray data_dir, jbyteArray lexicon, jbyteArray language, jint threads) {
    return guarded<jlong>(env, 0, [&] {
        const Text model_path(env, model), voices_path(env, voices), tokens_path(env, tokens);
        const Text data_path(env, data_dir), lexicon_path(env, lexicon), language_code(env, language);

        SherpaOnnxOfflineTtsConfig config{};
        if (kind == 1) {
            auto &kokoro = config.model.kokoro;
            kokoro.model = model_path;
            kokoro.voices = voices_path;
            kokoro.tokens = tokens_path;
            kokoro.data_dir = data_path;
            kokoro.lexicon = lexicon_path;
            kokoro.lang = language_code;
            kokoro.length_scale = 1.0f;
        } else {
            auto &vits = config.model.vits;
            vits.model = model_path;
            vits.tokens = tokens_path;
            vits.data_dir = data_path;
            vits.lexicon = lexicon_path;
            vits.noise_scale = 0.667f;
            vits.noise_scale_w = 0.8f;
            vits.length_scale = 1.0f;
        }
        config.model.num_threads = threads;
        config.model.provider = "cpu";
        config.max_num_sentences = 1;  // one chunk per sentence
        config.silence_scale = 0.2f;

        const BigCoreScope pin(read_cpu_layout());
        return opened(SherpaOnnxCreateOfflineTts(&config), "the voice");
    });
}

/** [sample rate, number of speakers] */
JNIEXPORT jintArray JNICALL AF_SHERPA(ttsInfo)(JNIEnv *env, jobject, jlong handle) {
    return guarded<jintArray>(env, nullptr, [&] {
        const auto *tts = checked<SherpaOnnxOfflineTts>(handle, "the voice");
        const jint values[] = {SherpaOnnxOfflineTtsSampleRate(tts), SherpaOnnxOfflineTtsNumSpeakers(tts)};
        jintArray out = env->NewIntArray(2);
        if (out != nullptr) env->SetIntArrayRegion(out, 0, 2, values);
        return out;
    });
}

/** Returns all samples. `listener` (may be null) also receives them sentence by sentence and can stop the work. */
JNIEXPORT jfloatArray JNICALL AF_SHERPA(ttsSpeak)(JNIEnv *env, jobject, jlong handle, jbyteArray text, jint speaker, jfloat speed, jobject listener) {
    return guarded<jfloatArray>(env, nullptr, [&]() -> jfloatArray {
        const auto *tts = checked<SherpaOnnxOfflineTts>(handle, "the voice");
        const Text words(env, text);

        SherpaOnnxGenerationConfig options{};
        options.sid = speaker;
        options.speed = speed;
        options.silence_scale = 0.2f;

        ChunkListener chunks{nullptr, nullptr};
        if (listener != nullptr) {
            jclass type = env->GetObjectClass(listener);
            chunks.method = env->GetMethodID(type, "onChunk", "([F)Z");
            env->DeleteLocalRef(type);
            if (chunks.method == nullptr) return nullptr;  // NoSuchMethodError is already set
            chunks.listener = env->NewGlobalRef(listener);
        }
        const BigCoreScope pin(read_cpu_layout());
        std::unique_ptr<const SherpaOnnxGeneratedAudio, AudioDeleter> audio;
        try {
            audio.reset(SherpaOnnxOfflineTtsGenerateWithConfig(tts, words, &options, listener != nullptr ? ChunkListener::on_chunk : nullptr, &chunks));
        } catch (...) {
            if (chunks.listener != nullptr) env->DeleteGlobalRef(chunks.listener);
            throw;
        }
        if (chunks.listener != nullptr) env->DeleteGlobalRef(chunks.listener);
        if (env->ExceptionCheck()) return nullptr;
        if (!audio || audio->n <= 0) throw std::runtime_error("the voice produced no sound for this text");
        return float_array(env, audio->samples, audio->n);
    });
}

JNIEXPORT void JNICALL AF_SHERPA(ttsClose)(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) SherpaOnnxDestroyOfflineTts(reinterpret_cast<const SherpaOnnxOfflineTts *>(handle));
}

// ---------- hearing that someone speaks ----------

JNIEXPORT jlong JNICALL AF_SHERPA(vadOpen)(JNIEnv *env, jobject, jbyteArray model, jfloat threshold, jfloat min_silence_sec, jfloat min_speech_sec,
                                           jfloat max_speech_sec, jint sample_rate, jfloat buffer_sec) {
    return guarded<jlong>(env, 0, [&] {
        const Text model_path(env, model);
        SherpaOnnxVadModelConfig config{};
        config.silero_vad.model = model_path;
        config.silero_vad.threshold = threshold;
        config.silero_vad.min_silence_duration = min_silence_sec;
        config.silero_vad.min_speech_duration = min_speech_sec;
        config.silero_vad.max_speech_duration = max_speech_sec;
        config.silero_vad.window_size = sample_rate == 8000 ? 256 : 512;
        config.sample_rate = sample_rate;
        config.num_threads = 1;  // the model is tiny; a second thread only costs battery
        config.provider = "cpu";
        return opened(SherpaOnnxCreateVoiceActivityDetector(&config, buffer_sec), "the speech detector");
    });
}

/** Feeds samples and returns whether someone is speaking now. */
JNIEXPORT jboolean JNICALL AF_SHERPA(vadAccept)(JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint count) {
    return guarded<jboolean>(env, JNI_FALSE, [&]() -> jboolean {
        const auto *vad = checked<SherpaOnnxVoiceActivityDetector>(handle, "the speech detector");
        const std::vector<float> data = floats(env, samples, count);
        SherpaOnnxVoiceActivityDetectorAcceptWaveform(vad, data.data(), count);
        return SherpaOnnxVoiceActivityDetectorDetected(vad) ? JNI_TRUE : JNI_FALSE;
    });
}

/** Start sample of the oldest finished utterance, or -1 when there is none. */
JNIEXPORT jlong JNICALL AF_SHERPA(vadNextStart)(JNIEnv *env, jobject, jlong handle) {
    return guarded<jlong>(env, -1, [&]() -> jlong {
        const auto *vad = checked<SherpaOnnxVoiceActivityDetector>(handle, "the speech detector");
        if (SherpaOnnxVoiceActivityDetectorEmpty(vad)) return -1;
        const SherpaOnnxSpeechSegment *segment = SherpaOnnxVoiceActivityDetectorFront(vad);
        const jlong start = segment->start;
        SherpaOnnxDestroySpeechSegment(segment);
        return start;
    });
}

/** Removes the oldest finished utterance and returns its samples. */
JNIEXPORT jfloatArray JNICALL AF_SHERPA(vadTakeNext)(JNIEnv *env, jobject, jlong handle) {
    return guarded<jfloatArray>(env, nullptr, [&]() -> jfloatArray {
        const auto *vad = checked<SherpaOnnxVoiceActivityDetector>(handle, "the speech detector");
        if (SherpaOnnxVoiceActivityDetectorEmpty(vad)) return nullptr;
        const SherpaOnnxSpeechSegment *segment = SherpaOnnxVoiceActivityDetectorFront(vad);
        jfloatArray out = float_array(env, segment->samples, segment->n);
        SherpaOnnxDestroySpeechSegment(segment);
        SherpaOnnxVoiceActivityDetectorPop(vad);
        return out;
    });
}

/** Closes an utterance that is still open, for the end of a recording. */
JNIEXPORT void JNICALL AF_SHERPA(vadFlush)(JNIEnv *env, jobject, jlong handle) {
    guarded<int>(env, 0, [&] { SherpaOnnxVoiceActivityDetectorFlush(checked<SherpaOnnxVoiceActivityDetector>(handle, "the speech detector")); return 0; });
}

JNIEXPORT void JNICALL AF_SHERPA(vadReset)(JNIEnv *env, jobject, jlong handle) {
    guarded<int>(env, 0, [&] {
        const auto *vad = checked<SherpaOnnxVoiceActivityDetector>(handle, "the speech detector");
        SherpaOnnxVoiceActivityDetectorReset(vad);
        SherpaOnnxVoiceActivityDetectorClear(vad);
        return 0;
    });
}

JNIEXPORT void JNICALL AF_SHERPA(vadClose)(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) SherpaOnnxDestroyVoiceActivityDetector(reinterpret_cast<const SherpaOnnxVoiceActivityDetector *>(handle));
}

// ---------- live captions ----------

/** `bpe_vocab` may be empty; then hotwords are not available for models that split words into pieces. */
JNIEXPORT jlong JNICALL AF_SHERPA(liveOpen)(JNIEnv *env, jobject, jbyteArray encoder, jbyteArray decoder, jbyteArray joiner, jbyteArray tokens,
                                            jbyteArray bpe_vocab, jboolean use_hotwords, jfloat hotword_score, jfloat end_silence_sec, jint threads) {
    return guarded<jlong>(env, 0, [&] {
        const Text encoder_path(env, encoder), decoder_path(env, decoder), joiner_path(env, joiner), tokens_path(env, tokens), vocab_path(env, bpe_vocab);
        SherpaOnnxOnlineRecognizerConfig config{};
        config.feat_config.sample_rate = 16000;
        config.feat_config.feature_dim = 80;
        config.model_config.transducer.encoder = encoder_path;
        config.model_config.transducer.decoder = decoder_path;
        config.model_config.transducer.joiner = joiner_path;
        config.model_config.tokens = tokens_path;
        config.model_config.num_threads = threads;
        config.model_config.provider = "cpu";
        if (!vocab_path.value.empty()) {
            config.model_config.modeling_unit = "bpe";
            config.model_config.bpe_vocab = vocab_path;
        }
        config.decoding_method = use_hotwords ? "modified_beam_search" : "greedy_search";
        config.max_active_paths = 4;
        config.hotwords_score = hotword_score;
        config.enable_endpoint = 1;
        config.rule1_min_trailing_silence = 2.4f;             // nothing said yet
        config.rule2_min_trailing_silence = end_silence_sec;  // after speech
        config.rule3_min_utterance_length = 60.0f;

        auto asr = std::make_unique<StreamingAsr>();
        const BigCoreScope pin(read_cpu_layout());
        asr->recognizer = SherpaOnnxCreateOnlineRecognizer(&config);
        if (asr->recognizer == nullptr) throw std::runtime_error("the speech recognizer could not open its model files");
        return reinterpret_cast<jlong>(asr.release());
    });
}

/** Starts a new sentence. `hotwords` holds one phrase per line and is only used when liveOpen allowed it. */
JNIEXPORT void JNICALL AF_SHERPA(liveStart)(JNIEnv *env, jobject, jlong handle, jbyteArray hotwords) {
    guarded<int>(env, 0, [&] {
        StreamingAsr &asr = streaming(handle);
        if (asr.stream != nullptr) SherpaOnnxDestroyOnlineStream(asr.stream);
        const Text phrases(env, hotwords);
        asr.stream = phrases.value.empty() ? SherpaOnnxCreateOnlineStream(asr.recognizer)
                                           : SherpaOnnxCreateOnlineStreamWithHotwords(asr.recognizer, phrases);
        if (asr.stream == nullptr) throw std::runtime_error("the speech recognizer refused the hotwords");
        return 0;
    });
}

/** Feeds samples and returns the caption so far. The first byte is 1 when the sentence has ended, else 0. */
JNIEXPORT jbyteArray JNICALL AF_SHERPA(liveAccept)(JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint count, jint sample_rate, jboolean last) {
    return guarded<jbyteArray>(env, nullptr, [&] {
        StreamingAsr &asr = streaming(handle);
        if (asr.stream == nullptr) throw std::runtime_error("call liveStart first");
        const std::vector<float> data = floats(env, samples, count);
        if (count > 0) SherpaOnnxOnlineStreamAcceptWaveform(asr.stream, sample_rate, data.data(), count);
        if (last) SherpaOnnxOnlineStreamInputFinished(asr.stream);
        while (SherpaOnnxIsOnlineStreamReady(asr.recognizer, asr.stream)) SherpaOnnxDecodeOnlineStream(asr.recognizer, asr.stream);

        const std::unique_ptr<const SherpaOnnxOnlineRecognizerResult, OnlineResultDeleter> result(SherpaOnnxGetOnlineStreamResult(asr.recognizer, asr.stream));
        const bool ended = last || SherpaOnnxOnlineStreamIsEndpoint(asr.recognizer, asr.stream);
        std::string out(1, ended ? '\1' : '\0');
        if (result && result->text != nullptr) out += result->text;
        return to_bytes(env, out);
    });
}

JNIEXPORT void JNICALL AF_SHERPA(liveClose)(JNIEnv *, jobject, jlong handle) { delete reinterpret_cast<StreamingAsr *>(handle); }

// ---------- second, more careful pass ----------

/** kind 0 = Whisper (encoder, decoder), 1 = Moonshine (preprocessor, encoder, uncached decoder, cached decoder). */
JNIEXPORT jlong JNICALL AF_SHERPA(carefulOpen)(JNIEnv *env, jobject, jint kind, jbyteArray first, jbyteArray second, jbyteArray third, jbyteArray fourth,
                                               jbyteArray tokens, jbyteArray language, jint threads) {
    return guarded<jlong>(env, 0, [&] {
        const Text a(env, first), b(env, second), c(env, third), d(env, fourth), tokens_path(env, tokens), language_code(env, language);
        SherpaOnnxOfflineRecognizerConfig config{};
        config.feat_config.sample_rate = 16000;
        config.feat_config.feature_dim = 80;
        if (kind == 1) {
            config.model_config.moonshine.preprocessor = a;
            config.model_config.moonshine.encoder = b;
            config.model_config.moonshine.uncached_decoder = c;
            config.model_config.moonshine.cached_decoder = d;
        } else {
            config.model_config.whisper.encoder = a;
            config.model_config.whisper.decoder = b;
            config.model_config.whisper.language = language_code;
            config.model_config.whisper.task = "transcribe";
            config.model_config.whisper.tail_paddings = -1;
        }
        config.model_config.tokens = tokens_path;
        config.model_config.num_threads = threads;
        config.model_config.provider = "cpu";
        config.decoding_method = "greedy_search";
        const BigCoreScope pin(read_cpu_layout());
        return opened(SherpaOnnxCreateOfflineRecognizer(&config), "the second speech recognizer");
    });
}

/** Returns sherpa-onnx's own JSON: text, tokens and timestamps. */
JNIEXPORT jbyteArray JNICALL AF_SHERPA(carefulTranscribe)(JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint count, jint sample_rate) {
    return guarded<jbyteArray>(env, nullptr, [&] {
        const auto *recognizer = checked<SherpaOnnxOfflineRecognizer>(handle, "the second speech recognizer");
        const std::vector<float> data = floats(env, samples, count);
        const std::unique_ptr<const SherpaOnnxOfflineStream, OfflineStreamDeleter> stream(SherpaOnnxCreateOfflineStream(recognizer));
        SherpaOnnxAcceptWaveformOffline(stream.get(), sample_rate, data.data(), count);
        const BigCoreScope pin(read_cpu_layout());
        SherpaOnnxDecodeOfflineStream(recognizer, stream.get());
        const std::unique_ptr<const SherpaOnnxOfflineRecognizerResult, OfflineResultDeleter> result(SherpaOnnxGetOfflineStreamResult(stream.get()));
        return to_bytes(env, result && result->json != nullptr ? result->json : "{}");
    });
}

JNIEXPORT void JNICALL AF_SHERPA(carefulClose)(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) SherpaOnnxDestroyOfflineRecognizer(reinterpret_cast<const SherpaOnnxOfflineRecognizer *>(handle));
}

// ---------- punctuation ----------

JNIEXPORT jlong JNICALL AF_SHERPA(punctuationOpen)(JNIEnv *env, jobject, jbyteArray model, jbyteArray bpe_vocab) {
    return guarded<jlong>(env, 0, [&] {
        const Text model_path(env, model), vocab_path(env, bpe_vocab);
        SherpaOnnxOnlinePunctuationConfig config{};
        config.model.cnn_bilstm = model_path;
        config.model.bpe_vocab = vocab_path;
        config.model.num_threads = 1;
        config.model.provider = "cpu";
        return opened(SherpaOnnxCreateOnlinePunctuation(&config), "the punctuation model");
    });
}

JNIEXPORT jbyteArray JNICALL AF_SHERPA(punctuationAdd)(JNIEnv *env, jobject, jlong handle, jbyteArray text) {
    return guarded<jbyteArray>(env, nullptr, [&] {
        const auto *model = checked<SherpaOnnxOnlinePunctuation>(handle, "the punctuation model");
        const char *out = SherpaOnnxOnlinePunctuationAddPunct(model, Text(env, text));
        jbyteArray bytes = to_bytes(env, out == nullptr ? "" : out);
        if (out != nullptr) SherpaOnnxOnlinePunctuationFreeText(out);
        return bytes;
    });
}

JNIEXPORT void JNICALL AF_SHERPA(punctuationClose)(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) SherpaOnnxDestroyOnlinePunctuation(reinterpret_cast<const SherpaOnnxOnlinePunctuation *>(handle));
}

}  // extern "C"
