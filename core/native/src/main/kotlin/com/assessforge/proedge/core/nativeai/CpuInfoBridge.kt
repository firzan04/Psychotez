package com.assessforge.proedge.core.nativeai

/** Raw calls into libassessforge_core.so. Use [CpuInfo] instead. */
internal object CpuInfoBridge {
    external fun describe(root: String?): LongArray?
}

/** What the phone's processor looks like, and whether threads may be pinned to its fast cores. */
data class CpuInfo(
    /** Top speed of each core in kHz, 0 where Android does not tell. */
    val coreKhz: List<Long>,
    /** Ids of the fast cores, strongest first. Empty when all cores are equal. */
    val bigCores: List<Int>,
    /** Worker threads for the language and speech models: 2 on the Helio G96. */
    val recommendedThreads: Int,
    /** 0 when pinning works or is not needed, otherwise the Linux error number. */
    val pinError: Int,
) {
    val pinningWorks: Boolean get() = bigCores.isNotEmpty() && pinError == 0

    companion object {
        /** [root] exists for tests, which describe a phone with a made-up folder. */
        internal fun parse(raw: LongArray): CpuInfo {
            val cores = raw[2].toInt()
            return CpuInfo(
                coreKhz = raw.slice(3 until 3 + cores),
                bigCores = raw.drop(3 + cores).map { it.toInt() },
                recommendedThreads = raw[0].toInt(),
                pinError = raw[1].toInt(),
            )
        }

        /** Used when the native library itself is missing. */
        fun unknown(): CpuInfo {
            val cores = Runtime.getRuntime().availableProcessors()
            return CpuInfo(List(cores) { 0L }, emptyList(), cores.coerceIn(1, 2), 0)
        }
    }
}
