package com.assessforge.proedge.core.media

import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.audio.AudioRoute
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import id.psychotez.content.model.Lang
import id.psychotez.interview.BargeIn
import id.psychotez.interview.Piece
import id.psychotez.interview.SPEECH_RATE
import id.psychotez.interview.SpeechCutter
import id.psychotez.interview.WINDOW
import id.psychotez.interview.WINDOW_MS
import id.psychotez.interview.cleanHeard
import id.psychotez.interview.meanDb
import id.psychotez.interview.peakDb
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** @property peakDb how loud it is right now */
data class VoiceLevel(val peakDb: Float = -90f, val speaking: Boolean = false)
enum class TurnEnd { SILENCE, TIME_UP, PRESSED }
data class VoiceAnswer(val durationMs: Long, val end: TurnEnd, val spoke: Boolean)
/** What the captions can do. BY_SENTENCE: each sentence appears after its end. */
enum class CaptionKind { NONE, BY_SENTENCE, LIVE }

/** One open microphone for a whole conversation. It hears the person while the app talks, and keeps the answer from the first sound on. */
class VoiceLink @Inject constructor(private val microphone: Microphone, private val ears: Ears, private val audio: UnifiedAudioEngine, private val heavy: HeavyWork) {
    private sealed interface Mode { data object Idle : Mode; class Talk(val barge: BargeIn, val heard: CompletableDeferred<Unit>) : Mode
        class Answer(val wav: WavFile, val cutter: SpeechCutter, val sentences: SpeechCutter, val longestMs: Long, val patienceMs: Int?, val early: Boolean, val end: CompletableDeferred<VoiceAnswer>) : Mode { var begun = false; var spoke = false; @Volatile var pressed = false; var silentMs = 0 } }
    @Volatile private var mode: Mode = Mode.Idle
    /** The answer that the captions belong to. Its last sentence is still being written when it is over. */
    @Volatile private var last: Mode.Answer? = null
    private val unwritten = MutableStateFlow(0)
    private val memory = ArrayDeque<FloatArray>()
    private val mutableLevel = MutableStateFlow(VoiceLevel()); val level: StateFlow<VoiceLevel> = mutableLevel.asStateFlow()
    private val mutableCaption = MutableStateFlow(""); val caption: StateFlow<String> = mutableCaption.asStateFlow()
    private val mutableKind = MutableStateFlow(CaptionKind.NONE); val captions: StateFlow<CaptionKind> = mutableKind.asStateFlow()
    private val headphones get() = audio.route.value.let { it == AudioRoute.WIRED || it == AudioRoute.USB || it == AudioRoute.BLUETOOTH }

    /** Listens until the caller is cancelled. Throws when the microphone is lost. */
    suspend fun run(lang: Lang) = withContext(Dispatchers.Default) {
        coroutineScope {
            val finder = ears.finder(); val live = ears.live(lang); val bySentence = live == null && ears.carefulPack(lang) != null
            mutableKind.value = if (live != null) CaptionKind.LIVE else if (bySentence) CaptionKind.BY_SENTENCE else CaptionKind.NONE
            val sentences = Channel<Pair<Mode.Answer, Piece>>(Channel.UNLIMITED); if (bySentence) launch { write(lang, sentences) }
            var fixed = ""; var of: Mode? = null
            try {
                microphone.listen(loudspeaker = !headphones).collect { window ->
                    val speech = finder.push(window); val loud = peakDb(window); val now = mode
                    mutableLevel.value = VoiceLevel(loud, speech >= 0.5f); memory.addLast(window); if (memory.size > BACK) memory.removeFirst()
                    when (now) {
                        Mode.Idle -> Unit
                        is Mode.Talk -> if (now.barge.push(speech >= 0.5f, meanDb(window))) now.heard.complete(Unit)
                        is Mode.Answer -> {
                            if (of !== now) { of = now; fixed = "" }
                            now.take(window, speech) { piece -> if (bySentence) { unwritten.update { it + 1 }; sentences.trySend(now to piece) } }
                            live?.push(window)?.let { c -> val text = (fixed + " " + c.text).trim(); if (c.ended) fixed = text; if (mode === now) mutableCaption.value = text }
                        }
                    }
                }
            } finally {
                (mode as? Mode.Answer)?.let { it.wav.close(); it.end.cancel() }; mode = Mode.Idle; unwritten.value = 0; finder.close(); live?.close(); sentences.close()
            }
        }
    }

    private fun Mode.Answer.take(window: FloatArray, speech: Float, sentence: (Piece) -> Unit) {
        if (end.isCompleted) return
        if (!begun) { begun = true; if (early) { memory.dropLast(1).forEach(wav::write); spoke = true } }
        wav.write(window); cutter.push(window, speech); sentences.push(window, speech).forEach(sentence)
        if (cutter.speaking) spoke = true
        silentMs = if (speech >= 0.5f) 0 else silentMs + WINDOW_MS
        val why = when { pressed -> TurnEnd.PRESSED; wav.durationMs >= longestMs -> TurnEnd.TIME_UP; spoke && patienceMs != null && silentMs >= patienceMs -> TurnEnd.SILENCE; else -> return }
        sentences.end().forEach(sentence); wav.close(); end.complete(VoiceAnswer(wav.durationMs, why, spoke))
    }

    /** The captions of Indonesian: a whole sentence at a time. They are only for reading along, the final text is made later. */
    private suspend fun write(lang: Lang, sentences: Channel<Pair<Mode.Answer, Piece>>) {
        var open: CarefulEars? = null
        try {
            for ((of, piece) in sentences) {
                if (last === of) { // otherwise another answer has begun
                    val text = heavy.run(HeavyWork.Job.TRANSCRIPT) { val now = open ?: ears.careful(lang)?.also { open = it }; now?.write(piece.samples)?.let(::cleanHeard).orEmpty() }
                    if (last === of && text.isNotEmpty()) mutableCaption.value = (mutableCaption.value + " " + text).trim()
                }
                unwritten.update { (it - 1).coerceAtLeast(0) }
            }
        } finally { open?.close() }
    }

    /** Runs while the app talks. Returns as soon as the person has spoken for 300 ms, and then the app should be quiet. */
    suspend fun interrupted() { val talk = Mode.Talk(BargeIn(loudspeaker = !headphones), CompletableDeferred()); mode = talk; try { talk.heard.await() } finally { if (mode === talk) mode = Mode.Idle } }

    /**
     * Records one answer.
     *
     * @param patienceMs silence after which the answer is over. Null: only the button or the time ends it
     * @param early the person already began, while the app was still talking. The last second is then part of the answer
     */
    suspend fun answer(file: File, longestMs: Long, patienceMs: Int?, early: Boolean): VoiceAnswer {
        mutableCaption.value = ""
        val now = Mode.Answer(WavFile(file), SpeechCutter(patienceMs ?: 1_400), SpeechCutter(750), longestMs, patienceMs, early, CompletableDeferred())
        last = now; mode = now
        try { return now.end.await() } finally { if (mode === now) mode = Mode.Idle }
    }
    /** What the last answer said, as far as it was understood. Waits a moment for its last sentence. */
    suspend fun heard(): String { withTimeoutOrNull(WRITTEN_MS) { unwritten.first { it == 0 } }; return caption.value }
    fun finish() { (mode as? Mode.Answer)?.pressed = true }

    private companion object { const val WRITTEN_MS = 6_000L; /** One second and a bit. */ const val BACK = SPEECH_RATE * 11 / 10 / WINDOW }
}
