package com.assessforge.proedge.core.nativeai

/**
 * Loads the two native libraries once and remembers how that went.
 *
 * Nothing here can crash the app: a build made with USE_STUB_NATIVE=true, or a phone on which a library
 * does not load, ends in [AiStatus.Unavailable], and the audio engine then uses Android's own voice.
 */
object NativeRuntime {
    sealed interface AiStatus {
        data class Ready(val sherpaVersion: String) : AiStatus
        data class Unavailable(val reason: String) : AiStatus
    }

    val cpu: CpuInfo by lazy {
        runCatching {
            System.loadLibrary("assessforge_core")
            CpuInfoBridge.describe(null)?.let(CpuInfo::parse)
        }.getOrNull() ?: CpuInfo.unknown()
    }

    val ai: AiStatus by lazy {
        try {
            System.loadLibrary("assessforge_ai")
            AiStatus.Ready(SherpaBridge.version().decodeToString())
        } catch (error: UnsatisfiedLinkError) {
            AiStatus.Unavailable(error.message ?: "library missing")
        } catch (error: SecurityException) {
            AiStatus.Unavailable(error.message ?: "library blocked")
        }
    }

    val aiReady: Boolean get() = ai is AiStatus.Ready
}
