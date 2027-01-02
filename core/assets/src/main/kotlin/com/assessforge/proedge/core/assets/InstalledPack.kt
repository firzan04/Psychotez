package com.assessforge.proedge.core.assets

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

@Serializable
data class InstalledFile(val path: String, val bytes: Long, val sha256: String)

/**
 * Written into the folder of a pack just before the folder gets its final name. A folder without this file is an
 * unfinished job, whatever else is in it.
 */
@Serializable
data class InstalledPack(val packId: String, val version: String, val sha256: String, val installedAt: Long, val files: List<InstalledFile>) {
    /** Files that are gone or changed. [deep] reads every byte again, otherwise only the sizes are compared. */
    fun damagedFiles(dir: File, deep: Boolean, checkpoint: () -> Unit = {}): List<String> = files.filter { entry ->
        checkpoint()
        val file = File(dir, entry.path)
        !file.isFile || file.length() != entry.bytes ||
            (deep && !file.sha256 { checkpoint() }.equals(entry.sha256, ignoreCase = true))
    }.map { it.path }

    internal fun write(dir: File) = writeSynced(File(dir, FILE_NAME), packJson.encodeToString(serializer(), this))

    companion object {
        const val FILE_NAME = ".installed.json"

        fun read(dir: File): InstalledPack? = readJson(File(dir, FILE_NAME), serializer())
    }
}

internal fun <T> readJson(file: File, serializer: kotlinx.serialization.KSerializer<T>): T? = try {
    if (file.isFile) packJson.decodeFromString(serializer, file.readText()) else null
} catch (_: IOException) {
    null
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

/** Returns only when the bytes are on the storage chip, so that a sudden power loss cannot leave a half file. */
internal fun writeSynced(file: File, text: String) = FileOutputStream(file).use {
    it.write(text.encodeToByteArray())
    it.fd.sync()
}

internal const val BUFFER_BYTES = 64 * 1024

internal fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }

/** [onBytes] gets the number of bytes read so far. */
internal fun File.sha256(onBytes: (Long) -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER_BYTES)
    var total = 0L
    inputStream().use { input ->
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            total += count
            onBytes(total)
        }
    }
    return digest.hex()
}
