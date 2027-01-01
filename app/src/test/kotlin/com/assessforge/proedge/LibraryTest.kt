package com.assessforge.proedge

import android.app.Application
import androidx.room3.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.importer.SheetResult
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.settlePairs
import id.psychotez.content.imports.QuestionSheet
import id.psychotez.content.imports.XlsxFile
import id.psychotez.content.imports.XlsxWriter
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.PairDecision
import id.psychotez.content.model.PairNote
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.score
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The question database with the same parts and the same SQLite as in the app. All questions are invented. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class LibraryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val db get() = parts.content()

    private suspend fun ContentDatabase.text(sql: String): List<String> = useWriterConnection { c -> c.usePrepared(sql) { s -> buildList { while (s.step()) add(s.getText(0)) } } }

    private fun sheet(vararg rows: List<String>) = File.createTempFile("sheet", ".xlsx", context.cacheDir).also { f -> XlsxWriter(f.outputStream()).use { w -> w.row(QuestionSheet.COLUMNS); rows.forEach(w::row) } }
    private fun row(question: String, vararg options: String, answer: String, skill: String = "") = listOf(question) + List(5) { options.getOrElse(it) { "" } } + listOf(answer, "Because.", skill)
    private suspend fun add(file: File): SheetResult = parts.sheets().add(file, sha256(file.readBytes()), file.name)
    private suspend fun own() = db.library().ready(SheetImporter.BANK, null).associateWith { parts.questions().load(it, Lang.EN)!! }

    @Test fun theSchemaIsTheOneOfTheSpecification() = runBlocking<Unit> {
        val tables = db.text("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '%_fts_%' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name <> 'android_metadata'")
        assertEquals("$tables", 22, tables.size)
        assertEquals(listOf("wal"), db.text("PRAGMA journal_mode")); assertEquals(listOf("1"), db.text("PRAGMA foreign_keys"))
        assertTrue("outside the backup", context.noBackupFilesDir.resolve("content.db").exists())
    }

    @Test fun everyDemoQuestionCanBeSolvedInBothLanguages() = runBlocking {
        parts.demo().install()
        val ids = db.library().ready(DemoSet.BANK, null); assertEquals(40, ids.size)
        val skills = parts.catalogue().skills.map { it.id }.toSet()
        for (id in ids) for (lang in listOf(Lang.EN, Lang.ID)) {
            val q = parts.questions().load(id, lang)!!; val key = checkNotNull(q.key) { id }; val right = checkNotNull(key.asAnswer()) { id }
            assertTrue(id, q.item.skillId in skills); assertTrue(id, q.explanation.isNotEmpty())
            assertTrue(id, q.body.response.isComplete(right)); assertEquals(id, 1.0, score(q.body, key, right), 0.0)
            if (q.item.skillId?.startsWith("eng.") != true && q.item.skillId?.startsWith("ver.") != true) assertEquals("$id in $lang", lang, q.lang)
        }
    }

    @Test fun removedDemoQuestionsStayAway() = runBlocking {
        parts.demo().install(); parts.library().removeBank(DemoSet.BANK); parts.demo().atStart()
        assertEquals(0, db.library().liveItems(DemoSet.BANK))
        parts.demo().install(); assertEquals("until the user asks for them", 40, db.library().liveItems(DemoSet.BANK))
    }

    @Test fun aSecondImportKeepsWhatTheUserDecided() = runBlocking {
        val file = sheet(row("What is 6 x 7?", "42", "36", "48", answer = "A", skill = "num.series"), row("Which one floats?", "wood", "iron", answer = "A"))
        assertEquals(2, add(file).added)
        val id = own().entries.single { it.value.item.skillId == "num.series" }.key
        val undo = parts.review().useKey(id, AnswerKey.Choice(listOf("B")))
        assertEquals(AnswerKey.Choice(listOf("B")), own().getValue(id).key)
        add(file)
        val again = own(); assertEquals(2, again.size); assertEquals(KeyOrigin.USER, again.getValue(id).item.activeKeyOrigin); assertEquals(AnswerKey.Choice(listOf("B")), again.getValue(id).key)

        parts.review().undo(undo)
        assertEquals(AnswerKey.Choice(listOf("A")), own().getValue(id).key)

        parts.review().report(id)
        assertEquals(ItemStatus.NEEDS_REVIEW, db.items().item(id)!!.status); assertEquals(1, db.library().reviewCounts().first().text)
        parts.review().acceptText(listOf(id)); assertEquals(2, own().size)
    }

    @Test fun repeatsThatACorrectionFileHasCompared() = runBlocking {
        add(sheet(row("Which one floats?", "wood", "iron", answer = "A"), row("Which one swims?", "iron", "wood", answer = "B"), row("Which one sinks?", "iron", "wood", answer = "A")))
        val (a, b, c) = own().keys.sorted(); val notes = listOf(PairNote(b, a, true), PairNote(a, c, false), PairNote(a, "nobody", true))
        db.settlePairs(notes, 1); db.settlePairs(notes, 2)
        assertEquals("the first one stays", setOf(a, c), own().keys); assertEquals(ItemStatus.RETIRED, db.items().item(b)!!.status)
        assertEquals(PairDecision.SAME to PairDecision.DIFFERENT, db.library().pairOf(a, b)!!.decision to db.library().pairOf(a, c)!!.decision); assertEquals(0, db.library().reviewCounts().first().repeats)
    }

    @Test fun aCorrectedTableChangesItsAnswer() = runBlocking {
        add(sheet(row("Which one floats?", "wood", "iron", answer = "B")))
        add(sheet(row("Which one floats?", "wood", "iron", answer = "A")))
        val q = own().values.single()
        assertEquals(AnswerKey.Choice(listOf("A")), q.key); assertEquals(0.0, score(q.body, q.key!!, Answer.Choice(listOf("B"))), 0.0)
    }

    @Test fun aTableRefusedNearItsEndLeavesNothing() = runBlocking {
        val long = sheet(*Array(XlsxFile.MOST_ROWS + 1) { row("What is $it + 1?", "${it + 1}", "$it", answer = "A") })
        val result = add(long)
        assertEquals("TOO_MANY_ROWS", result.refused); assertEquals(0, db.library().liveItems(SheetImporter.BANK))
    }

    @Test fun onlyOwnQuestionsLeaveTheApp() = runBlocking {
        parts.demo().install()
        add(sheet(row("Which one floats, \"wood\" & <iron>?", "wood", "iron", answer = "A")))
        val file = File(context.cacheDir, "export.xlsx")
        assertEquals("not one of the 40 others", 1, file.outputStream().use { parts.sheets().export(it) })
        parts.library().removeBank(SheetImporter.BANK); assertEquals(0, own().size)
        assertEquals(1, add(file).added)
        assertEquals(AnswerKey.Choice(listOf("A")), own().values.single().key)
    }

    @Test fun searchFindsWordsAndForgetsRemovedOnes() = runBlocking {
        add(sheet(row("Which one of these floats on quicksilver?", "wood", "iron", answer = "A")))
        val hit = db.library().searchQuestions("quicksil*", 10).single()
        assertTrue(hit.snippet, "[quicksilver]" in hit.snippet)
        parts.library().removeBank(SheetImporter.BANK)
        assertTrue(db.library().searchQuestions("quicksil*", 10).isEmpty())
    }
}
