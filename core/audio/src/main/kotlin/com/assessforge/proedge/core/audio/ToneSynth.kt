package com.assessforge.proedge.core.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

enum class SoundEffect { CLICK, COUNTDOWN, COUNTDOWN_END, BUZZER, GO, NO_GO, CHIME, METRONOME, METRONOME_ACCENT }

/** Layer 4: every short sound is calculated, so no file can be missing. */
object ToneSynth {
    private enum class Wave { SINE, TRIANGLE }

    /** @property decay how fast the note fades, per second. 0 keeps it level. */
    private class Note(val startMs: Int, val lengthMs: Int, val hz: Double, val level: Double, val wave: Wave = Wave.SINE, val decay: Double = 0.0)

    private val notes: Map<SoundEffect, List<Note>> = mapOf(
        SoundEffect.CLICK to listOf(Note(0, 18, 1_800.0, 0.5, decay = 220.0)),
        SoundEffect.COUNTDOWN to listOf(Note(0, 110, 880.0, 0.5)),
        SoundEffect.COUNTDOWN_END to listOf(Note(0, 420, 1_320.0, 0.55, decay = 4.0)),
        SoundEffect.BUZZER to listOf(Note(0, 320, 155.0, 0.45, Wave.TRIANGLE), Note(0, 320, 163.0, 0.35, Wave.TRIANGLE)),
        SoundEffect.GO to listOf(Note(0, 130, 1_046.5, 0.5)),
        SoundEffect.NO_GO to listOf(Note(0, 130, 330.0, 0.6, Wave.TRIANGLE)),
        SoundEffect.CHIME to listOf(
            Note(0, 600, 659.3, 0.3, decay = 6.0), Note(110, 600, 830.6, 0.3, decay = 6.0), Note(220, 900, 987.8, 0.35, decay = 4.5),
        ),
        SoundEffect.METRONOME to listOf(Note(0, 30, 1_000.0, 0.5, decay = 110.0)),
        SoundEffect.METRONOME_ACCENT to listOf(Note(0, 35, 1_500.0, 0.65, decay = 100.0)),
    )

    /** Samples between -1 and 1, one channel. */
    fun render(effect: SoundEffect, sampleRate: Int): FloatArray {
        require(sampleRate in 8_000..192_000)
        val parts = notes.getValue(effect)
        val out = FloatArray(parts.maxOf { it.startMs + it.lengthMs } * sampleRate / 1000)
        for (note in parts) {
            val start = note.startMs * sampleRate / 1000
            val count = min(note.lengthMs * sampleRate / 1000, out.size - start)
            // A sudden start or end is heard as a crack. 3 ms are enough to avoid it.
            val fade = min(sampleRate * 3 / 1000, count / 3).coerceAtLeast(1)
            for (i in 0 until count) {
                val phase = sin(2 * PI * note.hz * i / sampleRate)
                val wave = if (note.wave == Wave.SINE) phase else asin(phase) * 2 / PI
                val edge = min(1.0, min(i, count - 1 - i).toDouble() / fade)
                out[start + i] += (wave * note.level * edge * exp(-note.decay * i / sampleRate)).toFloat()
            }
        }
        return out
    }
}

/** Why samples are unusable, or null. A broken voice model can return nothing, silence or NaN without an error. */
internal fun problemIn(samples: FloatArray): String? = when {
    samples.isEmpty() -> "no sound came out"
    samples.any { !it.isFinite() } -> "the sound is damaged"
    samples.none { abs(it) > 0.005f } -> "the sound is silent"
    else -> null
}

/** 16-bit mono WAV, which every Android player can read. */
internal fun writeWav(file: File, samples: FloatArray, sampleRate: Int) {
    val bytes = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    bytes.put("RIFF".encodeToByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".encodeToByteArray())
    bytes.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
    bytes.put("data".encodeToByteArray()).putInt(samples.size * 2)
    samples.forEach { bytes.putShort((it.coerceIn(-1f, 1f) * 32_767).toInt().toShort()) }
    file.writeBytes(bytes.array())
}
