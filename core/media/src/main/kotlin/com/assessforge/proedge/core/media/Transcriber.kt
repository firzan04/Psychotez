package com.assessforge.proedge.core.media

import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import id.psychotez.content.model.Lang
import id.psychotez.interview.Loudness
import id.psychotez.interview.Piece
import id.psychotez.interview.Said
import id.psychotez.interview.Span
import id.psychotez.interview.SpeechCutter
import id.psychotez.interview.Transcript
import id.psychotez.interview.cleanHeard
import id.psychotez.interview.sentences
import id.psychotez.interview.spans
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** @property transcript null when no recogniser is installed for the language. Pauses and loudness are known all the same */
class HeardFile(val lengthMs: Long, val speech: List<Span>, val good: Int?, val transcript: Transcript?)

/** Turns a finished recording into text, piece by piece. Between two pieces any other heavy work gets its turn. */
@Singleton
class Transcriber @Inject constructor(private val ears: Ears, private val track: SoundTrack, private val heavy: HeavyWork, private val audio: UnifiedAudioEngine) {
    /**
     * @param words false when the words are already known from somewhere else
     * @param progress gets a share from 0 to 1
     */
    suspend fun read(file: File, lang: Lang, words: Boolean = true, progress: (Float) -> Unit = {}): HeardFile = withContext(Dispatchers.Default) {
        val cutter = SpeechCutter(SENTENCE_END_MS); val loudness = Loudness(); val pieces = ArrayList<Piece>()
        val length = ears.finder().use { finder ->
            val n = track.read(file) { window -> val speech = finder.push(window); pieces += cutter.push(window, speech); loudness.push(window, speech >= 0.5f) }
            pieces += cutter.end(); n
        }
        val speech = spans(cutter.flags); currentCoroutineContext().ensureActive()
        HeardFile(length, speech, loudness.percent, if (words) write(pieces, speech, lang, progress) else null)
    }

    private suspend fun write(pieces: List<Piece>, speech: List<Span>, lang: Lang, progress: (Float) -> Unit): Transcript? {
        if (ears.carefulPack(lang) == null) return null
        var open: CarefulEars? = null; val said = ArrayList<Said>(); val all = pieces.sumOf { it.samples.size.toLong() }.coerceAtLeast(1); var done = 0L; var work = 0L; var pack = ""
        try {
            for (piece in pieces) {
                currentCoroutineContext().ensureActive()
                heavy.run(HeavyWork.Job.TRANSCRIPT) {
                    val now = open ?: run { audio.releaseIdle(); checkNotNull(ears.careful(lang)) { "the speech pack is gone" }.also { open = it; pack = it.pack } }
                    val start = System.nanoTime(); val text = cleanHeard(now.write(piece.samples)); work += (System.nanoTime() - start) / 1_000_000
                    if (text.isNotEmpty()) said += sentences(Said(piece.startMs, piece.endMs, text))
                }
                done += piece.samples.size; progress(done.toFloat() / all)
            }
        } finally {
            open?.close()
        }
        if (pieces.isNotEmpty()) ears.measured(pack, work, all / 16)
        return Transcript(lang, pack.ifEmpty { ears.carefulPack(lang).orEmpty() }, said, speech)
    }

    private companion object { const val SENTENCE_END_MS = 750 }
}
