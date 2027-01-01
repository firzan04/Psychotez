package com.assessforge.proedge

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.importer.ImportFolders
import com.assessforge.proedge.feature.personality.Book
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AssessForgeTheme
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.StoredQuestion
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Lang
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.emptyAnswer
import id.psychotez.personality.Instrument
import id.psychotez.personality.ScoringData
import id.psychotez.progress.PracticeFormat
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Pictures of real questions, named by PSYCHOTEZ_IDS and separated by commas. Skipped without a real library, see RealLibraryTest. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "in-w393dp-h873dp-440dpi")
class RealQuestionsTest {
    private val app = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val order: RuleChain = RuleChain.outerRule(EmptyActivity).around(app)

    @Test
    fun pictures() {
        val folder = System.getenv("PSYCHOTEZ_LIBRARY")?.let(::File); val ids = System.getenv("PSYCHOTEZ_IDS")?.split(',').orEmpty()
        assumeTrue("no real library here", folder != null && ids.isNotEmpty())
        val db = Room.databaseBuilder<ContentDatabase>(ApplicationProvider.getApplicationContext(), folder!!.resolve("content.db").path).setDriver(BundledSQLiteDriver()).build()
        val pictures = ContentPictures(db.library(), ImportFolders(folder))
        var shown by mutableStateOf<StoredQuestion?>(null); var answer by mutableStateOf<Answer>(Answer.Choice()); var mode by mutableStateOf(RenderMode.ANSWER)
        app.setContent {
            AssessForgeTheme(dark = mode == RenderMode.REVIEW) {
                CompositionLocalProvider(LocalFigures provides pictures) {
                    Surface(color = App.colors.background, contentColor = App.colors.ink) { Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { shown?.let { q -> QuestionPane(q.shared, q.body, q.item.type, answer, mode = mode, key = q.key.takeIf { mode == RenderMode.REVIEW }, task = q.task) } } }
                }
            }
        }
        for (id in ids) {
            val question = runBlocking { QuestionStore(db).load(id, Lang.ID) } ?: error("no question $id")
            for (m in RenderMode.entries) {
                mode = m; answer = question.key?.asAnswer().takeIf { m == RenderMode.REVIEW } ?: question.body.response.emptyAnswer(); shown = question
                repeat(6) { app.waitForIdle(); Thread.sleep(60) }
                Walker(app, "q-").picture(id.replace(':', '_') + "-" + m.name.take(1))
            }
        }
        db.close()
    }
}

/** The ten questionnaires with the person's own book. Skipped without a real library. Its pictures show the book, so they stay on this computer. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class RealPersonalityTest {
    private val folder = System.getenv("PSYCHOTEZ_LIBRARY")?.let(::File)
    private val book = object : ExternalResource() {
        override fun before() { assumeTrue("no real library here", folder != null); val app = ApplicationProvider.getApplicationContext<Application>(); folder!!.resolve("content.db").copyTo(app.noBackupFilesDir.resolve("content.db"), overwrite = true) }
    }
    private val first = Prepared(); private val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val order: RuleChain = RuleChain.outerRule(book).around(first).around(app)

    @Test fun everyItemIsComplete() = runBlocking {
        val store = first.parts.personality(); val stock = store.book.first()
        for (i in Instrument.entries) {
            assertEquals("$i", Book.READY, stock[i]); val items = store.items(i, Lang.ID); assertEquals("$i", Instrument.ITEMS, items.size)
            val options = when (i) { Instrument.P1, Instrument.P3, Instrument.P4, Instrument.P7 -> 4; Instrument.P8, Instrument.P9 -> 3; Instrument.P2 -> 5; Instrument.P10 -> 1; else -> 2 }
            items.forEachIndexed { n, item -> assertEquals("$i ${n + 1}", options, item.options.size); assertTrue("$i ${n + 1}", item.options.all { it.blocks.isNotEmpty() }); if (i == Instrument.P7) assertTrue("$i ${n + 1}", item.why.isNotEmpty() && item.stem.isNotEmpty()) }
        }
        assertTrue(store.formats.first().values.all { it }); for (f in PracticeFormat.entries) { val s = store.statements(f, Lang.ID); assertFalse("$f", s.own); assertTrue("$f", s.blocks.all { b -> b.size == (if (f == PracticeFormat.SOVA) 4 else 1) && b.all(String::isNotBlank) }) }
    }

    @Test fun pictures() {
        val walk = Walker(app, "real-"); walk.tapButton("Practise"); walk.tap("Personality and career fields")
        for (i in Instrument.entries) { walk.tap(ScoringData.current.name(i).of(Lang.EN)); walk.tapButton("Start"); walk.waitFor("1 of"); walk.picture("$i"); walk.back(); walk.back() }
        for (f in listOf("104 statements", "30 blocks")) { walk.tap(f); walk.tapButton("Start"); walk.waitFor("1 of"); walk.picture(f.take(3)); walk.back(); walk.tapButton("Leave and come back later") }
    }
}
