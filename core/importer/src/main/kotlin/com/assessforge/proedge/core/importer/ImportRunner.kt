package com.assessforge.proedge.core.importer

import com.assessforge.proedge.core.nativeai.PdfOpenException
import com.assessforge.proedge.core.nativeai.PdfReader
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportIssueEntity
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.ImportPageEntity
import id.psychotez.content.db.ReferencePageEntity
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.Books
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.FileKinds
import id.psychotez.content.imports.IssueCode
import id.psychotez.content.imports.LayoutChanged
import id.psychotez.content.imports.PdfPage
import id.psychotez.content.imports.buildLines
import id.psychotez.content.imports.severity
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.CorrectionPack
import id.psychotez.content.model.JobState
import id.psychotez.content.model.PageMethod
import id.psychotez.content.model.PageState
import id.psychotez.personality.ScoringData
import id.psychotez.personality.bookKeys
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Why an import stopped. The names stand in the database. */
enum class ImportFailure {
    NOT_A_PDF, PASSWORD, NO_SPACE, PRIVATE_FILE, COACHING_FILE, UNKNOWN_LAYOUT, LAYOUT_CHANGED, OCR_SOURCE_TOO_POOR, PAGES_HANG, FILE_GONE, UNEXPECTED;

    companion object {
        /** A stored code may carry numbers behind a colon. */
        fun of(code: String?): ImportFailure? = entries.find { it.name == code?.substringBefore(':') }
    }
}

enum class ImportStep { OPENING, READING, SAVING }
data class ImportProgress(val jobId: Long, val name: String, val step: ImportStep, val done: Int, val total: Int)

/** Where the files of the question database lie. None of them is ever backed up. */
class ImportFolders(root: File) {
    val sources = root.resolve("sources")
    val pictures = root.resolve("pictures")
    val corrections = root.resolve("corrections")
    val texts = root.resolve("texts")
    fun source(sha256: String) = sources.resolve("$sha256.pdf")
    internal fun marker(sha256: String) = sources.resolve("$sha256.page")
}

/** Reads one file after another. It knows no Android, so that the same code also runs on a computer. */
class ImportRunner(
    private val db: ContentDatabase,
    private val folders: ImportFolders,
    private val catalogue: Catalogue,
    private val builtIn: CorrectionPack,
    private val writer: PictureWriter,
    private val openOcr: () -> PageOcr,
    /** What the user decided about these questions before is done again. */
    private val decided: suspend () -> Unit = {},
    /** Gives the questions of a bank their second language. */
    private val translate: suspend (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.imports()

    private class Stop(val failure: ImportFailure, val detail: String = "") : Exception()

    /**
     * Runs the job to its end and writes the result into its row.
     *
     * @param cancelled true as soon as the user cancels
     * @param show called from time to time, from any thread
     */
    suspend fun run(job: ImportJobEntity, password: String?, cancelled: () -> Boolean, show: (ImportProgress) -> Unit) = withContext(Dispatchers.Default) {
        val scope = this
        val source = checkNotNull(dao.source(job.sourceSha256))
        dao.setJobState(job.id, JobState.RUNNING)
        show(ImportProgress(job.id, source.displayName, ImportStep.OPENING, 0, 1))
        try {
            if (!folders.source(source.sha256).exists()) throw Stop(ImportFailure.FILE_GONE)
            val (reader, marker) = try {
                PdfThread.run { PdfReader.open(folders.source(source.sha256).path, password) to PageMarker(folders.marker(source.sha256)) }
            } catch (error: PdfOpenException) {
                throw Stop(if (error.needsPassword) ImportFailure.PASSWORD else ImportFailure.NOT_A_PDF)
            }
            val skipped = pagesToSkip(job.id, marker)
            var step = ImportStep.OPENING; var done = 0; var total = 1; var shown = 0L
            fun progress(force: Boolean = false) {
                val time = System.nanoTime()
                if (force || time - shown > SHOW_EVERY_NANOS) { shown = time; show(ImportProgress(job.id, source.displayName, step, done, total)) }
            }
            OpenPdf(reader, marker, skipped, folders.pictures, writer, { !cancelled() && scope.isActive }) { if (step != ImportStep.OPENING) { done++; progress() } }.use { pdf ->
                dao.setPageCount(source.sha256, pdf.pageCount)
                if (job.profileId == Books.PROFILE) {
                    step = ImportStep.READING; total = pdf.pageCount
                    readBook(job, pdf) { finished -> done = finished; progress() }
                    return@use
                }
                val opening = (1..minOf(OPENING_PAGES, pdf.pageCount)).flatMap { n -> pdf.page(n)?.let { p -> buildLines(p, 0f, p.height, columns = 1).map { it.text } }.orEmpty() }
                val questions = when (val kind = FileKinds.find(source.sha256, opening.take(OPENING_LINES).joinToString("\n"), ScoringData.current.bookKeys())) {
                    is FileKinds.Questions -> kind.reader
                    FileKinds.Private -> throw Stop(ImportFailure.PRIVATE_FILE)
                    FileKinds.Coaching -> throw Stop(ImportFailure.COACHING_FILE)
                    FileKinds.Unknown -> throw Stop(ImportFailure.UNKNOWN_LAYOUT)
                }
                val corrections = Corrections(packs(), source.sha256)
                step = ImportStep.READING; total = questions.passes * pdf.pageCount; progress(force = true)
                readQuestions(job, questions, corrections, pdf) { step = ImportStep.SAVING; progress(force = true) }
            }
        } catch (stop: Stop) {
            // These two wait for an answer of the user. The file stays where it is.
            val waits = stop.failure == ImportFailure.PASSWORD || stop.failure == ImportFailure.UNKNOWN_LAYOUT
            if (stop.failure in KEEP_NOTHING) folders.source(source.sha256).delete()
            close(job, if (waits) JobState.PAUSED else JobState.FAILED, stop.failure, stop.detail)
        } catch (changed: LayoutChanged) {
            close(job, JobState.FAILED, ImportFailure.LAYOUT_CHANGED, "${changed.found}/${changed.expected}")
        } catch (_: PagesHang) {
            close(job, JobState.FAILED, ImportFailure.PAGES_HANG)
        } catch (error: CancellationException) {
            // Stopped by the user, or by Android, which starts the job again later.
            if (!cancelled()) throw error
            withContext(NonCancellable) { dao.closeJob(job.id, JobState.CANCELLED, null, now()) }
        } catch (error: IOException) {
            close(job, JobState.FAILED, if (folders.sources.usableSpace < SPARE_BYTES) ImportFailure.NO_SPACE else ImportFailure.UNEXPECTED, trace(error))
        } catch (error: RuntimeException) {
            close(job, JobState.FAILED, ImportFailure.UNEXPECTED, trace(error))
        }
    }

    private suspend fun close(job: ImportJobEntity, state: JobState, failure: ImportFailure, detail: String = "") =
        dao.closeJob(job.id, state, if (detail.isEmpty()) failure.name else "${failure.name}:$detail", now())

    /** Where it happened. The message stays out, because it may quote a question. */
    private fun trace(error: Exception): String {
        val place = error.stackTrace.firstOrNull { it.className.startsWith("id.psychotez") || it.className.startsWith("com.assessforge") }
        return listOfNotNull(error::class.simpleName, place?.let { "${it.className.substringAfterLast('.')}:${it.lineNumber}" }).joinToString(" ")
    }

    private fun packs(): List<CorrectionPack> = listOf(builtIn) + folders.corrections.listFiles { f -> f.extension == "json" }.orEmpty().sorted()
        .mapNotNull { file -> runCatching { ContentJson.decodeFromString(CorrectionPack.serializer(), file.readText()) }.getOrNull() }

    /** The page that was being read when the app ended counts as tried. Twice is enough. */
    private suspend fun pagesToSkip(jobId: Long, marker: PageMarker): Set<Int> {
        val unfinished = marker.unfinished()
        val pages = dao.allPages(jobId).associateBy { it.page }
        if (unfinished > 0) {
            val before = pages[unfinished] ?: ImportPageEntity(jobId, unfinished, PageState.PENDING, PageMethod.NONE, null, 0, null)
            val tried = before.copy(attempts = before.attempts + 1)
            dao.upsertPages(listOf(if (tried.attempts >= MOST_ATTEMPTS) tried.copy(state = PageState.FAILED) else tried))
        }
        return dao.allPages(jobId).filter { it.attempts >= MOST_ATTEMPTS || it.state == PageState.FAILED }.mapTo(HashSet()) { it.page }
    }

    // ---- questions ----

    private suspend fun readQuestions(job: ImportJobEntity, questions: BankReader, corrections: Corrections, pdf: OpenPdf, saving: () -> Unit) {
        if (isAlreadyDone(job, questions.profileId, questions.version, corrections.fingerprint)) return
        dao.describeJob(job.id, questions.profileId, questions.version, corrections.fingerprint)
        dao.setSourceProfile(job.sourceSha256, questions.profileId)
        val saver = BankSaver(db, catalogue, questions, corrections, job.copy(profileId = questions.profileId, profileVersion = questions.version), now)
        saver.open()
        for (section in questions.sections(pdf)) { ensureActive(); saver.save(section) }
        saving()
        for (page in pdf.failed) saver.pageFailed(page)
        saver.finish()
        decided(); translate(questions.bankId)
        dao.setReport(job.id, saver.counts.copy(pagesFailed = pdf.failed.size).toJson())
        dao.closeJob(job.id, JobState.DONE, null, now())
        dao.dropOtherJobs(job.sourceSha256, job.id)
    }

    /** The same file, the same rules and the same corrections: the old import stays, with its report. */
    private suspend fun isAlreadyDone(job: ImportJobEntity, profileId: String, version: Int, corrections: String?): Boolean {
        val earlier = dao.lastDone(job.sourceSha256)?.takeIf { it.id != job.id && it.profileId == profileId && it.profileVersion == version && it.corrections == corrections } ?: return false
        dao.setReport(earlier.id, SavedCounts.of(earlier.report).copy(again = true).toJson())
        dao.closeJob(earlier.id, JobState.DONE, null, now())
        dao.dropJob(job.id)
        return true
    }

    private suspend fun ensureActive() = currentCoroutineContext().ensureActive()

    // ---- books to search in ----

    private suspend fun readBook(job: ImportJobEntity, pdf: OpenPdf, finished: (Int) -> Unit) {
        if (isAlreadyDone(job, Books.PROFILE, Books.VERSION, null)) return
        dao.describeJob(job.id, Books.PROFILE, Books.VERSION, null)
        dao.setSourceProfile(job.sourceSha256, Books.PROFILE)
        val known = dao.allPages(job.id).associateBy { it.page }
        dao.upsertPages((1..pdf.pageCount).filter { it !in known }.map { ImportPageEntity(job.id, it, PageState.PENDING, PageMethod.NONE, null, 0, null) })
        var ocr: PageOcr? = null
        val issues = ArrayList<ImportIssueEntity>()
        dao.dropIssues(job.id)
        for (page in dao.allPages(job.id)) issueOf(job.id, page.page, page.confidence, page.state)?.let { issues += it }
        try {
            suspend fun read(number: Int): Pair<PageMethod, Float?> {
                val page = pdf.page(number)
                val scanned = page != null && Books.isScanned(page)
                val text = when {
                    page == null -> null
                    scanned -> scan(pdf, page, ocr ?: openOcr().also { ocr = it })
                    else -> ReadText(Books.text(page), 1f)
                }
                val method = if (text == null) PageMethod.NONE else if (scanned) PageMethod.OCR else PageMethod.TEXT_LAYER
                val confidence = text?.confidence.takeIf { scanned && text!!.words >= Books.FEW_WORDS }
                val state = when { text == null -> PageState.FAILED; text.words == 0 || (scanned && confidence == null) -> PageState.SKIPPED; else -> PageState.EXTRACTED }
                if (state == PageState.EXTRACTED && (confidence ?: 1f) >= Books.READABLE)
                    db.references().putPages(listOf(ReferencePageEntity(sourceSha256 = job.sourceSha256, page = number, method = method, confidence = confidence, text = text!!.text)))
                dao.closePage(job.id, number, state, method, confidence)
                issueOf(job.id, number, confidence, state)?.let { issues += it }
                return method to confidence
            }
            val open = dao.pendingPages(job.id).toMutableSet(); var done = pdf.pageCount - open.size
            if (known.isEmpty()) {
                db.references().dropBook(job.sourceSha256)
                var poor = 0; var judged = 0; var scans = 0; var resolution = 0f
                for (number in Books.sample(pdf.pageCount)) {
                    ensureActive()
                    val (method, confidence) = read(number)
                    open -= number; finished(++done)
                    if (method != PageMethod.OCR) continue
                    scans++
                    pdf.page(number)?.let { resolution = Books.resolution(it) }
                    if (confidence != null) { judged++; if (confidence < Books.READABLE) poor++ }
                }
                if (poor * 2 > judged || (scans > Books.SAMPLES / 2 && judged == 0)) { dao.dropPages(job.id); db.references().dropBook(job.sourceSha256); throw Stop(ImportFailure.OCR_SOURCE_TOO_POOR, resolution.toInt().toString()) }
            }
            for (number in open.sorted()) { ensureActive(); read(number); finished(++done) }
            if (db.references().pages(job.sourceSha256) == 0) throw Stop(ImportFailure.OCR_SOURCE_TOO_POOR)
        } finally {
            ocr?.close()
        }
        if (issues.isNotEmpty()) dao.addIssues(issues)
        dao.closeJob(job.id, JobState.DONE, null, now())
        dao.dropOtherJobs(job.sourceSha256, job.id)
    }

    private fun scan(pdf: OpenPdf, page: PdfPage, ocr: PageOcr): ReadText {
        val dpi = Books.readingResolution(page)
        val read = ocr.read(pdf.pixels(page, Books.area(page), dpi / 72), dpi.toInt())
        return ReadText(Books.tidy(read.text), read.confidence)
    }

    private fun issueOf(jobId: Long, page: Int, confidence: Float?, state: PageState): ImportIssueEntity? {
        val code = when {
            state == PageState.FAILED -> IssueCode.PAGE_FAILED
            state != PageState.EXTRACTED || confidence == null || confidence >= Books.GOOD -> return null
            confidence >= Books.READABLE -> IssueCode.OCR_LOW
            else -> IssueCode.OCR_UNREADABLE
        }
        return ImportIssueEntity(0, jobId, null, null, page, code.severity, code.name, null, null)
    }

    private companion object {
        const val OPENING_PAGES = 3
        const val OPENING_LINES = 40
        const val MOST_ATTEMPTS = 2
        const val SHOW_EVERY_NANOS = 300_000_000L
        const val SPARE_BYTES = 50_000_000L
        val KEEP_NOTHING = setOf(ImportFailure.PRIVATE_FILE, ImportFailure.COACHING_FILE, ImportFailure.NOT_A_PDF)
    }
}
