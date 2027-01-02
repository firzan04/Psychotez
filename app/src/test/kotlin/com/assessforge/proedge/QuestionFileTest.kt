package com.assessforge.proedge

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.importer.LibraryNotice
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.imports.CapturedFigure
import id.psychotez.content.imports.QuestionFile
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Rights
import id.psychotez.content.model.Run
import id.psychotez.content.model.VectorFigure
import id.psychotez.content.model.VectorOp
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.PickKind
import id.psychotez.pack.Runner
import id.psychotez.pack.Size
import id.psychotez.pack.Source
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One ZIP brings questions, their pictures and the tests made of them. Everything in it is invented. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuestionFileTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val parts by lazy { EntryPointAccessors.fromApplication(app.activity.application, TestParts::class.java) }
    private val walk by lazy { Walker(app, "qf-") }

    private fun text(t: String) = Block.Text(listOf(Run(t)))
    private val drawing = VectorFigure(w = 120f, h = 60f, ops = listOf(VectorOp("M10 10 L110 10 L60 50 Z", s = "000000", sw = 2f)))
    private val drawn = CapturedFigure(drawing).sha256
    private val picture: ByteArray = ByteArrayOutputStream().also { out -> Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(20, 120, 200)) }.compress(Bitmap.CompressFormat.PNG, 100, out) }.toByteArray()
    private val painted = MessageDigest.getInstance("SHA-256").digest(picture).joinToString("") { "%02x".format(it) }

    private fun item(id: String, section: String, words: String, key: String = "B", figure: String? = null, shared: String? = null) = ItemDraft(
        id, section, 2, "en", ItemBody(stem = listOfNotNull(text(words), figure?.let { Block.Figure(it, "a shape") }), response = Response.Choice(listOf("one", "two", "three").mapIndexed { i, t -> Option("ABC"[i].toString(), listOf(text("$t $id"))) })),
        AnswerKey.Choice(listOf(key)), explanation = listOf(text("Because of $id.")), stimulusId = shared, stimulusOrdinal = shared?.let { 1 }, tags = if (section == "2") listOf("skill:num.table") else emptyList(), page = 0,
    )
    private fun file(items: List<ItemDraft>, v: Int = 1) = QuestionFile(
        v, QuestionFile.KIND, "harbour", Both("Tes pelabuhan", "Harbour test"), lang = "en", numbers = "en", stays = true,
        sections = listOf(QuestionFile.Section("1", Both("Bentuk", "Shapes"), "log.figure_odd", 50, instruction = "Choose one answer."), QuestionFile.Section("2", Both("Tabel", "Tables"), seconds = 70)),
        shared = listOf(QuestionFile.Shared("t1", listOf(Block.Table(listOf("Pier", "Ships"), listOf(listOf("North", "4"), listOf("South", "9")))))),
        drawings = mapOf(drawn to drawing), pictures = mapOf(painted to QuestionFile.Size(80f, 40f)), items = items,
        tests = listOf(
            Pack("full", title = Both("Tes penuh", "The whole harbour test"), clock = ClockKind.SECTION, sections = listOf(
                PackSection(Both("Bentuk", "Shapes"), 2, seconds = 120, pick = PickKind.FIXED, source = listOf(Source(sections = listOf("@1")))), PackSection(Both("Tabel", "Tables"), 2, seconds = 180, pick = PickKind.FIXED, source = listOf(Source(sections = listOf("@2")))))),
            Pack("taps", title = Both("Ketuk kode", "Harbour codes"), runner = Runner.TAP_GRID, seconds = 180, sizes = listOf(Size(4, 180)), scratchpad = false),
        ),
    )
    private val four = listOf(item("S1", "1", "Which shape fits?", figure = drawn), item("S2", "1", "Which colour is it?", "A", painted), item("T1", "2", "How many ships in the north?", shared = "t1"), item("T2", "2", "How many ships in the south?", "C", shared = "t1"))

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>) = File(app.activity.cacheDir, name).also { f -> ZipOutputStream(f.outputStream()).use { z -> for ((n, bytes) in entries) { z.putNextEntry(ZipEntry(n)); z.write(bytes); z.closeEntry() } } }
    private fun json(f: QuestionFile) = ContentJson.encodeToString(QuestionFile.serializer(), f).toByteArray()
    /** Adds a file and returns what the library says about it. */
    private fun add(file: File): List<LibraryNotice> {
        val before = parts.library().notices.value; parts.library().add(Uri.fromFile(file))
        walk.until("the file is taken") { parts.library().copies.value.isEmpty() && parts.library().notices.value.size > before.size }
        return parts.library().notices.value - before.toSet()
    }
    private fun ready() = runBlocking { parts.content().library().ready("fs-harbour", null).map { it.substringAfter(':') } }

    @Test fun oneFileBringsQuestionsPicturesAndTests() = walk.through {
        val corrections = """{"v":1,"corrections":[{"source":"0123456789abcdef","id":"1","status":"RETIRED","why":"X"}]}""".toByteArray()
        val told = add(zip("all.zip", "a/$painted.png" to picture, "a/questions.json" to json(file(four)), "corrections.json" to corrections, "notes.txt" to "hello".toByteArray(), "__MACOSX/a/._questions.json" to "{}".toByteArray()))
        assertEquals(setOf(LibraryNotice.Kind.QUESTIONS_ADDED, LibraryNotice.Kind.CORRECTIONS_ADDED, LibraryNotice.Kind.FILES_ADDED), told.map { it.kind }.toSet())
        assertEquals(4L to 2, told.first { it.kind == LibraryNotice.Kind.QUESTIONS_ADDED }.let { it.number to it.tests })
        assertEquals(listOf("S1", "S2", "T1", "T2"), ready())
        runBlocking {
            for (id in listOf("S1", "S2")) { val q = parts.questions().load("fs-harbour:$id", Lang.EN)!!; assertNotNull(id, parts.pictures().figure((q.body.stem[1] as Block.Figure).asset)) }
            val table = parts.questions().load("fs-harbour:T2", Lang.EN)!!
            assertEquals("num.table", table.item.skillId); assertTrue(table.shared.single() is Block.Table); assertEquals("Choose one answer.", parts.questions().load("fs-harbour:S1", Lang.EN)!!.task)
            val bank = parts.content().library().banks().first().single { it.id == "fs-harbour" }; assertEquals("Harbour test" to "Tes pelabuhan", bank.titleEn to bank.titleId)
        }

        tapButton("More"); tap("Open library"); waitFor("4 questions from this file are in the app."); picture("library"); tapButton("Open the tests")
        waitFor("Harbour test"); assertTrue("the card for an empty library is gone", !sees("So far only the sample questions")); picture("practise")
        tap("The whole harbour test"); waitFor("Start"); picture("brief"); tapButton("Start"); waitFor("Start"); tapButton("Start")
        waitFor(hasContentDescription("Flag this question"), 6_000); waitFor("Which shape fits?"); picture("run")
    }

    /** The pack of translations comes first in a ZIP, so that the questions behind it are read with it. A later pack changes them again. */
    @Test fun aPackOfTextsBringsTheOtherLanguage() = walk.through {
        fun texts(north: String) = """{"v":1,"kind":"texts","id":{"How many ships in the north?":"$north","Pier":"Dermaga","Ships":"Kapal","North":"Utara","South":"Selatan","Because of T1.":"Karena T1.","Choose one answer.":"Pilih satu jawaban."},"only":{"fs-harbour:T1":{"one T1":"satu","two T1":"dua","three T1":"tiga"}}}""".toByteArray()
        val told = add(zip("two.zip", "$painted.png" to picture, "b.json" to json(file(four)), "a.json" to texts("Ada berapa kapal di utara?")))
        assertEquals(setOf(LibraryNotice.Kind.TEXTS_ADDED, LibraryNotice.Kind.QUESTIONS_ADDED, LibraryNotice.Kind.FILES_ADDED), told.map { it.kind }.toSet())
        fun stem(id: String, lang: Lang) = runBlocking { parts.questions().load("fs-harbour:$id", lang)!! }
        val now = stem("T1", Lang.ID); assertEquals(Lang.ID, now.lang); assertEquals(listOf(text("Ada berapa kapal di utara?")), now.body.stem); assertEquals(listOf(text("satu")), (now.body.response as Response.Choice).options[0].blocks)
        assertEquals(listOf("Dermaga", "Kapal"), (now.shared.single() as Block.Table).header); assertEquals(listOf(text("Karena T1.")), now.explanation); assertEquals(AnswerKey.Choice(listOf("B")), now.key)
        assertEquals(listOf(text("How many ships in the north?")), stem("T1", Lang.EN).body.stem)
        assertEquals("nobody has translated this one", Lang.EN, stem("T2", Lang.ID).lang); assertEquals("Pilih satu jawaban.", stem("S1", Lang.ID).task)
        fun twice(bank: String) = runBlocking { parts.content().library().languages(bank).first().twice }
        val number = add(File(app.activity.cacheDir, "c.json").apply { writeBytes(texts("Berapa kapal di utara?")) }).single().number
        assertEquals(1, twice("fs-harbour")); assertEquals("questions of the app itself are in both languages too", 1L + twice("demo"), number.toLong())
        assertEquals(listOf(text("Berapa kapal di utara?")), stem("T1", Lang.ID).body.stem)
        assertEquals(LibraryNotice.Kind.TEXTS_DAMAGED, add(File(app.activity.cacheDir, "d.json").apply { writeText("""{"v":7,"kind":"texts","id":{"a":"b"}}""") }).single().kind)
    }

    /** Books wait in a queue of their own. A question file that is being saved at that moment is not one of them. */
    @Test fun theQueueOfBooksLeavesAQuestionFileAlone() = runBlocking {
        val dao = parts.content().imports(); suspend fun job(sha: String, path: String?, state: JobState, at: Long) = dao.begin(SourceFileEntity(sha, sha, 1, 0, null, path, Rights.OWN_WORK, at), ImportJobEntity(0, sha, "", 0, state, null, at, null))
        suspend fun shown() = parts.content().library().jobs().first().filter { it.state != JobState.DONE }.map { it.name to it.state }
        val saving = job("questions", null, JobState.RUNNING, 50); assertNull(dao.nextJob()); assertEquals(emptyList<Any>(), shown())
        val book = job("book", "book.pdf", JobState.QUEUED, 60); assertEquals(book, dao.nextJob()!!.id)
        dao.closeUnfinished(50, "FILE_GONE", 70); assertEquals("it began in this run of the app", JobState.RUNNING, dao.job(saving)!!.state)
        dao.closeUnfinished(51, "FILE_GONE", 70); assertEquals(listOf("book" to JobState.QUEUED, "questions" to JobState.FAILED), shown()); assertEquals("FILE_GONE", dao.job(saving)!!.failureCode)
    }

    @Test fun aZipThatBeginsWithABookIsStillAZip() = walk.through {
        // Nothing is pressed, so the first bytes of the book stand near the start of the ZIP.
        val book = "%PDF-1.7 nothing in it".toByteArray()
        val whole = File(app.activity.cacheDir, "books.zip").also { f -> ZipOutputStream(f.outputStream()).use { z ->
            for ((n, bytes) in listOf("a.pdf" to book, "q.json" to json(file(four.drop(2)).copy(pictures = emptyMap(), tests = emptyList())))) { z.putNextEntry(ZipEntry(n).apply { method = ZipEntry.STORED; size = bytes.size.toLong(); crc = CRC32().apply { update(bytes) }.value }); z.write(bytes); z.closeEntry() }
        } }
        assertTrue(add(whole).any { it.kind == LibraryNotice.Kind.QUESTIONS_ADDED }); assertEquals(listOf("T1", "T2"), ready())
    }

    @Test fun aNewVersionReplacesTheOldOne() = walk.through {
        add(zip("v1.zip", "$painted.png" to picture, "q.json" to json(file(four)))); assertEquals(4, ready().size)
        val next = listOf(four[0].copy(key = AnswerKey.Choice(listOf("C"))), four[2], four[3], item("T3", "2", "How many piers?", shared = "t1"))
        add(File(app.activity.cacheDir, "q2.json").apply { writeBytes(json(file(next).let { f -> f.copy(pictures = emptyMap(), tests = f.tests.take(1)) })) })
        assertEquals(listOf("S1", "T1", "T2", "T3"), ready())
        runBlocking {
            assertEquals(AnswerKey.Choice(listOf("C")), parts.questions().load("fs-harbour:S1", Lang.EN)!!.key)
            assertEquals(ItemStatus.RETIRED, parts.content().items().item("fs-harbour:S2")!!.status)
            assertEquals(listOf("fs-harbour-full"), parts.progress().progress().ownPacks().first().map { it.id })
            val jobs = parts.content().library().jobsOf("fs-harbour").first(); assertEquals(1, jobs.size)
            parts.library().removeBank("fs-harbour")
            assertEquals(0, ready().size); assertEquals("its tests go too", 0, parts.progress().progress().ownPacks().first().size)
        }
    }

    @Test fun theSameQuestionMayStandInABookToo() = walk.through {
        val twice = file(four).copy(id = "pier")
        add(File(app.activity.cacheDir, "a.json").apply { writeBytes(json(file(four.drop(2)))) }); add(File(app.activity.cacheDir, "b.json").apply { writeBytes(json(twice.copy(items = four.drop(2)))) })
        runBlocking { assertEquals(listOf("fs-pier:T1", "fs-pier:T2"), parts.content().library().ready("fs-pier", null)); assertEquals(0, parts.content().library().reviewCounts().first().repeats) }
    }

    @Test fun aFileThatDoesNotFitChangesNothing() = walk.through {
        fun refused(f: QuestionFile) = add(File(app.activity.cacheDir, "bad.json").apply { writeBytes(json(f)) }).single().kind
        val good = file(four)
        for ((name, bad) in mapOf(
            "a key that is no option" to good.copy(items = listOf(item("S1", "1", "Which?", key = "D"))), "a section that is not there" to good.copy(items = listOf(item("S1", "9", "Which?"))),
            "an unknown skill" to good.copy(items = listOf(item("T1", "2", "Which?").copy(tags = listOf("skill:sea.legs")))), "the same id twice" to good.copy(items = four + four[0]),
            "a drawing with another name" to good.copy(drawings = mapOf(sha256("x") to drawing)), "nothing at all" to good.copy(items = emptyList(), tests = emptyList()),
        )) assertEquals(name, LibraryNotice.Kind.QUESTIONS_DAMAGED, refused(bad))
        assertEquals(LibraryNotice.Kind.QUESTIONS_NEWER, refused(good.copy(v = 2)))
        runBlocking { assertNull(parts.content().library().bankRow("fs-harbour")); assertEquals(0, parts.progress().progress().ownPacks().first().size) }
        assertEquals(LibraryNotice.Kind.NOT_KNOWN, add(zip("empty.zip", "notes.txt" to "hello".toByteArray())).single().kind)
        assertEquals(LibraryNotice.Kind.BACKUP, add(zip("backup.zip", "manifest.json" to "{}".toByteArray(), "session.jsonl" to ByteArray(0))).single().kind)
    }

    /** A picture that did not come along is named, and the question waits for the user instead of showing a hole. */
    @Test fun aMissingPictureIsNoticed() = walk.through {
        add(File(app.activity.cacheDir, "alone.json").apply { writeBytes(json(file(four))) })
        runBlocking { assertEquals(ItemStatus.NEEDS_REVIEW, parts.content().items().item("fs-harbour:S2")!!.status) }
        add(zip("again.zip", "$painted.png" to picture, "questions.json" to json(file(four)))); assertEquals(4, ready().size)
    }
}
