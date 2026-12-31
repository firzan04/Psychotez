package com.assessforge.proedge.core.assets

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable

/**
 * The last look before a pack is accepted: is every file there, and is it the kind of file its name says?
 *
 * @param canPlay asks Android whether it can open a sound or video file
 */
class PackManifestVerifier(private val canPlay: (File) -> Boolean = { true }) {
    @Serializable
    private data class FileList(val files: List<Entry>) {
        @Serializable
        data class Entry(val path: String, val bytes: Long? = null, val sha256: String? = null)
    }

    /** Returns null when all is well, otherwise the first problem. */
    fun findProblem(pack: AssetPack, dir: File, files: List<InstalledFile>, onProgress: (Double) -> Unit = {}): String? {
        for (pattern in pack.needs) {
            val matcher = PathPattern(pattern)
            if (files.none { matcher.matches(it.path) }) return "no file matches $pattern"
        }
        files.find { it.path == FILES_JSON || (it.path.endsWith("/$FILES_JSON") && it.path.count { c -> c == '/' } == 1) }
            ?.let { listed -> checkFileList(dir, listed.path, files)?.let { return it } }
        files.forEachIndexed { index, entry ->
            headerProblem(File(dir, entry.path))?.let { return "${entry.path}: $it" }
            onProgress((index + 1.0) / files.size)
        }
        return null
    }

    private fun checkFileList(dir: File, listPath: String, files: List<InstalledFile>): String? {
        val list = readJson(File(dir, listPath), FileList.serializer()) ?: return "$FILES_JSON cannot be read"
        val base = listPath.removeSuffix(FILES_JSON)
        val byPath = files.associateBy { it.path }
        for (wanted in list.files) {
            val found = byPath[base + wanted.path.removePrefix("./")] ?: return "${wanted.path} is missing"
            if (found.bytes == 0L) return "${wanted.path} is empty"
            if (wanted.bytes != null && wanted.bytes != found.bytes) return "${wanted.path} has the wrong size"
            if (wanted.sha256 != null && !wanted.sha256.equals(found.sha256, ignoreCase = true)) return "${wanted.path} has the wrong SHA-256"
        }
        return null
    }

    fun headerProblem(file: File): String? = try {
        when (file.extension.lowercase()) {
            "gguf" -> if (isGguf(file)) null else "not a GGUF model"
            "onnx" -> if (isOnnx(file)) null else "not an ONNX model"
            in PLAYABLE -> if (file.length() > 0 && canPlay(file)) null else "Android cannot play this file"
            else -> null
        }
    } catch (_: EOFException) {
        "the file is too short"
    } catch (error: IOException) {
        "cannot be read (${error.message})"
    }

    companion object {
        private const val FILES_JSON = "files.json"
        private val PLAYABLE = setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "opus", "m4a", "flac")

        /** The letters "GGUF", then the format version. */
        fun isGguf(file: File): Boolean = DataInputStream(file.inputStream()).use { input ->
            input.readInt() == 0x47475546 && Integer.reverseBytes(input.readInt()) in 1..99
        }

        /** ONNX has no magic number. A valid file starts with one of the known fields of a ModelProto. */
        fun isOnnx(file: File): Boolean = DataInputStream(file.inputStream()).use { input ->
            val tag = input.readUnsignedByte()
            when (tag shr 3) {
                1, 5 -> tag and 7 == 0 // ir_version, model_version
                2, 3, 4, 6, 7, 8, 14 -> tag and 7 == 2 // names, graph, operator sets, metadata
                else -> false
            } && file.length() > 64
        }
    }
}
