package com.assessforge.proedge.core.audio

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import com.assessforge.proedge.core.assets.AssetPack
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.assets.PackCategory
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.nativeai.SherpaVoice
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SpeechResult {
    /** @property problems what went wrong with better voices before this one worked */
    data class Spoken(val choice: VoiceChoice, val problems: List<String>) : SpeechResult

    /** Stopped by the user, by another app or because the headphones were pulled out. */
    data object Interrupted : SpeechResult
}

/**
 * The only way to make a sound in this app. Every request ends with something audible: a neural voice, the
 * phone's voice, or a tone. A missing or broken voice pack changes how it sounds, never whether the app runs.
 */
@Singleton
class UnifiedAudioEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val packs: AssetPackRepository,
    private val heavy: HeavyWork,
) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val routes = AudioRoutes(manager)
    private val focus = AudioFocus(context, manager)
    private val systemVoice = SystemVoice(context)
    private val clips = ClipPlayer(context)
    private val effects = EffectPlayer(routes.sampleRate)
    private val preferences = context.getSharedPreferences("audio", Context.MODE_PRIVATE)
    private val mutablePreferSystem = MutableStateFlow(preferences.getBoolean(PREFER_SYSTEM, false))

    private val turn = Mutex()
    @Volatile private var current: Deferred<SpeechResult>? = null

    private val voiceLock = Mutex()
    private var openVoice: Pair<String, SherpaVoice>? = null
    @Volatile private var playing: PcmStream? = null

    val route: StateFlow<AudioRoute> get() = routes.route
    val focusState: StateFlow<FocusState> get() = focus.state
    val outputSampleRate: Int get() = routes.sampleRate
    val preferSystemVoice: StateFlow<Boolean> = mutablePreferSystem.asStateFlow()

    fun setPreferSystemVoice(prefer: Boolean) {
        preferences.edit { putBoolean(PREFER_SYSTEM, prefer) }
        mutablePreferSystem.value = prefer
    }

    /** Speaks [text] and returns when it has been heard. A new call ends the one before. */
    suspend fun speak(text: String, locale: String, speed: Float = 1f): SpeechResult {
        val chain = voiceChain(locale, neuralVoices().map { NeuralVoice(it.pack.id, it.pack.locales()) }, systemLocales(), mutablePreferSystem.value)
        return speakWith(chain, text, speed)
    }

    /** False when nothing but a tone would be heard. */
    suspend fun canSpeak(locale: String): Boolean = voiceChain(locale, neuralVoices().map { NeuralVoice(it.pack.id, it.pack.locales()) }, systemLocales()).any { it.layer != VoiceLayer.TONE }

    /** For the audio check: tries exactly one voice, without a safety net. */
    internal suspend fun speakOnly(choice: VoiceChoice, text: String): SpeechResult = speakWith(listOf(choice), text, 1f)

    private suspend fun speakWith(chain: List<VoiceChoice>, text: String, speed: Float): SpeechResult {
        stop()
        return turn.withLock {
            supervisorScope {
                val job = async { firstThatWorks(chain, text, speed) }
                current = job
                try {
                    job.await()
                } catch (_: CancellationException) {
                    this@supervisorScope.ensureActive() // the caller itself was cancelled
                    SpeechResult.Interrupted
                } finally {
                    current = null
                }
            }
        }
    }

    private suspend fun firstThatWorks(chain: List<VoiceChoice>, text: String, speed: Float): SpeechResult {
        val problems = mutableListOf<String>()
        for (choice in chain) {
            try {
                when (choice.layer) {
                    VoiceLayer.NEURAL -> speakNeural(choice, text, speed)
                    VoiceLayer.SYSTEM -> focus.hold(object : StopListener() { override fun onPause() = onStop() }) { systemVoice.speak(text, choice.locale!!, speed) }
                    VoiceLayer.TONE -> effects.play(SoundEffect.NO_GO)
                }
                return SpeechResult.Spoken(choice, problems)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: AudioBusyException) {
                return SpeechResult.Interrupted
            } catch (error: Exception) {
                Log.w(TAG, "${choice.layer} ${choice.voiceId ?: choice.locale} failed", error)
                problems += "${choice.voiceId ?: choice.locale}: ${error.message}"
            }
        }
        throw IllegalStateException(problems.joinToString("; "))
    }

    private open inner class StopListener : AudioFocus.Listener {
        override fun onVolume(volume: Float) = Unit
        override fun onPause() = Unit
        override fun onResume() = Unit
        override fun onStop() = stop()
    }

    private suspend fun speakNeural(choice: VoiceChoice, text: String, speed: Float) {
        val ready = neuralVoices().first { it.pack.id == choice.voiceId }
        // While a video is recorded or a text is written, the phone's own voice speaks instead.
        heavy.runWithin(LONGEST_WAIT, HeavyWork.Job.VOICE) { speakNeural(ready, choice, text, speed) } ?: error("the phone is busy")
    }

    private suspend fun speakNeural(ready: ReadyPack, choice: VoiceChoice, text: String, speed: Float) {
        withVoice(ready, choice.locale!!) { voice ->
            PcmStream(voice.sampleRate).use { stream ->
                playing = stream
                val listener = object : StopListener() {
                    override fun onVolume(volume: Float) = stream.setVolume(volume)
                    override fun onPause() = stream.pause()
                    override fun onResume() = stream.resume()
                }
                focus.hold(listener) {
                    coroutineScope {
                        // The next sentence is made while this one is heard.
                        val sentences = Channel<FloatArray>(capacity = 4)
                        launch(Dispatchers.Default) {
                            try {
                                var heard = false
                                val all = voice.speak(text, ready.pack.speakers[choice.locale] ?: 0, speed) { chunk ->
                                    heard = true
                                    check(chunk.all { it.isFinite() }) { "the sound is damaged" }
                                    sentences.trySendBlocking(chunk).isSuccess
                                }
                                if (!heard) {
                                    problemIn(all)?.let { error(it) }
                                    sentences.send(all)
                                }
                            } finally {
                                sentences.close()
                            }
                        }
                        try {
                            for (chunk in sentences) stream.write(chunk)
                        } finally {
                            sentences.cancel() // lets the voice stop too
                        }
                        stream.finish()
                    }
                }
                playing = null
            }
        }
    }

    /** Makes a short sample without playing it. Returns null when the voice is fine. */
    internal suspend fun checkNeuralVoice(ready: ReadyPack, locale: String, text: String): Pair<Int, String?> = try {
        heavy.run(HeavyWork.Job.VOICE) {
            withVoice(ready, locale) { voice ->
                withContext(Dispatchers.Default) { voice.sampleRate to problemIn(voice.speak(text, ready.pack.speakers[locale] ?: 0)) }
            }
        }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (error: Exception) {
        0 to (error.message ?: error::class.simpleName)
    }

    /** Only one voice is kept in memory: each takes 60 to 300 MB. */
    private suspend fun <T> withVoice(ready: ReadyPack, locale: String, block: suspend (SherpaVoice) -> T): T = voiceLock.withLock {
        val key = "${ready.dir}|$locale"
        val open = openVoice?.takeIf { it.first == key }?.second ?: run {
            openVoice?.second?.close()
            openVoice = null
            withContext(Dispatchers.Default) { SherpaVoice.open(VoiceLayout.find(ready.dir, locale), language = locale.lowercase()) }.also { openVoice = key to it }
        }
        block(open)
    }

    fun play(effect: SoundEffect) {
        try {
            effects.play(effect)
        } catch (error: IllegalStateException) {
            Log.w(TAG, "$effect failed", error) // the phone has no free audio track: skip a beep, keep the app
        }
    }

    /** Plays a sound file or the sound of a video, and returns at its end. */
    suspend fun playClip(uri: Uri) {
        stop()
        turn.withLock { clips.play(uri) }
    }

    /** Ends what is being said. Safe from any thread. */
    fun stop() {
        current?.cancel()
        systemVoice.stop()
    }

    /** Ends what is being said within a tenth of a second, without a click. */
    suspend fun hush() {
        playing?.let { stream -> runCatching { for (step in 4 downTo 0) { stream.setVolume(step / 5f); delay(16) } } }
        stop()
    }

    /** Frees the memory of voices and tones. They come back at the next use. */
    suspend fun releaseIdle() = voiceLock.withLock {
        openVoice?.second?.close()
        openVoice = null
        effects.release()
    }

    internal suspend fun neuralVoices(): List<ReadyPack> = packs.readyPacks.first().filter { it.pack.category == PackCategory.TTS }
    internal suspend fun systemLocales(): Set<String> = systemVoice.available(LOCALES)

    companion object {
        private const val LONGEST_WAIT = 3_000L

        /** The accents the app offers. */
        val LOCALES = listOf("id-ID", "en-GB", "en-US", "en-AU")
        private const val TAG = "UnifiedAudioEngine"
        private const val PREFER_SYSTEM = "prefer_system_voice"
    }
}

internal fun AssetPack.locales(): List<String> = (listOfNotNull(locale) + speakers.keys).distinct()
