#include <jni.h>

#include "jni_support.h"

namespace assessforge {
JavaVM *g_vm = nullptr;
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    assessforge::g_vm = vm;
    return JNI_VERSION_1_6;
}
