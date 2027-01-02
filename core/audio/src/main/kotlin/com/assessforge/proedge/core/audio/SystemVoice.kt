package com.assessforge.proedge.core.audio

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Layer 2: the voice that comes with the phone. It needs no pack, only an engine such as Google's. */
internal class SystemVoice(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var engine: TextToSpeech? = null
    private var retryAfter = 0L

    /** Waits for the engine to start. Speaking before that is the classic reason for silence. */
    private suspend fun ready(): TextToSpeech? = lock.withLock {
        // An engine that did not start would cost 8 seconds at every sentence.
        if (engine == null && SystemClock.elapsedRealtime() < retryAfter) return@withLock null
        engine ?: withContext(Dispatchers.Main) {
            val started = CompletableDeferred<Boolean>()
            val candidate = TextToSpeech(context) { status -> started.complete(status == TextToSpeech.SUCCESS) }
            if (withTimeoutOrNull(START_MILLIS) { started.await() } == true) {
                candidate.setAudioAttributes(SPEECH_ATTRIBUTES)
                candidate
            } else {
                candidate.shutdown()
                retryAfter = SystemClock.elapsedRealtime() + 60_000
                null
            }
        }.also { engine = it }
    }

    /** Which of [tags] the phone can speak right now, without a download. */
    suspend fun available(tags: List<String>): Set<String> {
        val tts = ready() ?: return emptySet()
        return withContext(Dispatchers.IO) { tags.filter { runCatching { tts.isLanguageAvailable(Locale.forLanguageTag(it)) }.getOrDefault(-2) >= TextToSpeech.LANG_COUNTRY_AVAILABLE }.toSet() }
    }

    suspend fun speak(text: String, tag: String, speed: Float) {
        val tts = checkNotNull(ready()) { "the phone has no speech engine" }
        check(withContext(Dispatchers.IO) { tts.setLanguage(Locale.forLanguageTag(tag)) } >= TextToSpeech.LANG_AVAILABLE) { "the phone has no voice for $tag" }
        tts.setSpeechRate(speed)
        // Some engines accept a text and then never report back. Nobody speaks slower than this limit.
        val limit = START_MILLIS + (text.length * 200 / speed).toLong()
        val error = withTimeoutOrNull(limit) { utter(tts, text) } ?: "the speech engine does not answer"
        check(error.isEmpty()) { error }
    }

    /** Returns an empty text when all went well. */
    private suspend fun utter(tts: TextToSpeech, text: String): String = suspendCancellableCoroutine { waiting ->
        val id = UUID.randomUUID().toString()
        fun end(utterance: String?, result: String) { if (utterance == id && waiting.isActive) waiting.resume(result) }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = end(utteranceId, "")
            override fun onStop(utteranceId: String?, interrupted: Boolean) = end(utteranceId, "")
            override fun onError(utteranceId: String?, errorCode: Int) = end(utteranceId, "speech engine error $errorCode")
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = end(utteranceId, "speech engine error")
        })
        waiting.invokeOnCancellation { tts.stop() }
        if (tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) {
            end(id, "the speech engine refused the text")
        }
    }

    fun stop() { engine?.stop() }

    private companion object {
        const val START_MILLIS = 8_000L
    }
}
