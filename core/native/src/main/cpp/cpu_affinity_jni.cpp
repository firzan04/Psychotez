#include <jni.h>

#include <vector>

#include "cpu_affinity_manager.h"

using namespace assessforge;

/** Returns [threads, pinErrno, coreCount, khz of core 0, khz of core 1, ..., big core ids...]. */
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_assessforge_proedge_core_nativeai_CpuInfoBridge_describe(JNIEnv *env, jobject, jstring root) {
    CpuLayout layout;
    if (root == nullptr) {
        layout = read_cpu_layout();
    } else {
        const char *chars = env->GetStringUTFChars(root, nullptr);
        if (chars == nullptr) return nullptr;
        layout = read_cpu_layout(chars);
        env->ReleaseStringUTFChars(root, chars);
    }

    int pin_error;
    {
        BigCoreScope probe(layout);  // tries the pin once, so the settings screen can show whether it works
        pin_error = layout.big_cores.empty() ? 0 : (probe.pinned() ? 0 : probe.error());
    }

    std::vector<jlong> out;
    out.push_back(layout.recommended_threads);
    out.push_back(pin_error);
    out.push_back(static_cast<jlong>(layout.cores.size()));
    for (const CpuCore &core : layout.cores) out.push_back(core.max_khz);
    for (int id : layout.big_cores) out.push_back(id);

    jlongArray result = env->NewLongArray(static_cast<jsize>(out.size()));
    if (result != nullptr) env->SetLongArrayRegion(result, 0, static_cast<jsize>(out.size()), out.data());
    return result;
}
