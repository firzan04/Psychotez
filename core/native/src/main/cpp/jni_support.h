#pragma once

#include <jni.h>

#include <exception>
#include <stdexcept>
#include <string>

namespace assessforge {

/** The VM, kept so that native worker threads can report progress to Kotlin. Set in JNI_OnLoad. */
extern JavaVM *g_vm;

inline void throw_illegal_state(JNIEnv *env, const std::string &message) {
    if (env->ExceptionCheck()) return;
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type != nullptr) env->ThrowNew(type, message.c_str());
}

/**
 * Text crosses the border as UTF-8 bytes, not as jstring. JNI strings use "modified UTF-8", which
 * cannot hold emoji and turns them into broken characters or a crash.
 */
inline std::string to_string(JNIEnv *env, jbyteArray bytes) {
    if (bytes == nullptr) return {};
    const jsize size = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(size), '\0');
    env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

inline jbyteArray to_bytes(JNIEnv *env, const std::string &text) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(text.size()));
    if (out != nullptr) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    }
    return out;
}

/** Runs `body` and turns any C++ exception into a Kotlin IllegalStateException instead of a crash. */
template <typename Result, typename Body>
Result guarded(JNIEnv *env, Result fallback, Body body) {
    try {
        return body();
    } catch (const std::exception &error) {
        throw_illegal_state(env, error.what());
    } catch (...) {
        throw_illegal_state(env, "unknown native error");
    }
    return fallback;
}

}  // namespace assessforge
