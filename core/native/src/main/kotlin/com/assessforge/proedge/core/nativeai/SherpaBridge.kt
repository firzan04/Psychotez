package com.assessforge.proedge.core.nativeai

/** Raw calls into libassessforge_ai.so. Use the classes in SpeechModels.kt instead. */
internal object SherpaBridge {
    external fun version(): ByteArray

    external fun ttsOpen(
        kind: Int, model: ByteArray, voices: ByteArray, tokens: ByteArray, dataDir: ByteArray,
        lexicon: ByteArray, language: ByteArray, threads: Int,
    ): Long
    external fun ttsInfo(handle: Long): IntArray
    external fun ttsSpeak(handle: Long, text: ByteArray, speaker: Int, speed: Float, listener: ChunkListener?): FloatArray?
    external fun ttsClose(handle: Long)

    external fun vadOpen(
        model: ByteArray, threshold: Float, minSilenceSec: Float, minSpeechSec: Float, maxSpeechSec: Float,
        sampleRate: Int, bufferSec: Float,
    ): Long
    external fun vadAccept(handle: Long, samples: FloatArray, count: Int): Boolean
    external fun vadNextStart(handle: Long): Long
    external fun vadTakeNext(handle: Long): FloatArray?
    external fun vadFlush(handle: Long)
    external fun vadReset(handle: Long)
    external fun vadClose(handle: Long)

    external fun liveOpen(
        encoder: ByteArray, decoder: ByteArray, joiner: ByteArray, tokens: ByteArray, bpeVocab: ByteArray,
        useHotwords: Boolean, hotwordScore: Float, endSilenceSec: Float, threads: Int,
    ): Long
    external fun liveStart(handle: Long, hotwords: ByteArray)
    external fun liveAccept(handle: Long, samples: FloatArray, count: Int, sampleRate: Int, last: Boolean): ByteArray
    external fun liveClose(handle: Long)

    external fun carefulOpen(
        kind: Int, first: ByteArray, second: ByteArray, third: ByteArray, fourth: ByteArray,
        tokens: ByteArray, language: ByteArray, threads: Int,
    ): Long
    external fun carefulTranscribe(handle: Long, samples: FloatArray, count: Int, sampleRate: Int): ByteArray
    external fun carefulClose(handle: Long)

    external fun punctuationOpen(model: ByteArray, bpeVocab: ByteArray): Long
    external fun punctuationAdd(handle: Long, text: ByteArray): ByteArray
    external fun punctuationClose(handle: Long)
}

/** Called from C++. The name and signature are fixed: see ChunkListener in sherpa_bridge_jni.cpp. */
internal fun interface ChunkListener {
    fun onChunk(samples: FloatArray): Boolean
}
