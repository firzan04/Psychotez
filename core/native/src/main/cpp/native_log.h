#pragma once

// One logging macro for the phone (logcat) and the desktop test build (stderr).
// Never log prompts, transcripts or answers: they are the user's private text.
#ifdef __ANDROID__
#include <android/log.h>
#define AF_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "AssessForgeNative", __VA_ARGS__)
#define AF_LOGW(...) __android_log_print(ANDROID_LOG_WARN, "AssessForgeNative", __VA_ARGS__)
#define AF_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "AssessForgeNative", __VA_ARGS__)
#else
#include <cstdio>
#define AF_LOG_STDERR(level, ...) \
    do { std::fprintf(stderr, level " AssessForgeNative: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define AF_LOGI(...) AF_LOG_STDERR("I", __VA_ARGS__)
#define AF_LOGW(...) AF_LOG_STDERR("W", __VA_ARGS__)
#define AF_LOGE(...) AF_LOG_STDERR("E", __VA_ARGS__)
#endif
