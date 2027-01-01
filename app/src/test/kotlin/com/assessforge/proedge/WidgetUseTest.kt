package com.assessforge.proedge

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.assessforge.proedge.feature.widget.ClockReceiver
import com.assessforge.proedge.feature.widget.StreakReceiver
import com.assessforge.proedge.feature.widget.TodayReceiver
import com.assessforge.proedge.feature.widget.WeekReceiver
import com.assessforge.proedge.feature.widget.WidgetFile
import com.assessforge.proedge.feature.widget.WidgetTap
import com.assessforge.proedge.feature.widget.Widgets
import id.psychotez.engine.Tier
import id.psychotez.progress.ExamPlanRow
import id.psychotez.widget.WidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** From a tap on a widget into the app, and from the app back into the widget. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class WidgetUseTest {
    @get:Rule(order = 0) val first = Prepared { worksAtOnce(); Invented.install(it); it.settings().reminder(null) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "w-") { test.methodName } }
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val engine get() = first.parts.engine()
    private val manager = AppWidgetManager.getInstance(context)
    private fun today() = runBlocking { engine.today.first() }
    private fun tap(t: WidgetTap) { app.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(app.activity, t.intent(context)) }; app.waitForIdle() }
    /** Puts all three on the home screen, and tells them so as Android does. */
    private fun place(): List<Int> = listOf(StreakReceiver::class.java, TodayReceiver::class.java, WeekReceiver::class.java).map { c ->
        val id = ++placed; val name = ComponentName(context, c); val info = AppWidgetProviderInfo().apply { provider = name; minWidth = 1_000; minHeight = 700 }; Shadows.shadowOf(manager).run { addInstalledProvider(info); addBoundWidget(id, info) }
        context.sendBroadcast(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(name).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id))); id
    }
    /** The daily session has no tabs, and something to answer, to read or to skip. */
    private fun question() = walk.until("the daily session") { !walk.sees("Results") && listOf("I don't know", "Got it", "Skip").any(walk::sees) }
    /** Glance remembers a widget by its number for as long as the process runs, so no two tests may use the same one. */
    private companion object { var placed = 0 }
    private fun file(): WidgetState? = runBlocking { WidgetFile.read(context) }

    @Test fun aButtonChoosesTheTierAndStarts() = walk.through {
        waitFor("Today's plan"); tap(WidgetTap.BOLD); until("the other tier") { today().plan.tier == Tier.BOLD }; question()
        // In the middle of a session another button only brings the app back, and nothing changes.
        tap(WidgetTap.LIGHT); pass(1); assertEquals(Tier.BOLD, today().plan.tier); assertFalse(sees("Today's plan")); back(); waitFor("Today's plan")
        tapButton("Results"); waitFor("Abilities"); tap(WidgetTap.TODAY); waitFor("Today's plan")
        tapButton("More"); waitFor("Open library"); tap(WidgetTap.CONTINUE); question(); back(); waitFor("Today's plan"); tap(WidgetTap.MORE); waitFor("Short practice"); back(); waitFor("Today's plan")
    }

    @Test fun openWorkComesFirst() = walk.through {
        tapButton("Practise"); waitFor("Short practice"); tap("Turned shapes"); tapButton("Start"); tapButton("Start"); waitFor(hasContentDescription("Flag this question"), 6_000); val tier = today().plan.tier
        back(); tapButton("Leave and come back later"); waitFor("How to practise"); back(); tapButton("Today"); waitFor("Today's plan"); tap(if (tier == Tier.BOLD) WidgetTap.LIGHT else WidgetTap.BOLD)
        waitFor(hasContentDescription("Flag this question"), 6_000); assertEquals("the plan stays as it was", tier, today().plan.tier)
    }

    @Test fun theWidgetsFollowTheSession() = walk.through {
        waitFor("Today's plan"); assertNull("nobody keeps the file without a widget", file()); val ids = place(); assertTrue(first.parts.widgets().placed()); tap(WidgetTap.LIGHT); question(); while (true) { until("the next part") { listOf("I don't know", "Got it", "Skip").any(::sees) }; if (sees("Got it")) onward("Got it") else if (sees("Skip")) onward("Skip") else break }
        app.onAllNodes(isSelectable() and isEnabled()).onFirst().performClick(); SystemClock.sleep(25_000); tapButton("Check"); waitFor("Next"); back(); waitFor("Today's plan")
        until("the file") { file()?.let { it.creditSeconds > 0 && it.canResume && it.minutes.size == 7 } == true }; assertEquals(engine.let { runBlocking { it.widget("en") } }, file())
        until("the day after") { WorkManager.getInstance(context).getWorkInfosForUniqueWork(Widgets.WORK).get().any { it.state == WorkInfo.State.ENQUEUED } }
        until("all three drawn") { ids.all { id -> Shadows.shadowOf(manager).getViewFor(id)?.let(::words)?.any { "day" in it || "minutes" in it } == true } }
    }
    private fun words(v: android.view.View): List<String> = if (v is TextView) listOf(v.text.toString()) else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { words(v.getChildAt(it)) } else emptyList()

    @Test fun nothingPrivateInTheFile() {
        val now = System.currentTimeMillis(); runBlocking { engine.saveExam(ExamPlanRow("x", "Secret title", now + 12 * 86_400_000L, now + 13 * 86_400_000L, "Asia/Jakarta", oneSitting = true, clusterCode = "PET", resultAsked = false, updatedAt = now), emptyList()) }
        // The widgets draw on the thread of the screen, so this one must not stand still on it.
        place(); val drawn = CoroutineScope(Dispatchers.IO).launch { first.parts.widgets().show() }; walk.until("the widgets") { drawn.isCompleted }; val text = WidgetFile.place(context).readBytes().decodeToString()
        assertTrue(text, "examOpensAt" in text); for (word in listOf("Secret", "title", "PET", "rating", "score")) assertFalse(word, word in text); assertEquals(12, file()!!.daysToExam(java.time.Instant.ofEpochMilli(now)))
    }

    @Test fun anotherClockAsksForANewDay() {
        place(); context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED).setComponent(ComponentName(context, ClockReceiver::class.java))); walk.until("the new file") { file() != null }
        assertNotNull(file()); assertNull("only from a widget", WidgetTap.read(Intent(Intent.ACTION_MAIN).putExtra("tap", "LIGHT")))
        assertNull("not again from the recent apps", WidgetTap.read(WidgetTap.LIGHT.intent(context).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }
}
