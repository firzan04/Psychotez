package com.assessforge.proedge

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import java.io.File
import org.junit.rules.ExternalResource
import org.robolectric.Shadows

typealias AppRule<A> = AndroidComposeTestRule<ActivityScenarioRule<A>, A>

/** Walks through the app as a person does: finds a text, scrolls to it and taps. */
class Walker<A : ComponentActivity>(private val app: AppRule<A>, private val prefix: String = "", private val name: () -> String = { "" }) {
    /** Leaves a picture of the screen where a walk ended. */
    fun through(steps: Walker<A>.() -> Unit) = try { steps() } catch (error: Throwable) { runCatching { picture("failed-" + name()) }; throw error }

    fun waitFor(text: String, millis: Long = 20_000) = waitFor(hasText(text, substring = true), millis)
    fun waitFor(what: SemanticsMatcher, millis: Long = 20_000) = app.waitUntil(what.description, millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        if (app.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()) return@waitUntil true
        // Lists build only what is visible, so look further down as well.
        runCatching { app.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(what) }.isSuccess
    }

    fun tap(text: String) { waitFor(text); app.onAllNodesWithText(text, substring = true).onFirst().also { n -> runCatching { n.performScrollTo() } }.performClick(); app.waitForIdle() }
    /** A button with exactly this text, where the same word may stand elsewhere too. */
    fun tapButton(text: String) { val b = hasText(text) and hasClickAction() and isEnabled(); waitFor(b); app.onAllNodes(b).onFirst().also { n -> runCatching { n.performScrollTo() } }.performClick(); app.waitForIdle() }
    fun type(text: String) { app.onAllNodes(hasSetTextAction()).onFirst().performTextInput(text); app.waitForIdle() }
    fun sees(text: String) = app.onAllNodesWithText(text, substring = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    fun back() { app.runOnUiThread { app.activity.onBackPressedDispatcher.onBackPressed() }; app.waitForIdle() }

    fun picture(name: String) {
        app.waitForIdle()
        val folder = File(System.getProperty("screens.out")!!).apply { mkdirs() }
        val roots = app.onAllNodes(isRoot()); val top = roots[roots.fetchSemanticsNodes().lastIndex]
        val image = top.captureToImage().asAndroidBitmap()
        File(folder, "$prefix$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Fills in whatever the question on the screen asks for. */
    fun answerSomething() {
        val button = hasText("Check") and hasClickAction()
        fun ready() = app.onAllNodes(button and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        val key = hasContentDescription("1") and hasClickAction()
        if (app.onAllNodes(key).fetchSemanticsNodes().isNotEmpty()) app.onAllNodes(key).onFirst().performScrollTo().performClick()
        val picks = app.onAllNodes(isSelectable() and isEnabled()); var i = 0
        while (!ready()) { // rows of radio buttons and names to put in order need several taps
            val count = picks.fetchSemanticsNodes().size
            check(count > 0 && i < 12) { "cannot answer this question" }
            picks[(i++) % count].performScrollTo().performClick(); app.waitForIdle()
        }
    }
}

/** Lets a test show one part of a screen in an activity that the app itself does not have. */
object EmptyActivity : ExternalResource() {
    override fun before() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
    }
}
