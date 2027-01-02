package com.assessforge.proedge.core.audio

import com.assessforge.proedge.core.nativeai.VoiceFiles
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioLogicTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `every effect is audible, clean and free of cracks at every usual rate`() {
        for (effect in SoundEffect.entries) for (rate in listOf(22_050, 24_000, 44_100, 48_000)) {
            val samples = ToneSynth.render(effect, rate)
            assertNull("$effect", problemIn(samples))
            assertTrue("$effect is too loud", samples.all { abs(it) <= 1f })
            assertTrue("$effect starts or ends with a crack", abs(samples.first()) < 0.01 && abs(samples.last()) < 0.01)
            assertTrue("$effect is longer than 1.2 s", samples.size <= rate * 1.2)
        }
    }

    @Test fun `the pitch does not depend on the sample rate`() {
        fun crossings(rate: Int) = ToneSynth.render(SoundEffect.GO, rate).toList().zipWithNext().count { (a, b) -> a < 0 && b >= 0 }
        assertEquals(crossings(22_050).toDouble(), crossings(48_000).toDouble(), 1.0)
    }

    @Test fun `silence and damaged samples are found`() {
        assertEquals("no sound came out", problemIn(FloatArray(0)))
        assertEquals("the sound is silent", problemIn(FloatArray(1000) { 0.0001f }))
        assertEquals("the sound is damaged", problemIn(floatArrayOf(0.5f, Float.NaN)))
    }

    @Test fun `writes a valid wav header`() {
        val file = folder.newFile("a.wav")
        writeWav(file, FloatArray(100) { 1f }, 22_050)
        val bytes = file.readBytes()
        assertEquals(244, bytes.size)
        assertEquals("RIFF", bytes.decodeToString(0, 4))
        assertEquals("WAVEfmt ", bytes.decodeToString(8, 16))
        assertEquals(32_767, (bytes[44].toInt() and 255) or (bytes[45].toInt() shl 8))
    }

    private fun files(vararg names: String): File = folder.newFolder().also { dir ->
        names.forEach { File(dir, it).apply { parentFile!!.mkdirs() }.writeText("x") }
    }

    @Test fun `finds the files of a Piper voice under any name`() {
        val dir = files("vits-x/any-name.onnx", "vits-x/any-name.onnx.json", "vits-x/tokens.txt", "vits-x/espeak-ng-data/phontab")
        val voice = VoiceLayout.find(dir, "id-ID")
        assertEquals(VoiceFiles.Kind.VITS, voice.kind)
        assertEquals("any-name.onnx", voice.model.name)
        assertEquals("espeak-ng-data", voice.espeakData!!.name)
    }

    @Test fun `a Kokoro voice gets the word list of its accent`() {
        val dir = files("k/model.onnx", "k/model.int8.onnx", "k/tokens.txt", "k/voices.bin", "k/lexicon-us-en.txt", "k/lexicon-gb-en.txt", "k/lexicon-zh.txt", "k/espeak-ng-data/phontab")
        val british = VoiceLayout.find(dir, "en-GB")
        assertEquals(VoiceFiles.Kind.KOKORO, british.kind)
        assertEquals("model.int8.onnx", british.model.name)
        assertEquals(listOf("lexicon-gb-en.txt"), british.lexicons.map { it.name })
        assertEquals(listOf("lexicon-us-en.txt"), VoiceLayout.find(dir, "en-US").lexicons.map { it.name })
    }

    @Test fun `names the file that is missing`() {
        fun error(vararg names: String) = runCatching { VoiceLayout.find(files(*names), "id-ID") }.exceptionOrNull()?.message
        assertEquals("missing model file: *.onnx", error("v/tokens.txt"))
        assertEquals("missing model file: tokens.txt", error("v/a.onnx"))
        assertEquals("missing model file: espeak-ng-data/phontab", error("v/a.onnx", "v/tokens.txt"))
    }

    private val id = NeuralVoice("id", listOf("id-ID"))
    private val us = NeuralVoice("us", listOf("en-US"))
    private fun layers(chain: List<VoiceChoice>) = chain.map { "${it.layer}:${it.voiceId ?: it.locale}" }

    @Test fun `prefers the neural voice, then the right accent`() {
        assertEquals(listOf("NEURAL:id", "SYSTEM:id-ID", "TONE:null"), layers(voiceChain("id-ID", listOf(id, us), listOf("id-ID", "en-US"))))
        assertEquals(listOf("SYSTEM:en-GB", "NEURAL:us", "SYSTEM:en-US", "TONE:null"), layers(voiceChain("en-GB", listOf(id, us), listOf("en-US", "en-GB"))))
    }

    @Test fun `without any voice a tone is left`() = assertEquals(listOf("TONE:null"), layers(voiceChain("id-ID", emptyList(), emptyList())))

    @Test fun `the user can switch to the system voice`() =
        assertEquals("SYSTEM:id-ID", layers(voiceChain("id-ID", listOf(id), listOf("id-ID"), preferSystem = true)).first())

    @Test fun `another language is never used`() = assertTrue(voiceChain("id-ID", listOf(us), listOf("en-US")).all { it.layer == VoiceLayer.TONE })
}
