package com.assessforge.proedge.core.audio

import com.assessforge.proedge.core.nativeai.VoiceFiles
import java.io.File

/** A voice pack without a file it needs. The message names the file, so that the audio check can show it. */
class VoiceFileMissing(message: String) : Exception(message)

/** Finds the files of a voice wherever they are in the pack. File names change between versions, their roles do not. */
object VoiceLayout {
    fun find(dir: File, locale: String): VoiceFiles {
        val files = dir.walkTopDown().maxDepth(6).filter { it.isFile }.toList()
        val models = files.filter { it.extension == "onnx" && "vocoder" !in it.name && "vocos" !in it.name }
        // A pack may hold a full and an int8 model. The int8 one is about twice as fast on the Helio G96.
        val model = models.minByOrNull { if ("int8" in it.name) 0 else 1 } ?: throw VoiceFileMissing("missing model file: *.onnx")
        val tokens = files.find { it.name == "tokens.txt" } ?: throw VoiceFileMissing("missing model file: tokens.txt")
        val voices = files.find { it.name == "voices.bin" }
        val espeakData = files.find { it.name == "phontab" }?.parentFile
            ?: dir.walkTopDown().maxDepth(6).find { it.isDirectory && it.name == "espeak-ng-data" }
        val lexicons = files.filter { it.name.startsWith("lexicon") && it.extension == "txt" }
        val region = if (locale.equals("en-GB", ignoreCase = true)) "gb-en" else "us-en"
        val lexicon = lexicons.filter { region in it.name }.ifEmpty { lexicons.filter { it.name == "lexicon.txt" } }
        if (espeakData == null && lexicon.isEmpty()) throw VoiceFileMissing("missing model file: espeak-ng-data/phontab")
        return VoiceFiles(
            kind = if (voices != null) VoiceFiles.Kind.KOKORO else VoiceFiles.Kind.VITS,
            model = model, tokens = tokens, espeakData = espeakData, voices = voices, lexicons = lexicon,
        )
    }
}

enum class VoiceLayer { NEURAL, SYSTEM, TONE }

/** @property voiceId pack id of a neural voice, null for the other layers */
data class VoiceChoice(val layer: VoiceLayer, val locale: String?, val voiceId: String? = null)

/** A neural voice that is installed. One pack can speak several accents. */
data class NeuralVoice(val voiceId: String, val locales: List<String>)

/**
 * All ways to say something, best first. The right accent counts more than the better voice: a British listening
 * task read by an American neural voice trains the wrong ear. The last entry is a tone, so that the list is never
 * empty and the user hears that something is wrong.
 */
fun voiceChain(wanted: String, neural: List<NeuralVoice>, system: Collection<String>, preferSystem: Boolean = false): List<VoiceChoice> {
    fun language(tag: String) = tag.substringBefore('-').lowercase()
    fun neuralWhere(test: (String) -> Boolean) = neural.mapNotNull { voice ->
        voice.locales.find(test)?.let { VoiceChoice(VoiceLayer.NEURAL, it, voice.voiceId) }
    }
    fun systemWhere(test: (String) -> Boolean) = system.filter(test).map { VoiceChoice(VoiceLayer.SYSTEM, it) }
    val exact = { tag: String -> tag.equals(wanted, ignoreCase = true) }
    val related = { tag: String -> !exact(tag) && language(tag) == language(wanted) }
    val order = if (preferSystem) {
        listOf(systemWhere(exact), systemWhere(related), neuralWhere(exact), neuralWhere(related))
    } else {
        listOf(neuralWhere(exact), systemWhere(exact), neuralWhere(related), systemWhere(related))
    }
    return (order.flatten() + VoiceChoice(VoiceLayer.TONE, null)).distinct()
}
