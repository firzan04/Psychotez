package com.assessforge.proedge.core.assets

import java.nio.file.FileSystems
import java.nio.file.Paths
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class PackCategory { LLM, ASR, TTS, VIDEO, REF_INDEX }

@Serializable
enum class PackFormat { ZIP, TAR_BZ2, SINGLE_FILE }

/** One downloadable file and what must be true before the app uses it. */
@Serializable
data class AssetPack(
    val id: String,
    val name: String,
    val category: PackCategory,
    val version: String,
    val url: String,
    val sha256: String,
    /** Exact size of the download, or 0 when it is not known. */
    val bytes: Long,
    val format: PackFormat,
    /** Size of the files that stay after unpacking, or 0 when it is not known. */
    val unpackedBytes: Long = 0,
    val license: String,
    val fileName: String = url.substringAfterLast('/'),
    /** For a voice or a recogniser: the language, such as id-ID. */
    val locale: String? = null,
    /** For a voice pack with several speakers: which one speaks which accent. */
    val speakers: Map<String, Int> = emptyMap(),
    /** Part of the set the app suggests for a phone like the POCO M4 Pro. */
    val recommended: Boolean = false,
    /** Memory below which the app advises against this pack. */
    val minRamGb: Int = 0,
    /** Glob patterns. Each one must match a file, otherwise the pack is rejected. */
    val needs: List<String> = emptyList(),
    /** Glob patterns for files that are not worth the storage, such as sample recordings. */
    val skip: List<String> = emptyList(),
) {
    init {
        require(ID.matches(id)) { "bad pack id: $id" }
        require(ID.matches(version)) { "bad version of $id: $version" }
        require(SHA256.matches(sha256)) { "bad SHA-256 of $id" }
        require(isPlainFileName(fileName)) { "bad file name of $id" }
        require(bytes >= 0) { "bad size of $id" }
    }

    companion object {
        /** Also keeps ids and versions safe as folder names. */
        private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
        private val SHA256 = Regex("[0-9A-Fa-f]{64}")

        fun isPlainFileName(name: String): Boolean =
            name.isNotBlank() && name.length <= 200 && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.code < 32 }
    }
}

/**
 * The list of packs. It ships inside the APK, so the APK signature protects the addresses and the hashes in it.
 */
@Serializable
data class AssetCatalog(val packs: List<AssetPack>) {
    init {
        require(packs.distinctBy { it.id }.size == packs.size) { "two packs share an id" }
    }

    operator fun get(id: String): AssetPack? = packs.find { it.id == id }

    fun bySha256(sha256: String): AssetPack? = packs.find { it.sha256.equals(sha256, ignoreCase = true) }

    companion object {
        const val FILE_NAME = "asset_packs.json"
        fun parse(json: String): AssetCatalog = packJson.decodeFromString(serializer(), json)
    }
}

internal val packJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** A pattern without a slash is compared with the file name, any other with the whole path inside the pack. */
internal class PathPattern(pattern: String) {
    private val wholePath = '/' in pattern
    private val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")

    fun matches(path: String): Boolean = matcher.matches(Paths.get(if (wholePath) path else path.substringAfterLast('/')))
}
