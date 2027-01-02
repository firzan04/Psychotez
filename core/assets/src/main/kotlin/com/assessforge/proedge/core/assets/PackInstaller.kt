package com.assessforge.proedge.core.assets

import com.assessforge.proedge.core.database.PackState
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** @property totalBytes null when the size is unknown; the bar then moves without a percent */
data class PackProgress(
    val state: PackState,
    val percent: Int,
    val receivedBytes: Long = 0,
    val totalBytes: Long? = null,
    val bytesPerSecond: Long = 0,
)

sealed interface InstallResult {
    data class Ready(val dir: File, val installed: InstalledPack) : InstallResult

    /** @property detail technical, for the diagnostics. The screen has its own words for each [state]. */
    data class Failed(val state: PackState, val detail: String, val missingBytes: Long = 0) : InstallResult
}

/** What the storage says about a pack, whatever the database says. */
sealed interface PackOnDisk {
    data class Ready(val dir: File, val installed: InstalledPack) : PackOnDisk
    data class Damaged(val dir: File, val files: List<String>) : PackOnDisk

    /** Not installed. [partBytes] have already been downloaded. */
    data class Absent(val partBytes: Long) : PackOnDisk
}

/**
 * Brings a pack from the internet or from a file to "ready", in steps that can each be repeated.
 *
 * Every step leaves its result on the storage, and the next start looks there first. A finished .part is not
 * downloaded again, and a finished folder only needs its final name. So a job that Android killed at 99% ends
 * within a second at the next try. This class knows nothing about Android and is tested on a desktop.
 */
class PackInstaller(
    client: OkHttpClient,
    private val verifier: PackManifestVerifier,
    private val extractor: SafeZipExtractor = SafeZipExtractor(),
    private val freeBytes: (File) -> Long = File::getUsableSpace,
    private val now: () -> Long = System::currentTimeMillis,
    backoffMillis: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 16_000),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val downloader = PackDownloader(client, io, backoffMillis)
    private val locks = ConcurrentHashMap<String, Mutex>()

    private class Failure(val result: InstallResult.Failed) : Exception(result.detail)

    /** The folder and files that belong to one pack below [root]. */
    private class Places(val root: File, pack: AssetPack) {
        val part = File(root, "${pack.id}$PART")
        val info = File(root, "${pack.id}$PART_INFO")
        val staging = File(root, "${pack.id}$STAGING")
        val replaced = File(root, "${pack.id}$REPLACED")
        val packDir = File(root, pack.id)
        val final = File(packDir, pack.version)
    }

    /**
     * Installs [pack] below [root] and reports every step. Cancelling the coroutine keeps the .part for later.
     *
     * @param clean forget what was downloaded or installed before
     */
    suspend fun install(pack: AssetPack, root: File, clean: Boolean = false, onProgress: (PackProgress) -> Unit = {}): InstallResult =
        locked(pack) {
            val places = Places(root, pack)
            try {
                if (!root.isDirectory && !root.mkdirs()) fail(PackState.FAILED_DISK_SPACE, "cannot create the folder for packs")
                if (clean) discard(places, alsoInstalled = true)
                (recover(pack, places) as? PackOnDisk.Ready)?.let { return@locked InstallResult.Ready(it.dir, it.installed) }
                checkSpace(pack, places)
                download(pack, places, onProgress)
                verify(pack, places, onProgress)
                val files = unpack(pack, places, onProgress)
                validate(pack, places, files, onProgress)
                commit(pack, places, files, onProgress)
            } catch (failure: Failure) {
                failure.result
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (error.isDiskFull()) diskFull(pack, places) else InstallResult.Failed(PackState.FAILED_CORRUPT_ARCHIVE, "storage: ${error.message}")
            }
        }

    /** Looks at the storage and finishes a step that was interrupted. [deep] reads every byte of an installed pack. */
    suspend fun inspect(pack: AssetPack, root: File, deep: Boolean = false): PackOnDisk = locked(pack) {
        recover(pack, Places(root, pack), deep)
    }

    /** Hands over a file that did not come from the internet. [install] then checks it like any download. */
    suspend fun adoptFile(pack: AssetPack, root: File, file: File) = locked(pack) {
        val places = Places(root, pack)
        discard(places, alsoInstalled = false)
        writeSynced(places.info, packJson.encodeToString(PartInfo.serializer(), PartInfo(pack.url, pack.sha256)))
        Files.move(file.toPath(), places.part.toPath(), ATOMIC_MOVE)
    }

    /** Deletes what is there of [pack], for "Cancel" and "Delete". */
    suspend fun delete(pack: AssetPack, root: File, alsoInstalled: Boolean) = locked(pack) { discard(Places(root, pack), alsoInstalled) }

    /**
     * Removes left-overs of packs that nobody knows any more. Returns the number of bytes freed.
     *
     * @param isKnown asked for every file at the moment of deleting it, because a pack can be added while this runs
     */
    suspend fun removeOrphans(root: File, isKnown: suspend (String) -> Boolean): Long = withContext(io) {
        var freed = 0L
        for (file in root.listFiles().orEmpty()) {
            val id = listOf(PART_INFO, PART, STAGING, REPLACED).firstOrNull { file.name.endsWith(it) }?.let(file.name::removeSuffix)
            if (id == null || isKnown(id)) continue
            val bytes = file.walk().filter { it.isFile }.sumOf { it.length() }
            if (file.deleteRecursively()) freed += bytes
        }
        freed
    }

    private suspend fun <T> locked(pack: AssetPack, block: suspend () -> T): T =
        locks.getOrPut(pack.id) { Mutex() }.withLock { withContext(io) { block() } }

    private suspend fun recover(pack: AssetPack, places: Places, deep: Boolean = false): PackOnDisk {
        val context = currentCoroutineContext()
        // Killed between the last check and the rename: the staging folder is complete, it only needs its name.
        InstalledPack.read(places.staging)?.takeIf { it.belongsTo(pack) && it.damagedFiles(places.staging, deep = false).isEmpty() }
            ?.let { putInPlace(places) }
        // Killed one step earlier: a single file has already moved out of its .part. Take it back.
        if (pack.format == PackFormat.SINGLE_FILE && !places.part.exists()) {
            File(places.staging, pack.fileName).takeIf { it.isFile }?.let { Files.move(it.toPath(), places.part.toPath(), ATOMIC_MOVE) }
        }
        val installed = InstalledPack.read(places.final)?.takeIf { it.belongsTo(pack) }
            ?: return PackOnDisk.Absent(if (readJson(places.info, PartInfo.serializer()) != null) places.part.length() else 0)
        val damaged = installed.damagedFiles(places.final, deep) { context.ensureActive() }
        if (damaged.isNotEmpty()) return PackOnDisk.Damaged(places.final, damaged)
        discard(places, alsoInstalled = false)
        return PackOnDisk.Ready(places.final, installed)
    }

    private fun InstalledPack.belongsTo(pack: AssetPack) = packId == pack.id && version == pack.version && sha256.equals(pack.sha256, ignoreCase = true)

    private fun checkSpace(pack: AssetPack, places: Places) {
        val missing = missingBytes(pack, places)
        if (missing > 0) fail(PackState.FAILED_DISK_SPACE, "$missing bytes too few on the storage", missing)
    }

    /** While an archive is unpacked, it and its content both need room. A single file is only renamed. */
    private fun missingBytes(pack: AssetPack, places: Places): Long {
        val needed = when {
            pack.format == PackFormat.SINGLE_FILE -> pack.bytes + SPARE
            pack.unpackedBytes > 0 -> pack.bytes + pack.unpackedBytes + SPARE
            else -> (pack.bytes * 2.3).toLong() // a guess for packs that do not say more
        }
        return needed - places.part.length() - freeBytes(places.root)
    }

    private fun diskFull(pack: AssetPack, places: Places): InstallResult.Failed {
        places.staging.deleteRecursively()
        return InstallResult.Failed(PackState.FAILED_DISK_SPACE, "the storage is full", missingBytes(pack, places).coerceAtLeast(SPARE))
    }

    private suspend fun download(pack: AssetPack, places: Places, onProgress: (PackProgress) -> Unit) = try {
        downloader.fetch(pack, places.part, places.info) { step ->
            val done = step.total?.takeIf { it > 0 }?.let { step.received.toDouble() / it } ?: 0.0
            onProgress(
                PackProgress(
                    if (step.connecting) PackState.CONNECTING else PackState.DOWNLOADING_BYTES,
                    PackState.DOWNLOADING_BYTES.percent(done), step.received, step.total, step.bytesPerSecond,
                ),
            )
        }
    } catch (error: PermanentDownloadException) {
        if (error.wrongFile) discard(places, alsoInstalled = false)
        fail(if (error.wrongFile) PackState.FAILED_CHECKSUM else PackState.FAILED_NETWORK, error.message.orEmpty())
    } catch (error: IOException) {
        currentCoroutineContext().ensureActive()
        if (error.isDiskFull()) throw error
        fail(PackState.FAILED_NETWORK, "${error::class.simpleName}: ${error.message}")
    }

    private suspend fun verify(pack: AssetPack, places: Places, onProgress: (PackProgress) -> Unit) {
        val size = places.part.length()
        val report = reporter(PackState.VERIFYING_SHA256, size, onProgress)
        report(0.0)
        val actual = places.part.sha256 { report(it.toDouble() / size.coerceAtLeast(1)) }
        if (!actual.equals(pack.sha256, ignoreCase = true)) {
            discard(places, alsoInstalled = false)
            fail(PackState.FAILED_CHECKSUM, "SHA-256 is $actual, expected ${pack.sha256.lowercase()}")
        }
    }

    private suspend fun unpack(pack: AssetPack, places: Places, onProgress: (PackProgress) -> Unit): List<InstalledFile> {
        val size = places.part.length()
        val report = reporter(PackState.EXTRACTING_ARCHIVE, size, onProgress)
        report(0.0)
        places.staging.deleteRecursively()
        if (!places.staging.mkdirs()) throw IOException("cannot create ${places.staging.name}")
        if (pack.format == PackFormat.SINGLE_FILE) return listOf(InstalledFile(pack.fileName, size, pack.sha256.lowercase()))
        val limit = maxOf(size * 30, 200_000_000)
        return try {
            extractor.extract(places.part, pack.format, places.staging, limit, pack.skip) { report(it) }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            if (error.isDiskFull()) throw error
            reject(places, error.message ?: "damaged archive")
        } catch (error: IllegalArgumentException) { // some libraries report damaged data this way
            reject(places, error.message ?: "damaged archive")
        }
    }

    private suspend fun validate(pack: AssetPack, places: Places, files: List<InstalledFile>, onProgress: (PackProgress) -> Unit) {
        val report = reporter(PackState.VALIDATING_MANIFEST_AND_MODELS, places.part.length(), onProgress)
        report(0.0)
        val problem = if (pack.format == PackFormat.SINGLE_FILE) {
            // Moved now, so that the check sees the real file name. The .part no longer exists after this line.
            Files.move(places.part.toPath(), File(places.staging, pack.fileName).toPath(), ATOMIC_MOVE)
            verifier.findProblem(pack, places.staging, files, report)
        } else {
            verifier.findProblem(pack, places.staging, files, report)
        }
        if (problem != null) reject(places, problem)
    }

    private fun commit(pack: AssetPack, places: Places, files: List<InstalledFile>, onProgress: (PackProgress) -> Unit): InstallResult {
        val size = files.sumOf { it.bytes }
        onProgress(PackProgress(PackState.COMMITTING_ATOMIC_RENAME, 99, size, size))
        val installed = InstalledPack(pack.id, pack.version, pack.sha256.lowercase(), now(), files)
        installed.write(places.staging)
        putInPlace(places)
        discard(places, alsoInstalled = false)
        // Older versions of the same pack.
        places.packDir.listFiles().orEmpty().filter { it != places.final }.forEach { it.deleteRecursively() }
        onProgress(PackProgress(PackState.COMPLETED, 100, size, size))
        return InstallResult.Ready(places.final, installed)
    }

    private fun putInPlace(places: Places) {
        places.packDir.mkdirs()
        if (places.final.exists()) {
            places.replaced.deleteRecursively()
            Files.move(places.final.toPath(), places.replaced.toPath(), ATOMIC_MOVE)
        }
        Files.move(places.staging.toPath(), places.final.toPath(), ATOMIC_MOVE)
        places.replaced.deleteRecursively()
    }

    private fun discard(places: Places, alsoInstalled: Boolean) {
        places.part.delete()
        places.info.delete()
        places.staging.deleteRecursively()
        places.replaced.deleteRecursively()
        if (alsoInstalled) places.packDir.deleteRecursively()
    }

    private suspend fun reporter(state: PackState, bytes: Long, onProgress: (PackProgress) -> Unit): (Double) -> Unit {
        val context: CoroutineContext = currentCoroutineContext()
        return { done ->
            context.ensureActive()
            onProgress(PackProgress(state, state.percent(done), bytes, bytes))
        }
    }

    private fun reject(places: Places, detail: String): Nothing {
        discard(places, alsoInstalled = false)
        fail(PackState.FAILED_CORRUPT_ARCHIVE, detail)
    }

    private fun fail(state: PackState, detail: String, missingBytes: Long = 0): Nothing =
        throw Failure(InstallResult.Failed(state, detail, missingBytes))

    private companion object {
        const val PART = ".part"
        const val PART_INFO = ".part.json"
        const val STAGING = "_tmp"
        const val REPLACED = "_old"

        /** Left free, because Android itself misbehaves on a completely full phone. */
        const val SPARE = 50_000_000L
    }
}
