package com.assessforge.proedge.core.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.imports.Books
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.CorrectionPack
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Rights
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Something the user should read once, about a file that left no trace in the database. */
data class LibraryNotice(val id: Long, val file: String, val kind: Kind, val number: Long = 0, val details: List<String> = emptyList()) {
    enum class Kind { NOT_KNOWN, NO_SPACE, UNREADABLE, CORRECTIONS_ADDED, CORRECTIONS_DAMAGED, SHEET_ADDED, SHEET_REFUSED }
}

/** Takes files from the user, queues their imports and removes them again. */
@Singleton
class LibraryRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: ContentDatabase,
    private val folders: ImportFolders,
    private val sheets: SheetImporter,
) {
    private val dao = db.imports()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> Log.e(TAG, "library job failed: ${error::class.simpleName}") })
    private val copying = Mutex()

    private val mutableRunning = MutableStateFlow<ImportProgress?>(null)
    val running: StateFlow<ImportProgress?> = mutableRunning.asStateFlow()

    private val mutableCopies = MutableStateFlow<List<String>>(emptyList())
    /** Names of files that are being copied, the first one right now. */
    val copies: StateFlow<List<String>> = mutableCopies.asStateFlow()

    private val mutableNotices = MutableStateFlow<List<LibraryNotice>>(emptyList())
    val notices: StateFlow<List<LibraryNotice>> = mutableNotices.asStateFlow()

    private val cancelled = ConcurrentHashMap.newKeySet<Long>()
    /** Typed once, kept in memory only, gone after the first try. */
    private val passwords = ConcurrentHashMap<Long, String>()

    internal fun show(progress: ImportProgress?) { mutableRunning.value = progress }
    internal fun isCancelled(jobId: Long) = jobId in cancelled
    internal fun takePassword(jobId: Long): String? = passwords.remove(jobId)
    internal suspend fun nextJob(): ImportJobEntity? = dao.nextJob()

    fun dismiss(noticeId: Long) = mutableNotices.update { all -> all.filter { it.id != noticeId } }
    private fun tell(file: String, kind: LibraryNotice.Kind, number: Long = 0, details: List<String> = emptyList()) =
        mutableNotices.update { it + LibraryNotice(System.nanoTime(), file, kind, number, details) }

    /** Copies the file into the app and decides by its first bytes what it is. */
    fun add(uri: Uri) {
        val (name, size) = nameAndSize(uri)
        mutableCopies.update { it + name }
        scope.launch {
            try {
                copying.withLock { take(uri, name, size) }
            } catch (error: IOException) {
                Log.w(TAG, "copy failed: ${error::class.simpleName}")
                tell(name, if (folders.sources.usableSpace < SPARE_BYTES) LibraryNotice.Kind.NO_SPACE else LibraryNotice.Kind.UNREADABLE)
            } catch (_: SecurityException) { // the permission for the file has ended
                tell(name, LibraryNotice.Kind.UNREADABLE)
            } finally {
                mutableCopies.update { it - name }
            }
        }
    }

    private suspend fun take(uri: Uri, name: String, size: Long?) {
        folders.sources.mkdirs()
        val need = 2 * (size ?: 0) + SPARE_BYTES
        if (folders.sources.usableSpace < need) return tell(name, LibraryNotice.Kind.NO_SPACE, need - folders.sources.usableSpace)
        val copy = File.createTempFile("new", ".part", folders.sources)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
            input.use { FileOutputStream(copy).use { output ->
                val buffer = ByteArray(1 shl 16)
                while (true) { val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n); digest.update(buffer, 0, n) }
                output.fd.sync()
            } }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val head = copy.inputStream().use { it.readNBytesCompat(HEAD_BYTES) }
            when {
                PDF_MARK in String(head, Charsets.ISO_8859_1) -> takePdf(copy, sha256, name)
                head.size > 1 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> takeSheet(copy, sha256, name)
                String(head).trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("{") && copy.length() < MOST_JSON_BYTES -> takeCorrections(copy, name)
                else -> tell(name, LibraryNotice.Kind.NOT_KNOWN)
            }
        } finally {
            copy.delete()
        }
    }

    /** A new file and the removal of unused ones must not overlap. */
    private val files = Mutex()

    private suspend fun takePdf(copy: File, sha256: String, name: String) = files.withLock {
        val target = folders.source(sha256)
        if (!target.exists() && !copy.renameTo(target)) throw IOException("cannot keep the copy")
        dao.addSource(SourceFileEntity(sha256, name, target.length(), 0, null, target.name, Rights.PRIVATE_COPYRIGHT, now()))
        val last = dao.lastJob(sha256)
        // A book stays a book. A stopped import goes on where it was.
        if (last != null && last.state !in setOf(JobState.DONE, JobState.FAILED)) resume(last.id) else queue(sha256, last?.profileId.takeIf { it == Books.PROFILE }.orEmpty())
    }

    private suspend fun queue(sha256: String, profileId: String = "") {
        dao.addJob(ImportJobEntity(0, sha256, profileId, 0, JobState.QUEUED, null, now(), null))
        start()
    }

    /** Only one import runs at a time, in a worker that goes on when the app is closed. */
    private fun start() {
        val request = OneTimeWorkRequestBuilder<ImportWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private suspend fun takeSheet(copy: File, sha256: String, name: String) {
        val result = sheets.add(copy, sha256, name)
        tell(name, if (result.refused != null) LibraryNotice.Kind.SHEET_REFUSED else LibraryNotice.Kind.SHEET_ADDED, result.added.toLong(), listOfNotNull(result.refused) + result.problems)
    }

    /** Files that the pack corrects are read again. Everything the user decided stays. */
    private suspend fun takeCorrections(copy: File, name: String) {
        val text = copy.readText()
        val pack = runCatching { ContentJson.decodeFromString(CorrectionPack.serializer(), text) }.getOrNull()?.takeIf { p -> p.corrections.isNotEmpty() && p.corrections.all { it.source.matches(PREFIX) } }
            ?: return tell(name, LibraryNotice.Kind.CORRECTIONS_DAMAGED)
        folders.corrections.mkdirs()
        folders.corrections.resolve(id.psychotez.content.imports.sha256(text).take(16) + ".json").writeText(text)
        val files = pack.corrections.map { it.source }.distinct().flatMap { db.library().sourcesStarting(it) }.filter { folders.source(it).exists() && dao.lastDone(it) != null }
        files.forEach { queue(it) }
        tell(name, LibraryNotice.Kind.CORRECTIONS_ADDED, pack.corrections.size.toLong())
    }

    // ---- what the user does with a job ----

    fun cancel(jobId: Long) {
        cancelled += jobId
        scope.launch { if (dao.job(jobId)?.state == JobState.QUEUED) dao.closeJob(jobId, JobState.CANCELLED, null, now()) }
    }

    fun resume(jobId: Long, password: String? = null) {
        cancelled -= jobId
        password?.let { passwords[jobId] = it }
        scope.launch { dao.setJobState(jobId, JobState.QUEUED); start() }
    }

    fun readAsBook(jobId: Long) {
        cancelled -= jobId
        scope.launch { dao.describeJob(jobId, Books.PROFILE, 0, null); dao.setJobState(jobId, JobState.QUEUED); start() }
    }

    /** Takes a job off the list, with its file when nothing else came from it. */
    fun forget(jobId: Long) { scope.launch { dao.dropJob(jobId); cleanUp() } }

    fun setEnabled(bankId: String, enabled: Boolean) { scope.launch { db.library().setEnabled(bankId, enabled) } }

    /** Answers that were given stay in the practice history. */
    suspend fun removeBank(bankId: String) = withContext(Dispatchers.IO) {
        dao.removeBank(bankId, now())
        cleanUp()
    }

    suspend fun removeBook(sha256: String) = withContext(Dispatchers.IO) {
        db.withWriteTransaction { db.references().dropBook(sha256); dao.lastJob(sha256)?.let { dao.dropJob(it.id) } }
        cleanUp()
    }

    /** Deletes files and pictures that nothing needs any more. Also runs once when the app starts. */
    suspend fun cleanUp() = withContext(Dispatchers.IO) { files.withLock { tidy() } }

    private suspend fun tidy() {
        val assets = dao.orphanAssets()
        for (part in assets.chunked(500)) dao.dropAssets(part.map { it.sha256 })
        assets.mapNotNull { it.filePath }.forEach { folders.pictures.resolve(it).delete() }
        db.library().dropUnusedSources()
        val known = db.library().sources().mapTo(HashSet()) { "${it.sha256}.pdf" }
        val old = System.currentTimeMillis() - OLD_MILLIS
        folders.sources.listFiles().orEmpty().filter { (it.extension == "pdf" && it.name !in known) || (it.extension == "part" && it.lastModified() < old) }.forEach { it.delete() }
        if (assets.isNotEmpty()) db.useWriterConnection { it.executeSQL("VACUUM") }
    }

    private fun nameAndSize(uri: Uri): Pair<String, Long?> = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null else cursor.getString(0).orEmpty() to if (cursor.isNull(1)) null else cursor.getLong(1)
        }
    }.getOrNull() ?: (uri.lastPathSegment.orEmpty().substringAfterLast('/') to null)

    private fun now() = System.currentTimeMillis()

    companion object {
        private const val TAG = "Library"
        internal const val WORK = "content-import"
        private const val PDF_MARK = "%PDF-"
        private const val HEAD_BYTES = 1024
        private const val MOST_JSON_BYTES = 2_000_000L
        private const val SPARE_BYTES = 100_000_000L
        private const val OLD_MILLIS = 3_600_000L
        private val PREFIX = Regex("[0-9a-f]{16}")
    }
}

/** InputStream.readNBytes is missing on Android 11 and 12. */
internal fun java.io.InputStream.readNBytesCompat(count: Int): ByteArray {
    val bytes = ByteArray(count); var size = 0
    while (size < count) { val n = read(bytes, size, count - size); if (n < 0) break; size += n }
    return bytes.copyOf(size)
}
