package com.assessforge.proedge.core.nativeai

import java.io.File

private fun File?.bytes() = (this?.path ?: "").encodeToByteArray()

private fun requireFiles(vararg files: File?) {
    check(NativeRuntime.aiReady) { "on-device AI is not available in this build" }
    // sherpa-onnx ends the whole app on some missing files, so every path is checked here first.
    files.filterNotNull().forEach { require(it.canRead()) { "missing model file: ${it.name}" } }
}

/** The files of one voice, as found on disk. */
data class VoiceFiles(
    val kind: Kind,
    val model: File,
    val tokens: File,
    /** Pronunciation data. Its files are checked before use, because espeak-ng ends the app without them. */
    val espeakData: File?,
    /** Kokoro only: the speaker styles. */
    val voices: File? = null,
    val lexicons: List<File> = emptyList(),
) {
    enum class Kind { VITS, KOKORO }
}

/** A neural voice in memory. */
class SherpaVoice private constructor(pointer: Long) : NativeHandle(pointer) {
    private val info = SherpaBridge.ttsInfo(pointer)
    val sampleRate: Int = info[0]
    val speakers: Int = info[1]

    /** Turns text into samples between -1 and 1. [onChunk] gets them sentence by sentence; return false to stop. */
    fun speak(text: String, speaker: Int = 0, speed: Float = 1f, onChunk: ((FloatArray) -> Boolean)? = null): FloatArray = use {
        val listener = onChunk?.let { callback -> ChunkListener { samples -> callback(samples) } }
        SherpaBridge.ttsSpeak(it, text.encodeToByteArray(), speaker.coerceIn(0, maxOf(0, speakers - 1)), speed, listener) ?: FloatArray(0)
    }

    override fun release(pointer: Long) = SherpaBridge.ttsClose(pointer)

    companion object {
        private val ESPEAK_FILES = listOf("phontab", "phonindex", "phondata", "intonations")

        fun open(files: VoiceFiles, language: String = "", threads: Int = NativeRuntime.cpu.recommendedThreads): SherpaVoice {
            requireFiles(files.model, files.tokens, files.voices, *files.lexicons.toTypedArray())
            files.espeakData?.let { dir -> requireFiles(*ESPEAK_FILES.map(dir::resolve).toTypedArray()) }
            require(files.kind != VoiceFiles.Kind.KOKORO || files.voices != null) { "a Kokoro voice needs voices.bin" }
            return SherpaVoice(
                SherpaBridge.ttsOpen(
                    if (files.kind == VoiceFiles.Kind.KOKORO) 1 else 0,
                    files.model.bytes(), files.voices.bytes(), files.tokens.bytes(), files.espeakData.bytes(),
                    files.lexicons.joinToString(",") { it.path }.encodeToByteArray(), language.encodeToByteArray(), threads,
                ),
            )
        }
    }
}

/** One stretch of speech. [start] counts samples since the detector was opened or reset. */
class SpeechSegment(val start: Long, val samples: FloatArray)

/** Finds speech in a stream of samples with the Silero model. */
class SherpaSpeechDetector private constructor(pointer: Long) : NativeHandle(pointer) {
    /** Returns whether someone is speaking now. */
    fun accept(samples: FloatArray, count: Int = samples.size): Boolean = use { SherpaBridge.vadAccept(it, samples, count) }

    /** The next finished stretch of speech, or null. */
    fun next(): SpeechSegment? = use {
        val start = SherpaBridge.vadNextStart(it)
        if (start < 0) null else SherpaBridge.vadTakeNext(it)?.let { samples -> SpeechSegment(start, samples) }
    }

    /** Call at the end of a recording, so that the last words are not lost. */
    fun flush() = use(SherpaBridge::vadFlush)
    fun reset() = use(SherpaBridge::vadReset)

    override fun release(pointer: Long) = SherpaBridge.vadClose(pointer)

    companion object {
        fun open(
            model: File, threshold: Float = 0.5f, minSilenceSec: Float = 0.75f, minSpeechSec: Float = 0.25f,
            maxSpeechSec: Float = 30f, sampleRate: Int = 16_000, bufferSec: Float = 60f,
        ): SherpaSpeechDetector {
            requireFiles(model)
            return SherpaSpeechDetector(SherpaBridge.vadOpen(model.bytes(), threshold, minSilenceSec, minSpeechSec, maxSpeechSec, sampleRate, bufferSec))
        }
    }
}

/** [ended] is true when the speaker has finished the sentence. */
data class LiveCaption(val text: String, val ended: Boolean)

/** Live captions with a streaming Zipformer model. */
class SherpaLiveRecognizer private constructor(pointer: Long) : NativeHandle(pointer) {
    /** Starts a new sentence. [hotwords] are phrases to listen for; they need a model opened with a word-piece list. */
    fun start(hotwords: List<String> = emptyList()) = use { SherpaBridge.liveStart(it, hotwords.joinToString("\n").encodeToByteArray()) }

    fun accept(samples: FloatArray, count: Int = samples.size, sampleRate: Int = 16_000, last: Boolean = false): LiveCaption = use {
        val raw = SherpaBridge.liveAccept(it, samples, count, sampleRate, last)
        LiveCaption(raw.decodeToString(1, raw.size).trim(), raw[0] == 1.toByte())
    }

    override fun release(pointer: Long) = SherpaBridge.liveClose(pointer)

    companion object {
        fun open(
            encoder: File, decoder: File, joiner: File, tokens: File, wordPieces: File? = null,
            hotwordScore: Float = 1.5f, endSilenceSec: Float = 1.2f, threads: Int = NativeRuntime.cpu.recommendedThreads,
        ): SherpaLiveRecognizer {
            requireFiles(encoder, decoder, joiner, tokens, wordPieces)
            return SherpaLiveRecognizer(
                SherpaBridge.liveOpen(
                    encoder.bytes(), decoder.bytes(), joiner.bytes(), tokens.bytes(), wordPieces.bytes(),
                    wordPieces != null, hotwordScore, endSilenceSec, threads,
                ),
            )
        }
    }
}

/** The slower second pass over a finished sentence, with Whisper or Moonshine. */
class SherpaCarefulRecognizer private constructor(pointer: Long) : NativeHandle(pointer) {
    /** Returns JSON with the fields text, tokens and timestamps. */
    fun transcribe(samples: FloatArray, sampleRate: Int = 16_000): String =
        use { SherpaBridge.carefulTranscribe(it, samples, samples.size, sampleRate).decodeToString() }

    override fun release(pointer: Long) = SherpaBridge.carefulClose(pointer)

    companion object {
        fun openWhisper(encoder: File, decoder: File, tokens: File, language: String, threads: Int = NativeRuntime.cpu.recommendedThreads): SherpaCarefulRecognizer {
            requireFiles(encoder, decoder, tokens)
            return SherpaCarefulRecognizer(
                SherpaBridge.carefulOpen(0, encoder.bytes(), decoder.bytes(), null.bytes(), null.bytes(), tokens.bytes(), language.encodeToByteArray(), threads),
            )
        }

        fun openMoonshine(
            preprocessor: File, encoder: File, uncachedDecoder: File, cachedDecoder: File, tokens: File,
            threads: Int = NativeRuntime.cpu.recommendedThreads,
        ): SherpaCarefulRecognizer {
            requireFiles(preprocessor, encoder, uncachedDecoder, cachedDecoder, tokens)
            return SherpaCarefulRecognizer(
                SherpaBridge.carefulOpen(
                    1, preprocessor.bytes(), encoder.bytes(), uncachedDecoder.bytes(), cachedDecoder.bytes(),
                    tokens.bytes(), ByteArray(0), threads,
                ),
            )
        }
    }
}

/** Adds commas, full stops and capitals to a plain English transcript. */
class SherpaPunctuation private constructor(pointer: Long) : NativeHandle(pointer) {
    fun add(text: String): String = use { SherpaBridge.punctuationAdd(it, text.encodeToByteArray()).decodeToString() }

    override fun release(pointer: Long) = SherpaBridge.punctuationClose(pointer)

    companion object {
        fun open(model: File, wordPieces: File): SherpaPunctuation {
            requireFiles(model, wordPieces)
            return SherpaPunctuation(SherpaBridge.punctuationOpen(model.bytes(), wordPieces.bytes()))
        }
    }
}
