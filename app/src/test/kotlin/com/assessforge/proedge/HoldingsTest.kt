package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.backup.Held
import id.psychotez.interview.TakeEnd
import id.psychotez.progress.EndState
import id.psychotez.progress.InterviewMode
import id.psychotez.progress.InterviewRunRow
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.NoteRow
import id.psychotez.progress.PersonalityRow
import id.psychotez.progress.TranscriptState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What is deleted is really gone, and nothing else is. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en")
class HoldingsTest {
    @get:Rule val first = Prepared { tenDays(it) }
    private val parts get() = first.parts; private val app = ApplicationProvider.getApplicationContext<Application>()
    private suspend fun count(what: Held) = parts.holdings().look().first { it.what == what }.count
    private fun inFiles(word: String) = (app.getDatabasePath("progress.db").parentFile!!.listFiles()!! + app.noBackupFilesDir.listFiles()!!).filter { it.isFile }.any { word in String(it.readBytes(), Charsets.ISO_8859_1) }

    @Test fun eachKindOnItsOwn() = runBlocking {
        val p = parts.progress(); val interview = p.interview(); val skill = "num.percent"
        interview.save(InterviewRunRow("talk", InterviewMode.VOICE, "voice", "{}", "[\"q1\"]", "EN", 5, 9, EndState.FINISHED))
        interview.save(InterviewTakeRow("take", "talk", "q1", 0, 0, 1, "take", 0, 60_000, 90_000, TakeEnd.GOOD, TranscriptState.DONE, "{\"said\":\"saxophone\"}", "{\"facts\":1}", "[]", "", 6))
        p.personality().save(PersonalityRow("trombone", "P2", "12345", null, "[]", "EN", "1", 5, 9)); p.review().saveNote(NoteRow("note", skill, null, null, null, "accordion", true, 5))
        assertTrue(listOf("saxophone", "trombone", "accordion").all(::inFiles)); val answers = count(Held.PRACTICE); assertTrue(answers > 100); assertEquals(1, count(Held.PERSONALITY)); assertEquals(1, count(Held.TRANSCRIPTS)); assertEquals(1, count(Held.BOOKS))

        parts.holdings().delete(Held.TRANSCRIPTS); assertEquals(0, count(Held.TRANSCRIPTS)); assertFalse("gone from the file, too", inFiles("saxophone")); assertEquals("{\"facts\":1}", interview.take("take").first()!!.factsJson)
        parts.holdings().delete(Held.PERSONALITY); assertEquals(0, count(Held.PERSONALITY)); assertFalse(inFiles("trombone")); assertEquals(answers, count(Held.PRACTICE))
        parts.holdings().delete(Held.PRACTICE); assertEquals(0, count(Held.PRACTICE)); assertFalse(inFiles("accordion")); assertEquals(0, parts.engine().today.first().streak.current); assertEquals("the interview stays", 1, interview.takes().first().size)
        parts.holdings().delete(Held.BOOKS); assertEquals(0, count(Held.BOOKS)); assertTrue("the demo questions come with the app", parts.content().library().banks().first().isNotEmpty())
    }
}
