package com.assessforge.proedge.core.nativeai

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Raw calls into libassessforge_ai.so. Use [LlamaEvaluator] instead. */
internal object LlamaBridge {
    external fun load(modelPath: ByteArray, libraryDir: ByteArray, contextSize: Int, threads: Int): Long
    external fun generate(
        handle: Long, system: ByteArray, user: ByteArray, grammar: ByteArray, maxTokens: Int,
        temperature: Float, topP: Float, topK: Int, minP: Float, seed: Int, listener: TextListener?,
    ): ByteArray?
    external fun cancel(handle: Long)
    external fun countTokens(handle: Long, text: ByteArray): Int
    external fun stats(handle: Long): DoubleArray
    external fun describe(handle: Long): ByteArray
    external fun close(handle: Long)
}

/** Called from C++. The name and signature are fixed: see TextListener in llama_evaluator_jni.cpp. */
internal fun interface TextListener {
    fun onText(utf8: ByteArray): Boolean
}

/** How the model chooses words. A temperature of 0 always takes the most likely one. */
data class SamplingOptions(
    val maxTokens: Int = 512,
    val temperature: Float = 0.2f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val minP: Float = 0.05f,
    val seed: Int = 0,
)

data class GenerationStats(
    val contextSize: Int,
    val promptTokens: Int,
    val generatedTokens: Int,
    val promptMillis: Double,
    val generationMillis: Double,
    val modelBytes: Long,
) {
    val tokensPerSecond: Double get() = if (generationMillis > 0) generatedTokens * 1000.0 / generationMillis else 0.0
}

/**
 * One language model in memory. Load it on a background thread: opening a 1 GB file takes seconds.
 * Every request starts without memory of the one before.
 */
class LlamaEvaluator private constructor(pointer: Long) : NativeHandle(pointer) {
    /** Kept outside the lock, so that [cancel] works while [generate] is running. */
    private val running = AtomicLong(0)
    @Volatile private var cancelled = false

    val description: String get() = use { LlamaBridge.describe(it).decodeToString() }

    val stats: GenerationStats get() = use {
        val raw = LlamaBridge.stats(it)
        GenerationStats(raw[0].toInt(), raw[1].toInt(), raw[2].toInt(), raw[3], raw[4], raw[5].toLong())
    }

    fun countTokens(text: String): Int = use { LlamaBridge.countTokens(it, text.encodeToByteArray()) }

    /**
     * @param grammar GBNF rules that the answer must follow, with a rule called "root". Empty for free text.
     * @param onText receives the answer piece by piece. Return false to stop.
     */
    fun generate(
        system: String,
        user: String,
        grammar: String = "",
        options: SamplingOptions = SamplingOptions(),
        onText: (String) -> Boolean = { true },
    ): String = use { pointer ->
        cancelled = false
        running.set(pointer)
        try {
            LlamaBridge.generate(
                pointer, system.encodeToByteArray(), user.encodeToByteArray(), grammar.encodeToByteArray(),
                options.maxTokens, options.temperature, options.topP, options.topK, options.minP, options.seed,
                TextListener { utf8 -> !cancelled && onText(utf8.decodeToString()) },
            )?.decodeToString().orEmpty()
        } finally {
            synchronized(running) { running.set(0) }
        }
    }

    /** Stops [generate] within one step. Safe from any thread, also when nothing is running. */
    fun cancel() = synchronized(running) {
        cancelled = true
        val pointer = running.get()
        if (pointer != 0L) LlamaBridge.cancel(pointer)
    }

    override fun release(pointer: Long) = LlamaBridge.close(pointer)

    companion object {
        /** @param nativeLibraryDir Context.applicationInfo.nativeLibraryDir, where the CPU libraries lie */
        fun open(model: File, nativeLibraryDir: File, contextSize: Int = 4096, threads: Int = NativeRuntime.cpu.recommendedThreads): LlamaEvaluator {
            check(NativeRuntime.aiReady) { "on-device AI is not available in this build" }
            require(model.canRead()) { "model file not found" }
            return LlamaEvaluator(LlamaBridge.load(model.path.encodeToByteArray(), nativeLibraryDir.path.encodeToByteArray(), contextSize, threads))
        }
    }
}
