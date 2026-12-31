package com.assessforge.proedge

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.imports.QuestionSheet
import id.psychotez.content.imports.XlsxWriter
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Lang
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

private object NativePdf {
    private val computer = Build.FINGERPRINT == "robolectric"
    val works = !computer || runCatching { System.loadLibrary("assessforge_pdf") }.isSuccess
    /** The program that reads scans exists for Android only. */
    val reads = !computer
}

/**
 * Files go all the way from a PDF to the database. Every word in them is invented.
 * It needs the native PDF library, so on a computer without one it is skipped. There, start one test at a time,
 * because WorkManager stays with the app of the first test.
 */
@RunWith(AndroidJUnit4::class)
class ImportTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val db get() = parts.content()

    private fun pdf(name: String, fill: PdfMaker.() -> Unit) = PdfMaker().apply(fill).write(File(context.cacheDir, "$name.pdf"))

    /** On a computer the test runs on the main thread, and what waits there for its turn has to get one. */
    private suspend fun pause() { InstrumentationRegistry.getInstrumentation().waitForIdleSync(); delay(20) }

    private suspend fun waitFor(sha: String, what: suspend (ImportJobEntity) -> Boolean): ImportJobEntity {
        var last: ImportJobEntity? = null
        return withTimeoutOrNull(120_000) { while (true) { last = db.imports().lastJob(sha); last?.let { if (what(it)) return@withTimeoutOrNull it }; pause() }; @Suppress("UNREACHABLE_CODE") null } ?: throw AssertionError("still $last ${parts.library().notices.value}")
    }
    private suspend fun ended(job: ImportJobEntity) = job.finishedAt != null || job.state == JobState.PAUSED

    private suspend fun add(file: File, what: suspend (ImportJobEntity) -> Boolean = ::ended): ImportJobEntity { parts.library().add(Uri.fromFile(file)); return waitFor(sha256(file.readBytes()), what) }

    private fun code(n: Int, turned: Boolean = false) = "KM${n}T${n * 7 % 10}".let { if (turned) it.dropLast(2) + it.last() + it[it.length - 2] else it }

    @Test fun aListOfQuestionsBecomesABank() = runBlocking<Unit> {
        assumeTrue(NativePdf.works)
        val file = pdf("speed") {
            fun part(name: String, task: String, numbers: IntRange, question: (Int) -> List<String>) = listOf("Bagian $name", task) + numbers.flatMap(question)
            fun pair(n: Int) = listOf("$n. ${code(n)} \u2014 ${code(n, turned = n % 3 == 0)}", "A. Sama B. Berbeda")
            page(listOf("PERCEPTUAL SPEED TEST") + part("A", "Pilih apakah kedua kode sama.", 1..10, ::pair) + part("B", "Pilih apakah kedua kode sama.", 11..20, ::pair))
            page(part("C", "Cari pola yang sama.", 21..30) { n -> listOf("$n. Pola: X O ${code(n)}", "A. O X ${code(n)} B. X O ${code(n)} C. X X ${code(n)}") })
            page(listOf("Kunci Jawaban") + (1..30).map { n -> "$n. ${if (n > 20 || n == 5 || n % 3 == 0) "B" else "A"}" })
        }
        val job = add(file)
        assertEquals("${job.failureCode}", JobState.DONE, job.state)
        val questions = db.library().ready("pst", null).map { parts.questions().load(it, Lang.ID)!! }
        assertEquals(30, questions.size)
        val first = questions.first { it.id == "pst:1" }
        assertEquals("${code(1)} — ${code(1)}", first.body.stem.plainText()); assertEquals("Pilih apakah kedua kode sama.", first.task)
        val wrong = questions.first { it.id == "pst:5" }
        assertEquals("the app compares by itself", AnswerKey.Choice(listOf("A")) to AnswerKey.Choice(listOf("B")), wrong.key to wrong.conflict?.first)

        parts.review().useKey(wrong.id, AnswerKey.Choice(listOf("B")))
        assertEquals(JobState.DONE, add(file) { "\"again\":true" in it.report.orEmpty() }.state)
        assertEquals("the decision of the user stays", AnswerKey.Choice(listOf("B")), parts.questions().load(wrong.id, Lang.ID)!!.key)
        parts.library().removeBank("pst")
        assertEquals("nothing is left of the file", false, parts.folders().source(job.sourceSha256).exists())
    }

    @Test fun aStoppedBookGoesOnWhereItWas() = runBlocking<Unit> {
        assumeTrue(NativePdf.works)
        val pages = 400
        val file = pdf("book") { for (page in 1..pages) page(List(45) { "Page $page, line ${it + 1}: the harbour master counts ${page * it} barrels before noon." }) }
        val question = add(file) { it.state == JobState.PAUSED || it.state == JobState.FAILED }
        assertEquals("nobody knows this layout", "UNKNOWN_LAYOUT", question.failureCode)
        parts.library().readAsBook(question.id)
        val before = waitFor(question.sourceSha256) { it.state == JobState.RUNNING && db.references().pages(it.sourceSha256) in 20 until pages }
        parts.library().cancel(before.id)
        assertEquals(JobState.CANCELLED, waitFor(question.sourceSha256, ::ended).state)
        val done = db.references().pages(question.sourceSha256); assertTrue("$done", done in 20 until pages)
        parts.library().resume(before.id)
        assertEquals(JobState.DONE, waitFor(question.sourceSha256) { it.state == JobState.DONE || it.state == JobState.FAILED }.state)
        assertEquals(pages, db.references().pages(question.sourceSha256))
        assertEquals("every page once", pages, db.library().searchBooks("harbour", 1000).map { it.page }.toSet().size)
        parts.library().removeBook(question.sourceSha256); assertTrue(db.library().searchBooks("harbour", 10).isEmpty())
    }

    private fun photographed(page: Int): ByteArray {
        val picture = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888); val canvas = Canvas(picture); canvas.drawColor(Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; typeface = Typeface.SANS_SERIF; color = Color.BLACK }
        for (line in 1..25) canvas.drawText("Page $page row $line: seven lanterns light the quiet harbour", 90f, 100f + line * 60, ink)
        val pixels = IntArray(1240 * 1754).also { picture.getPixels(it, 0, 1240, 0, 0, 1240, 1754) }
        return ByteArray(pixels.size) { pixels[it].toByte() }
    }

    @Test fun aScannedPageIsRead() = runBlocking<Unit> {
        assumeTrue(NativePdf.works && NativePdf.reads)
        val file = pdf("scan") { for (page in 1..2) scan(photographed(page), 1240) }
        parts.library().readAsBook(add(file).id)
        val job = waitFor(sha256(file.readBytes())) { it.state == JobState.DONE || it.state == JobState.FAILED }
        assertEquals("${job.failureCode}", JobState.DONE, job.state)
        val hits = db.library().searchBooks("lanterns", 10)
        assertEquals(listOf(1, 2), hits.map { it.page }.sorted()); assertTrue("$hits", hits.all { (it.confidence ?: 0f) > 0.8f })
        val shown = parts.pictures().page(job.sourceSha256, 1, 600, "lanterns")
        assertEquals(600, shown?.image?.width)
        parts.library().removeBook(job.sourceSha256)
    }

    @Test fun aTableOfOwnQuestions() = runBlocking<Unit> {
        val file = File(context.cacheDir, "own.xlsx").also { f -> XlsxWriter(f.outputStream()).use { w -> w.row(QuestionSheet.COLUMNS); w.row(listOf("Which one <floats>?", "wood", "iron", "", "", "", "A")); w.row(listOf("No answer", "wood", "iron")) } }
        parts.library().add(Uri.fromFile(file))
        val notice = withTimeoutOrNull(30_000) { while (parts.library().notices.value.none { it.file == "own.xlsx" }) pause(); parts.library().notices.value.first { it.file == "own.xlsx" } }
        assertEquals("one row has no answer: $notice", 1L to 1, notice?.number to notice?.details?.size)
        assertEquals("Which one <floats>?", parts.questions().load(db.library().ready("own", null).single(), Lang.EN)!!.body.stem.plainText())
        parts.library().removeBank("own"); notice?.let { parts.library().dismiss(it.id) }
    }
}
