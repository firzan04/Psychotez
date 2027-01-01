package com.assessforge.proedge

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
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
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource
import org.robolectric.Shadows

typealias AppRule<A> = AndroidComposeTestRule<ActivityScenarioRule<A>, A>

/** Walks through the app as a person does: finds a text, scrolls to it and taps. */
class Walker<A : ComponentActivity>(private val app: AppRule<A>, private val prefix: String = "", private val name: () -> String = { "" }) {
    /** Leaves a picture of the screen where a walk ended, and says what stood there. */
    fun through(steps: Walker<A>.() -> Unit) = try { steps() } catch (error: Throwable) { System.err.println("${name()}: ${error.message?.take(300)} ${error.stackTrace.filter { it.className.startsWith("com.assessforge") }.take(3)}"); runCatching { picture("failed-" + name()) }
        throw AssertionError("${error.message?.take(300)} On the screen: ${runCatching { words() }.getOrNull()?.joinToString(" | ")?.take(900)}", error) // on GitHub there is no picture to look at
    }

    fun waitFor(text: String, millis: Long = 20_000) = waitFor(hasText(text, substring = true), millis)
    fun waitFor(what: SemanticsMatcher, millis: Long = 20_000) = app.waitUntil(what.description, millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        if (app.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()) return@waitUntil true
        tapAgain()
        // Lists build only what is visible, so look further down as well.
        val lists = app.onAllNodes(hasScrollToNodeAction()); val dialog = app.onAllNodes(isRoot()).fetchSemanticsNodes().size > 1
        runCatching { (if (dialog) lists.onLast() else lists.onFirst()).performScrollToNode(what) }.isSuccess
    }

    private var tapped: Pair<SemanticsMatcher, Long>? = null
    /** On a busy computer a row can move away under a tap. Who sees nothing happen taps once more, and the test report tells. */
    private fun tapAgain() {
        val (what, at) = tapped ?: return
        if (System.nanoTime() - at < 8_000_000_000) return
        tapped = null; System.err.println("${name()}: nothing came after a tap on ${what.description}, so it is tapped once more")
        runCatching { app.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(what) }; runCatching { touch(what) }
    }

    /** Waits for something that is not a text on the screen. */
    fun until(what: String, met: () -> Boolean) = app.waitUntil(what, 20_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); met() }

    /** Lets the clock of the phone run, and that of the screen with it. */
    fun pass(seconds: Int) = repeat(seconds * 5) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); app.mainClock.advanceTimeBy(200) }

    fun tap(text: String) = press(hasText(text, substring = true))
    /** A button with exactly this text, where the same word may stand elsewhere too. */
    fun tapButton(text: String) = press(hasText(text) and hasClickAction() and isEnabled())
    fun press(what: SemanticsMatcher) {
        tapped = null; waitFor(what); touch(what); tapped = what to System.nanoTime()
    }
    private fun touch(what: SemanticsMatcher) {
        val node = app.onAllNodes(what).onFirst(); runCatching { node.performScrollTo() }
        // A list also holds rows that are ready but not on the screen yet.
        if (runCatching { node.assertIsDisplayed() }.isFailure) runCatching { app.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(what) }
        node.performClick(); app.waitForIdle()
    }
    fun words() = app.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes(atLeastOneRootRequired = false).map { it.config[SemanticsProperties.Text].joinToString("") }.filterNot { it.matches(Regex("[0-9:]+")) }
    /** Presses a button and waits for what it leads to, where the same button may also stand on the next page. */
    fun onward(text: String) { val before = words(); tapButton(text); app.waitUntil("something new after '$text'", 20_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); words() != before } }
    fun type(text: String) { waitFor(hasSetTextAction()); app.onAllNodes(hasSetTextAction()).onFirst().performTextInput(text); app.waitForIdle() }
    fun sees(text: String) = app.onAllNodesWithText(text, substring = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    fun back() { app.runOnUiThread { app.activity.onBackPressedDispatcher.onBackPressed() }; app.waitForIdle() }

    fun picture(name: String) {
        app.waitForIdle()
        val folder = File(System.getProperty("screens.out")!!).apply { mkdirs() }
        val roots = app.onAllNodes(isRoot()); val all = roots.fetchSemanticsNodes()
        // Robolectric takes the picture of a dialog from the window behind it, so the dialog draws itself.
        val image = if (all.size == 1) roots[0].captureToImage().asAndroidBitmap() else app.runOnUiThread<Bitmap> { val view = (all.last().root as ViewRootForTest).view.rootView; createBitmap(view.width, view.height).also { view.draw(Canvas(it)) } }
        File(folder, "$prefix$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Fills in whatever the question on the screen asks for. */
    fun answerSomething(check: String = "Check") {
        val button = hasText(check) and hasClickAction()
        fun ready() = app.onAllNodes(button and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        val key = hasContentDescription("1") and hasClickAction()
        // The heading of a question is there before the question itself.
        until("something to answer with") { app.onAllNodes(key or (isSelectable() and isEnabled())).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        if (app.onAllNodes(key).fetchSemanticsNodes().isNotEmpty()) app.onAllNodes(key).onFirst().performScrollTo().performClick()
        val picks = app.onAllNodes(isSelectable() and isEnabled()); var i = 0
        while (!ready()) { // rows of radio buttons and names to put in order need several taps
            val count = picks.fetchSemanticsNodes().size
            check(count > 0 && i < 12) { "cannot answer this question" }
            picks[(i++) % count].performScrollTo().performClick(); app.waitForIdle()
        }
    }
}

/** Puts the app in order before its first screen opens: the first steps are done, and whatever [prepare] adds. */
class Prepared(private val started: Boolean = true, private val prepare: suspend (TestParts) -> Unit = {}) : ExternalResource() {
    val parts: TestParts by lazy { EntryPointAccessors.fromApplication(ApplicationProvider.getApplicationContext<Application>(), TestParts::class.java) }
    // The app puts its samples in by itself, but on a busy computer that can take longer than a walk waits for them.
    override fun before() = runBlocking { parts.demo().install(); if (started) parts.settings().started(); prepare(parts) }
}

/** Lets a test show one part of a screen in an activity that the app itself does not have. */
object EmptyActivity : ExternalResource() {
    override fun before() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
    }
}
