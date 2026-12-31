package com.assessforge.proedge.core.audio

import android.content.Context
import android.net.Uri
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.PackCategory
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.database.AudioHealth
import com.assessforge.proedge.core.database.AudioHealthDao
import com.assessforge.proedge.core.database.AudioHealthRow
import com.assessforge.proedge.core.database.AudioKind
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.nativeai.NativeRuntime
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps a list of every voice and sound with its state, so that a silent one is found before it is needed. */
@Singleton
class AudioHealthRegistry @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: AudioHealthDao,
    private val packs: AssetPackRepository,
    private val engine: UnifiedAudioEngine,
) {
    private val lock = Mutex()
    val rows: Flow<List<AudioHealthRow>> = dao.observeAll()

    /**
     * @param deep lets every installed voice say a few words in memory. Without it, only the files are looked at,
     * which takes milliseconds and runs at every start.
     */
    suspend fun check(deep: Boolean) = lock.withLock {
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val system = engine.systemLocales()
            val rows = neuralRows(system, deep, started) + systemRows(system, started) + effectRows(started) + listOfNotNull(if (deep) clipRow(started) else null)
            dao.save(rows)
            if (deep) dao.deleteOlderThan(started) // packs that no longer exist
        }
    }

    /** Lets the user hear one line of the list. */
    suspend fun testPlay(row: AudioHealthRow): SpeechResult? {
        val key = row.voiceOrSfxId.substringAfter(':')
        return when (row.kind) {
            AudioKind.NEURAL_TTS, AudioKind.SYSTEM_TTS -> {
                val locale = row.locale ?: return null
                engine.speak(sample(locale), locale)
            }
            AudioKind.SYNTH_SFX -> { engine.play(SoundEffect.valueOf(key)); null }
            AudioKind.AUDIO_CLIP -> { engine.playClip(Uri.fromFile(testClip())); null }
        }
    }

    private suspend fun neuralRows(system: Set<String>, deep: Boolean, now: Long): List<AudioHealthRow> =
        packs.packs.first().filter { it.pack.category == PackCategory.TTS }.flatMap { (pack, row) ->
            pack.locales().map { locale ->
                val fallback = locale in system
                fun result(status: AudioHealth, error: String?, sampleRate: Int = 0) = AudioHealthRow(
                    voiceOrSfxId = "neural:${pack.id}:$locale", packId = pack.id, kind = AudioKind.NEURAL_TTS, locale = locale,
                    resolvedPath = row.localDirPath, sampleRateHz = sampleRate, status = status, lastTestedAt = now, lastErrorMsg = error,
                )
                val dir = row.localDirPath?.let(::File)
                val ai = NativeRuntime.ai
                when {
                    row.state != PackState.COMPLETED || dir == null -> result(if (fallback) AudioHealth.FALLBACK else AudioHealth.MISSING, null)
                    ai is NativeRuntime.AiStatus.Unavailable -> result(if (fallback) AudioHealth.FALLBACK else AudioHealth.MISSING, ai.reason)
                    deep -> {
                        val (sampleRate, problem) = engine.checkNeuralVoice(ReadyPack(pack, dir), locale, sample(locale))
                        result(if (problem == null) AudioHealth.OK else AudioHealth.CORRUPT, problem, sampleRate)
                    }
                    else -> {
                        val problem = runCatching { VoiceLayout.find(dir, locale) }.exceptionOrNull()
                        result(if (problem == null) AudioHealth.OK else AudioHealth.CORRUPT, problem?.message)
                    }
                }
            }
        }

    private fun systemRows(system: Set<String>, now: Long) = UnifiedAudioEngine.LOCALES.map { locale ->
        AudioHealthRow("system:$locale", null, AudioKind.SYSTEM_TTS, locale, null, 0, if (locale in system) AudioHealth.OK else AudioHealth.MISSING, now, null)
    }

    private fun effectRows(now: Long) = SoundEffect.entries.map { effect ->
        val problem = problemIn(ToneSynth.render(effect, engine.outputSampleRate))
        AudioHealthRow("sfx:$effect", null, AudioKind.SYNTH_SFX, null, null, engine.outputSampleRate, if (problem == null) AudioHealth.OK else AudioHealth.CORRUPT, now, problem)
    }

    /** Proves that Media3 can open and finish a file on this phone. The clip is a click of 18 ms. */
    private suspend fun clipRow(now: Long): AudioHealthRow? {
        val file = testClip()
        val problem = try {
            val ended = withTimeoutOrNull(10_000) { engine.playClip(Uri.fromFile(file)) }
            if (ended == null) "the sound does not end" else null
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: AudioBusyException) {
            return null // says nothing about the player
        } catch (error: Exception) {
            error.message ?: error::class.simpleName
        }
        return AudioHealthRow("clip:media3", null, AudioKind.AUDIO_CLIP, null, file.path, 48_000, if (problem == null) AudioHealth.OK else AudioHealth.CORRUPT, now, problem)
    }

    private fun testClip() = File(context.cacheDir, "audio-check.wav").also { file ->
        if (!file.exists()) writeWav(file, ToneSynth.render(SoundEffect.CLICK, 48_000) + FloatArray(4_800), 48_000)
    }

    private fun sample(locale: String) =
        if (locale.startsWith("id")) "Halo, suara ini siap dipakai untuk latihan." else "Hello, this voice is ready for your practice."
}
