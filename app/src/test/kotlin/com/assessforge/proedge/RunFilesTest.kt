package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.backup.FileWords
import com.assessforge.proedge.core.backup.OutFolder
import id.psychotez.pack.Question
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.asAnswer
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.Phase
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.RunMode
import id.psychotez.pack.Source
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What a saved test looks like outside of the app. Only a phone can draw the page to print, so PhoneTest looks at that. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in")
class RunFilesTest {
    @get:Rule val first = Prepared { Invented.install(it); it.settings().reminder(null) }
    private val parts get() = first.parts; private val context = ApplicationProvider.getApplicationContext<Application>()

    /** A folder that refuses to replace a file, as the app must never ask for that. */
    private class Memory(vararg there: String) : OutFolder {
        val files = there.associateWith { ByteArrayOutputStream() }.toMutableMap()
        override suspend fun names() = files.keys.toList()
        override suspend fun create(name: String, type: String): OutputStream { check(name !in files) { "would replace $name" }; return ByteArrayOutputStream().also { files[name] = it } }
        fun text(name: String) = files.getValue(name).toByteArray().decodeToString()
    }
    private fun words(comma: Boolean = true, lang: Lang = Lang.ID) = FileWords(context, lang, comma) { "Jenis $it" }
    private val fromBook = Source(banks = listOf("made:test"), skills = listOf("num.percent")); private val own = Source(generator = "scan")
    private fun pack(id: String, title: String, vararg from: Source) = Pack(id, title = Both(title, title), clock = ClockKind.ITEM, sections = from.map { PackSection(Both("Bagian", "Part"), count = 3, secondsFirst = 40, secondsNext = 40, source = listOf(it)) })
    /** The first of each part is right, the second wrong, the third stays empty. */
    private suspend fun run(p: Pack): String {
        val id = parts.runs().start(p, RunMode.SIMULATION, 1.5, Lang.ID); val run = parts.runs().open(id)!!; var turn = 0
        while (run.state.value.phase != Phase.FINISHED) {
            val s = run.state.value; if (s.phase == Phase.PART) { run.begin(); continue }
            val k = run.question(s.part, s.at)!!.key!!.asAnswer(); when (turn++ % 3) { 0 -> run.answer(k!!); 1 -> run.answer(wrong(run.question(s.part, s.at)!!)) }; if (turn % 3 == 0) run.skip() else run.submit()
        }
        withTimeout(10_000) { while (parts.progress().progress().run(id)?.endedAt == null) delay(20) }; return id
    }
    private fun wrong(q: Question) = Answer.Choice(listOf((q.body.response as Response.Choice).options.first { it.id !in (q.key as AnswerKey.Choice).ids }.id))

    @Test fun everyRunHasItsOwnFiles() = runBlocking {
        val p = pack("verify", "Verify G+: a/b", fromBook); val folder = Memory("Verify G+- a-b_tes 1.csv"); val ids = List(3) { run(p) }
        val names = ids.map { parts.runFiles().save(it, folder, words(), page = false)!! }; 
        assertEquals(6, names.flatten().toSet().size); assertTrue(names[1].all { "tes 2." in it }); assertTrue("one of the two was taken, so both get another name", names[0].all { " (2)." in it })
        assertEquals("once more", 2, parts.runFiles().save(ids[2], folder, words(), page = false)!!.count { "tes 3 (2)." in it })
        // The number of a deleted run is not given to another one.
        parts.runs().delete(ids[1]); assertNull(parts.runFiles().save(ids[1], folder, words(), page = false)); assertTrue("tes 4" in parts.runFiles().name(run(p), words())!!)
    }

    @Test fun aBookQuestionHasNoText() = runBlocking {
        val folder = Memory(); val id = run(pack("mixed", "Campuran", fromBook, own)); val (json, csv) = parts.runFiles().save(id, folder, words(), page = false)!!; val all = folder.text(json) + folder.text(csv)
        val run = parts.runs().result(id)!!; val books = run.questions.filter { it.ref is QuestionRef.Book }; val made = run.questions.filter { it.ref is QuestionRef.Own }; assertEquals(3, books.size); assertEquals(3, made.size)
        for (q in books) { val words = q.question!!.body.stem.filterIsInstance<Block.Text>().flatMap { b -> b.runs.map { r -> r.t } }.filter { it.length > 8 }; assertTrue(words.isNotEmpty()); for (w in words) assertFalse(w, w in all) }
        val parsed = Json.parseToJsonElement(folder.text(json)).jsonObject; val parts = parsed.getValue("parts").jsonArray; assertEquals(listOf(3, 3), parts.map { it.jsonObject.getValue("questions").jsonArray.size })
        fun of(part: Int) = parts[part].jsonObject.getValue("questions").jsonArray.map { it.jsonObject }
        assertTrue(of(0).all { it["question"] == null && it.getValue("source").jsonPrimitive.content == "book" && it["key"] != null }); assertTrue(of(1).all { it["question"] != null })
        val lines = folder.text(csv).removePrefix("\uFEFF").trim().split("\r\n"); assertTrue(folder.text(csv).startsWith("\uFEFF")); assertEquals(7, lines.size); assertEquals(setOf(11), lines.map { it.split(";").size }.toSet())
        assertEquals(listOf("benar", "salah", "kosong"), lines.drop(1).take(3).map { it.split(";")[7].lowercase() })
    }

    /** Where the phone writes decimals with a point, commas stand between the cells. */
    @Test fun anotherRegion() = runBlocking { val folder = Memory(); val csv = parts.runFiles().save(run(pack("verify", "Verify", fromBook)), folder, words(comma = false, lang = Lang.EN), page = false)!!.last(); assertEquals(11, folder.text(csv).lines().first().split(",").size) }
}
