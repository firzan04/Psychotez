package com.assessforge.proedge.core.media

import android.content.Context
import androidx.core.content.edit
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.nativeai.SherpaCarefulRecognizer
import com.assessforge.proedge.core.nativeai.SherpaLiveRecognizer
import com.assessforge.proedge.core.nativeai.SherpaSpeechDetector
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.model.Lang
import id.psychotez.interview.LoudnessFinder
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Says for each window of sound how likely somebody speaks, from 0 to 1. */
interface SpeechFinder : AutoCloseable { fun push(window: FloatArray): Float }
/** Writes down a stretch of speech. Slow, and right more often than the live one. */
interface CarefulEars : AutoCloseable { val pack: String; fun write(samples: FloatArray): String }
data class Caption(val text: String, val ended: Boolean)
/** Writes along while somebody speaks. */
interface LiveEars : AutoCloseable { fun push(window: FloatArray): Caption }

/** Everything on the phone that understands speech. What is not installed is null, and the rest still works. */
interface Ears {
    suspend fun finder(): SpeechFinder
    /** The pack that [careful] would open. */
    suspend fun carefulPack(lang: Lang): String?
    suspend fun careful(lang: Lang): CarefulEars?
    suspend fun live(lang: Lang): LiveEars?
    /** Milliseconds of work for one second of speech, as measured on this phone. Null before the first time. */
    fun pace(pack: String): Int?
    fun measured(pack: String, workMs: Long, speechMs: Long)
}

@Singleton
internal class SherpaEars @Inject constructor(@ApplicationContext context: Context, private val packs: AssetPackRepository) : Ears {
    private val numbers = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private suspend fun ready(id: String): ReadyPack? = packs.readyPacks.first().firstOrNull { it.pack.id == id }

    override suspend fun finder(): SpeechFinder {
        val model = ready(DETECTOR)?.dir?.walkTopDown()?.firstOrNull { it.extension == "onnx" }
        // The gaps are judged by our own rules, so the detector answers for each window as it comes.
        val silero = model?.let { runCatching { SherpaSpeechDetector.open(it, minSilenceSec = 0.03f, minSpeechSec = 0.03f) }.getOrNull() }
        return if (silero == null) object : SpeechFinder { private val byLoudness = LoudnessFinder(); override fun push(window: FloatArray) = byLoudness.push(window); override fun close() = Unit }
        else object : SpeechFinder {
            override fun push(window: FloatArray): Float { val speaks = silero.accept(window); while (silero.next() != null) Unit; return if (speaks) 1f else 0f }
            override fun close() = silero.close()
        }
    }

    override suspend fun carefulPack(lang: Lang): String? {
        val here = (listOf(SMALL, BASE) + if (lang == Lang.EN) listOf(FAST) else emptyList()).filter { ready(it) != null }
        // The better one is only used when this phone keeps up with it.
        return here.firstOrNull { it != SMALL || (pace(SMALL) ?: 0) <= KEEPS_UP } ?: here.firstOrNull()
    }

    override suspend fun careful(lang: Lang): CarefulEars? {
        val id = carefulPack(lang) ?: return null; val dir = ready(id)?.dir ?: return null; val files = dir.walkTopDown().filter { it.isFile }.toList()
        fun file(vararg parts: String): File = files.firstOrNull { f -> parts.all { it in f.name } } ?: error("$id has no file for ${parts.joinToString()}")
        val ears = if (id == FAST) SherpaCarefulRecognizer.openMoonshine(file("preprocess"), files.first { it.name.startsWith("encode") }, files.first { it.name.startsWith("uncached_decode") }, files.first { it.name.startsWith("cached_decode") }, file("tokens"))
        else SherpaCarefulRecognizer.openWhisper(file("encoder", "int8"), file("decoder", "int8"), file("tokens"), lang.name.lowercase())
        return object : CarefulEars {
            override val pack = id
            override fun write(samples: FloatArray) = Json.parseToJsonElement(ears.transcribe(samples)).jsonObject["text"]?.jsonPrimitive?.content.orEmpty().trim()
            override fun close() = ears.close()
        }
    }

    override suspend fun live(lang: Lang): LiveEars? {
        if (lang != Lang.EN) return null // no live model for Indonesian is known
        val files = ready(LIVE)?.dir?.walkTopDown()?.filter { it.isFile }?.toList() ?: return null; fun file(part: String) = files.first { part in it.name }
        val ears = SherpaLiveRecognizer.open(file("encoder"), file("decoder"), file("joiner"), file("tokens"), endSilenceSec = 1.0f); ears.start()
        return object : LiveEars {
            override fun push(window: FloatArray): Caption { val c = ears.accept(window); if (c.ended) ears.start(); return Caption(c.text, c.ended) }
            override fun close() = ears.close()
        }
    }

    override fun pace(pack: String): Int? = numbers.getInt(pack, 0).takeIf { it > 0 }
    override fun measured(pack: String, workMs: Long, speechMs: Long) { if (speechMs >= 3_000) { val now = (workMs * 1000 / speechMs).toInt().coerceAtLeast(1); numbers.edit { putInt(pack, pace(pack)?.let { (it + now) / 2 } ?: now) } } }

    internal companion object {
        const val DETECTOR = "vad-silero"; const val LIVE = "asr-live-en"
        const val BASE = "asr-careful-whisper-base"; const val SMALL = "asr-careful-whisper"; const val FAST = "asr-careful-moonshine"
        /** One second of work for each second of speech. */
        const val KEEPS_UP = 1_000
    }
}
