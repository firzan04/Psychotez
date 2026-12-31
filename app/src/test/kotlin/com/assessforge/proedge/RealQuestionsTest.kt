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
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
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
