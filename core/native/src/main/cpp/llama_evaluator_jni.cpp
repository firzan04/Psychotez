// Runs a GGUF language model on the phone with llama.cpp.
// One Session holds one model and one context. The Kotlin side makes sure that only one call at a time
// uses a session; cancel() is the exception and may come from any thread.

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "cpu_affinity_manager.h"
#include "ggml-backend.h"
#include "jni_support.h"
#include "llama.h"
#include "native_log.h"

using namespace assessforge;

namespace {

struct ModelDeleter {
    void operator()(llama_model *model) const { llama_model_free(model); }
};
struct ContextDeleter {
    void operator()(llama_context *context) const { llama_free(context); }
};
struct SamplerDeleter {
    void operator()(llama_sampler *sampler) const { llama_sampler_free(sampler); }
};
struct BatchDeleter {
    void operator()(llama_batch_ext *batch) const { llama_batch_ext_free(batch); }
};

struct Session {
    std::unique_ptr<llama_model, ModelDeleter> model;
    std::unique_ptr<llama_context, ContextDeleter> context;  // declared after model, so it is freed first
    std::atomic<bool> cancelled{false};
    int32_t prompt_tokens = 0;
    int32_t generated_tokens = 0;
    double prompt_ms = 0;
    double generation_ms = 0;
};

struct Sampling {
    std::string grammar;  // GBNF text, empty for free text
    int32_t max_tokens;
    float temperature;
    float top_p;
    int32_t top_k;
    float min_p;
    uint32_t seed;
};

double ms_since(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - start).count();
}

void log_from_llama(ggml_log_level level, const char *text, void *) {
    // Only problems. The info lines are long and repeat for every tensor.
    if (level == GGML_LOG_LEVEL_ERROR) AF_LOGE("%s", text);
    else if (level == GGML_LOG_LEVEL_WARN) AF_LOGW("%s", text);
}

void init_backend(const std::string &library_dir) {
    static std::once_flag once;
    std::call_once(once, [&] {
        llama_log_set(log_from_llama, nullptr);
#ifdef ASSESSFORGE_DYNAMIC_CPU_BACKENDS
        ggml_backend_load_all_from_path(library_dir.c_str());
#else
        (void) library_dir;
#endif
        llama_backend_init();
    });
    if (ggml_backend_dev_count() == 0) {
        throw std::runtime_error("no CPU library for this phone was found in " + library_dir);
    }
}

std::string piece(const llama_vocab *vocab, llama_token token) {
    std::string out(32, '\0');
    int32_t size = llama_token_to_piece(vocab, token, &out[0], static_cast<int32_t>(out.size()), 0, false);
    if (size < 0) {
        out.resize(static_cast<size_t>(-size));
        size = llama_token_to_piece(vocab, token, &out[0], static_cast<int32_t>(out.size()), 0, false);
    }
    out.resize(static_cast<size_t>(std::max(0, size)));
    return out;
}

/** Uses the chat format stored in the model file, or ChatML when the file has none that llama.cpp knows. */
std::string format_chat(const llama_model *model, const std::string &system, const std::string &user) {
    std::vector<llama_chat_message> messages;
    if (!system.empty()) messages.push_back({"system", system.c_str()});
    messages.push_back({"user", user.c_str()});

    const char *own_template = llama_model_chat_template(model, nullptr);
    for (const char *format : {own_template, "chatml"}) {
        if (format == nullptr) continue;
        std::string out(system.size() + user.size() + 512, '\0');
        int32_t size = llama_chat_apply_template(format, messages.data(), messages.size(), true, &out[0], static_cast<int32_t>(out.size()));
        if (size > static_cast<int32_t>(out.size())) {
            out.resize(static_cast<size_t>(size));
            size = llama_chat_apply_template(format, messages.data(), messages.size(), true, &out[0], static_cast<int32_t>(out.size()));
        }
        if (size >= 0) {
            out.resize(static_cast<size_t>(size));
            // Some models think aloud first, for minutes on a phone. Their own format switches that off with an empty thought.
            if (own_template != nullptr && std::string(own_template).find("<think>\\n\\n</think>") != std::string::npos) out += "<think>\n\n</think>\n\n";
            return out;
        }
    }
    throw std::runtime_error("the chat format of this model is not supported");
}

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text) {
    const int32_t needed = -llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), nullptr, 0, true, true);
    if (needed <= 0) throw std::runtime_error("the prompt is empty");
    std::vector<llama_token> tokens(static_cast<size_t>(needed));
    if (llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), tokens.data(), needed, true, true) < 0) {
        throw std::runtime_error("the prompt could not be read by the model");
    }
    return tokens;
}

std::unique_ptr<llama_sampler, SamplerDeleter> make_sampler(const llama_vocab *vocab, const Sampling &options) {
    std::unique_ptr<llama_sampler, SamplerDeleter> chain(llama_sampler_chain_init(llama_sampler_chain_default_params()));
    if (!options.grammar.empty()) {
        // First in the chain, so that no later step can pick a token the grammar forbids.
        llama_sampler *grammar = llama_sampler_init_grammar(vocab, options.grammar.c_str(), "root");
        if (grammar == nullptr) throw std::runtime_error("the answer grammar (GBNF) has an error");
        llama_sampler_chain_add(chain.get(), grammar);
    }
    if (options.temperature <= 0) {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_top_k(options.top_k));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_top_p(options.top_p, 1));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_min_p(options.min_p, 1));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_temp(options.temperature));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_dist(options.seed));
    }
    return chain;
}

/** Feeds tokens at positions first, first + 1, ... and asks for output after the last one only when `last` is true. */
void decode(Session &session, llama_batch_ext *batch, const llama_token *tokens, int32_t count, llama_pos first, bool last) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < count; ++i) {
        const int32_t index = llama_batch_ext_add_token(batch, 0, tokens[i]);
        if (index < 0) throw std::runtime_error("the model refused a token (" + std::to_string(index) + ")");
        const llama_pos position = first + i;
        llama_batch_ext_set_pos(batch, index, &position);
        llama_batch_ext_set_output_logits(batch, index, last && i == count - 1);
    }
    const int32_t status = llama_process(session.context.get(), LLAMA_PROCESS_TYPE_DECODE, batch);
    if (status == 2 && session.cancelled) return;
    if (status != 0) throw std::runtime_error("the model stopped with code " + std::to_string(status));
}

/** Sends whole pieces of text to Kotlin while the model is writing. */
class TextListener {
public:
    TextListener(JNIEnv *env, jobject listener) : env_(env), listener_(listener) {
        if (listener_ == nullptr) return;
        jclass type = env_->GetObjectClass(listener_);
        method_ = env_->GetMethodID(type, "onText", "([B)Z");
        env_->DeleteLocalRef(type);
        if (method_ == nullptr) throw std::runtime_error("listener has no onText method");
    }

    /** False when Kotlin wants to stop or threw an exception. */
    bool send(const std::string &text) {
        if (listener_ == nullptr || text.empty()) return true;
        jbyteArray bytes = to_bytes(env_, text);
        if (bytes == nullptr) return false;
        const jboolean go_on = env_->CallBooleanMethod(listener_, method_, bytes);
        env_->DeleteLocalRef(bytes);
        return !env_->ExceptionCheck() && go_on == JNI_TRUE;
    }

private:
    JNIEnv *env_;
    jobject listener_;
    jmethodID method_ = nullptr;
};

/** Number of bytes at the end of `text` that are the start of an unfinished UTF-8 character. */
size_t unfinished_tail(const std::string &text) {
    const size_t limit = std::min<size_t>(3, text.size());
    for (size_t back = 1; back <= limit; ++back) {
        const auto byte = static_cast<unsigned char>(text[text.size() - back]);
        if ((byte & 0xC0) == 0x80) continue;  // continuation byte, look further back
        const size_t length = (byte & 0xE0) == 0xC0 ? 2 : (byte & 0xF0) == 0xE0 ? 3 : (byte & 0xF8) == 0xF0 ? 4 : 1;
        return length > back ? back : 0;
    }
    return 0;
}

std::string generate(Session &session, const std::string &prompt, const Sampling &options, TextListener &listener) {
    llama_context *context = session.context.get();
    const llama_vocab *vocab = llama_model_get_vocab(session.model.get());
    const std::vector<llama_token> tokens = tokenize(vocab, prompt);
    const auto n_ctx = static_cast<int32_t>(llama_n_ctx(context));
    const auto n_prompt = static_cast<int32_t>(tokens.size());
    if (n_prompt + 1 > n_ctx) {
        throw std::runtime_error("the prompt has " + std::to_string(n_prompt) + " tokens, but the model window holds " + std::to_string(n_ctx));
    }

    session.prompt_tokens = n_prompt;
    session.generated_tokens = 0;
    session.prompt_ms = session.generation_ms = 0;
    llama_memory_clear(llama_get_memory(context), true);  // every request starts fresh

    auto sampler = make_sampler(vocab, options);
    std::unique_ptr<llama_batch_ext, BatchDeleter> batch(llama_batch_ext_init(context));
    if (!batch) throw std::runtime_error("not enough memory for the model input");

    const auto prompt_start = std::chrono::steady_clock::now();
    const auto step = static_cast<int32_t>(llama_n_batch(context));
    for (int32_t at = 0; at < n_prompt && !session.cancelled; at += step) {
        const int32_t count = std::min(step, n_prompt - at);
        decode(session, batch.get(), tokens.data() + at, count, at, at + count == n_prompt);
    }
    session.prompt_ms = ms_since(prompt_start);

    std::string out;
    size_t sent = 0;
    const auto generation_start = std::chrono::steady_clock::now();
    for (llama_pos position = n_prompt; session.generated_tokens < options.max_tokens && position < n_ctx && !session.cancelled; ++position) {
        llama_token token = llama_sampler_sample(sampler.get(), context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        ++session.generated_tokens;
        out += piece(vocab, token);

        const size_t ready = out.size() - unfinished_tail(out);
        if (ready > sent) {
            if (!listener.send(out.substr(sent, ready - sent))) break;
            sent = ready;
        }
        decode(session, batch.get(), &token, 1, position, true);
    }
    session.generation_ms = ms_since(generation_start);
    out.resize(out.size() - unfinished_tail(out));
    return out;
}

Session *session_of(jlong handle) {
    if (handle == 0) throw std::runtime_error("the model is closed");
    return reinterpret_cast<Session *>(handle);
}

}  // namespace

#define AF_LLAMA(name) Java_com_assessforge_proedge_core_nativeai_LlamaBridge_##name

extern "C" {

JNIEXPORT jlong JNICALL AF_LLAMA(load)(JNIEnv *env, jobject, jbyteArray model_path, jbyteArray library_dir, jint context_size, jint threads) {
    return guarded<jlong>(env, 0, [&]() -> jlong {
        init_backend(to_string(env, library_dir));
        const std::string path = to_string(env, model_path);

        auto session = std::make_unique<Session>();
        // Weight repacking and the worker threads start here, so this is where pinning matters.
        const BigCoreScope pin(read_cpu_layout());

        llama_model_params model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;
        // Mapped, not copied: Android can drop unused weights when memory is short instead of ending the app.
        model_params.load_mode = LLAMA_LOAD_MODE_MMAP;
        session->model.reset(llama_model_load_from_file(path.c_str(), model_params));
        if (!session->model) throw std::runtime_error("this file is not a model that llama.cpp can open");

        llama_context_params context_params = llama_context_default_params();
        const int32_t trained = llama_model_n_ctx_train(session->model.get());
        context_params.n_ctx = static_cast<uint32_t>(trained > 0 ? std::min<int32_t>(context_size, trained) : context_size);
        context_params.n_batch = 512;
        context_params.n_ubatch = 256;
        context_params.n_threads = threads;
        context_params.n_threads_batch = threads;
        context_params.no_perf = true;
        context_params.abort_callback = [](void *data) { return static_cast<Session *>(data)->cancelled.load(); };
        context_params.abort_callback_data = session.get();
        session->context.reset(llama_init_from_model(session->model.get(), context_params));
        if (!session->context) throw std::runtime_error("not enough memory for this model");

        AF_LOGI("model ready: window %u, %d threads, pinned %d", llama_n_ctx(session->context.get()), threads, pin.pinned());
        return reinterpret_cast<jlong>(session.release());
    });
}

JNIEXPORT jbyteArray JNICALL AF_LLAMA(generate)(JNIEnv *env, jobject, jlong handle, jbyteArray system, jbyteArray user, jbyteArray grammar,
                                                jint max_tokens, jfloat temperature, jfloat top_p, jint top_k, jfloat min_p, jint seed,
                                                jobject listener) {
    return guarded<jbyteArray>(env, nullptr, [&] {
        Session &session = *session_of(handle);
        session.cancelled = false;
        const BigCoreScope pin(read_cpu_layout());
        const Sampling options{to_string(env, grammar), max_tokens, temperature, top_p, top_k, min_p, static_cast<uint32_t>(seed)};
        TextListener text(env, listener);
        const std::string prompt = format_chat(session.model.get(), to_string(env, system), to_string(env, user));
        const std::string answer = generate(session, prompt, options, text);
        return env->ExceptionCheck() ? nullptr : to_bytes(env, answer);
    });
}

JNIEXPORT void JNICALL AF_LLAMA(cancel)(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) reinterpret_cast<Session *>(handle)->cancelled = true;
}

JNIEXPORT jint JNICALL AF_LLAMA(countTokens)(JNIEnv *env, jobject, jlong handle, jbyteArray text) {
    return guarded<jint>(env, 0, [&]() -> jint {
        const Session &session = *session_of(handle);
        return static_cast<jint>(tokenize(llama_model_get_vocab(session.model.get()), to_string(env, text)).size());
    });
}

/** [context window, prompt tokens, generated tokens, prompt ms, generation ms, model bytes] of the last call. */
JNIEXPORT jdoubleArray JNICALL AF_LLAMA(stats)(JNIEnv *env, jobject, jlong handle) {
    return guarded<jdoubleArray>(env, nullptr, [&] {
        const Session &session = *session_of(handle);
        const jdouble values[] = {
            static_cast<jdouble>(llama_n_ctx(session.context.get())),
            static_cast<jdouble>(session.prompt_tokens),
            static_cast<jdouble>(session.generated_tokens),
            session.prompt_ms,
            session.generation_ms,
            static_cast<jdouble>(llama_model_size(session.model.get())),
        };
        jdoubleArray out = env->NewDoubleArray(6);
        if (out != nullptr) env->SetDoubleArrayRegion(out, 0, 6, values);
        return out;
    });
}

JNIEXPORT jbyteArray JNICALL AF_LLAMA(describe)(JNIEnv *env, jobject, jlong handle) {
    return guarded<jbyteArray>(env, nullptr, [&] {
        char text[256];
        const int32_t size = llama_model_desc(session_of(handle)->model.get(), text, sizeof(text));
        return to_bytes(env, std::string(text, static_cast<size_t>(std::clamp<int32_t>(size, 0, sizeof(text) - 1))));
    });
}

JNIEXPORT void JNICALL AF_LLAMA(close)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

}  // extern "C"
