package com.assessforge.proedge

import android.os.SystemClock
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.psychotez.engine.Tier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The daily plan as a person uses it, with invented questions whose right option ends with "right". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class TodayScreensTest {
    @get:Rule(order = 0) val first = Prepared { Invented.install(it); it.settings().reminder(null) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "t-") { test.methodName } }
    private val engine get() = first.parts.engine()
    private fun today() = runBlocking { engine.today.first() }
    private fun Walker<MainActivity>.icon(text: String) { waitFor(hasContentDescription(text) and hasClickAction()); app.onAllNodes(hasContentDescription(text) and hasClickAction()).onFirst().performClick(); app.waitForIdle() }

    /** Takes the right option of an invented question, and any option of another one. */
    private fun Walker<MainActivity>.choose(right: Boolean = true) { app.waitUntil(20_000) { app.onAllNodes(isSelectable() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }; if (right && sees(" right")) tap(" right") else app.onAllNodes(isSelectable() and isEnabled()).onFirst().performClick(); app.waitForIdle() }

    @Test fun aLightDayFromStartToEnd() = walk.through {
        waitFor("Find your starting level"); picture("today-new"); tapButton("Light"); waitFor("Light, 10 min"); tapButton("Start")
        val seen = mutableSetOf<String>(); var n = 0; val guard = 60
        while (!sees("All done!") && n++ < guard) {
            app.waitUntil(20_000) { listOf("Check", "I don't know", "Got it", "Skip", "All done!").any(::sees) }
            when {
                sees("All done!") -> break
                sees("A new kind:") -> { if (seen.add("example")) picture("example"); onward("Got it") }
                sees("Speed drill:") -> { if (seen.add("drill")) picture("drill"); onward("Skip") }
                else -> {
                    val at = today().plan.open.first(); SystemClock.sleep(20_000)
                    when (n % 6) {
                        1 -> { if (seen.add("question")) picture("question"); choose(); if (seen.add("chosen")) picture("chosen"); onward("Check"); waitFor("Next"); if (seen.add("right")) picture("right") }
                        2 -> { onward("I don't know"); waitFor("Next"); if (seen.add("unknown")) picture("unknown") }
                        3 -> { val old = words(); icon("Report a problem"); picture("report"); tapButton("Report it"); app.waitUntil(20_000) { words() != old }; val now = today().plan.open.first(); assertEquals("the place in the plan stays", at.id, now.id); continue }
                        else -> { choose(); if (n % 6 == 4) tapButton("Just guessing"); onward("Check"); waitFor("Next") }
                    }
                    onward("Next")
                }
            }
        }
        waitFor("All done!"); picture("finished"); assertTrue(today().done); tapButton("Back"); waitFor("Done for today"); waitFor("1 day in a row"); picture("today-done")
        tap("1 day in a row"); waitFor("Longest"); picture("calendar"); back()
        tapButton("Results"); tap("Kinds of questions"); waitFor("still new"); picture("skills"); back(); tap("History"); waitFor("Daily practice"); picture("history"); tap("Daily practice"); waitFor("Did not count"); picture("sitting")
    }

    @Test fun drillAndBlocks() = walk.through {
        waitFor("Today's plan"); tapButton("Bold"); waitFor("Bold, 60 min"); tapButton("Start")
        fun skipTo(text: String) { repeat(120) { app.waitUntil(20_000) { listOf("I don't know", "Got it", "Skip", "Enough", "Time is up").any(::sees) }; if (sees(text)) return; if (sees("Time is up")) onward("Next") else if (sees("A new kind:")) onward("Got it") else if (sees("Skip")) onward("Skip") else { onward("I don't know"); onward("Next") } } }
        skipTo("Speed drill:"); tapButton("Start"); Thread.sleep(300); picture("drill-run")
        skipTo("Choose one."); picture("block")
    }

    @Test fun trainingSettings() = walk.through {
        icon("Training settings"); waitFor("Daily tier"); picture("training"); tap("Bold"); waitFor("What the time goes to"); picture("training-2"); waitFor("The smallest tier"); picture("training-3")
        assertEquals(Tier.BOLD, runBlocking { engine.rule() }.tier); back(); waitFor("Today's plan")
    }

    @Test fun aTestPlanWithTwoZones() = walk.through {
        tapButton("Results"); tapButton("Choose a position"); waitFor("Field of work"); tap("Set it in the test plan"); waitFor("Your test"); picture("exam-new"); type("Morning test")
        for (part in listOf("Interactive numerical", "Interactive deductive")) { tap("Add a part"); tap(part); app.waitForIdle() }
        picture("exam-parts"); tap("Time zone: "); picture("exam-zone"); tap("Asia/Jayapura"); tapButton("Save"); waitFor("Field of work"); tapButton("Today"); waitFor("days to go"); picture("today-exam")
        val plan = runBlocking { engine.exams.first() }.single(); assertEquals("Asia/Jayapura", plan.zone); assertEquals(2, runBlocking { engine.examParts(plan.planId) }.size); assertNotNull(runBlocking { engine.standing() }.target?.exam)
        tap("Morning test"); waitFor("Your test"); icon("Delete"); tapButton("Delete"); waitFor("Today's plan"); assertTrue(runBlocking { engine.exams.first() }.isEmpty())
    }

    @Test fun aCheckAndItsResult() = walk.through {
        tap("Start: "); waitFor("6 questions"); picture("check-rules"); tapButton("Start the Check")
        for (i in 1..6) { waitFor("$i/6"); if (i == 1) picture("check-question"); SystemClock.sleep(15_000); choose(i % 3 != 0); tapButton("Next") }
        waitFor("Likely between"); picture("check-result"); tapButton("See the answers"); waitFor("Right"); picture("check-answers"); back(); tap("Next part:"); waitFor("6 questions"); back()
        waitFor("Today's plan"); tapButton("Results"); waitFor("Measured"); picture("results")
    }

    @Test fun positionLayoutAndEngine() = walk.through {
        tapButton("Results"); waitFor("No position yet"); picture("results-empty"); tapButton("Choose a position"); waitFor("Field of work"); tap("No position"); waitFor("Petroleum"); picture("position-pick"); tap("Petroleum"); waitFor("Show the weight"); picture("position"); tap("Show the weight"); picture("position-weights")
        tap("Set the layout"); waitFor("Use this example"); picture("layout-examples"); tapButton("Use this example"); waitFor("Part 1"); picture("layout"); tapButton("Save"); waitFor("Change the layout"); picture("position-layout"); back(); waitFor("Not enough evidence"); picture("results-position")
        tap("Are the estimates honest?"); waitFor("Prediction and reality"); picture("engine")
    }

    @Test fun tabsAndRestart() = walk.through {
        tapButton("Practise"); waitFor("Short practice"); picture("tab-practise"); tapButton("More"); waitFor("Open library"); picture("tab-more"); tap("Open library"); waitFor("questions ready")
        tapButton("Results"); waitFor("Abilities"); tapButton("More"); waitFor("questions ready")                                          // the tab comes back where it was
        tapButton("More"); waitFor("Open Asset Studio"); tapButton("Today"); waitFor("Today's plan")
        tapButton("Practise"); waitFor("Short practice"); back(); waitFor("Today's plan"); tapButton("Results"); waitFor("Abilities"); app.activityRule.scenario.recreate(); waitFor("Abilities"); assertTrue(app.onAllNodes(hasText("Results") and isSelected()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun anOpenPackWaitsOnToday() = walk.through {
        tapButton("Practise"); waitFor("Short practice"); tap("Turned shapes"); tapButton("Start"); tapButton("Start"); waitFor(hasContentDescription("Flag this question"), 6_000); back(); picture("leave"); tapButton("Leave and come back later"); waitFor("How to practise"); back(); waitFor("Short practice"); tapButton("Today"); waitFor("Not finished yet"); picture("today-open"); tapButton("Continue"); waitFor(hasContentDescription("Flag this question"), 6_000)
    }

    @Test fun skillsPack() = walk.through {
        tapButton("Results"); tap("Kinds of questions"); waitFor("True, false"); picture("skills-new"); tap("Practise this kind"); waitFor("How to practise"); picture("skills-pack"); tapButton("Start"); tapButton("Start"); waitFor(hasContentDescription("Flag this question"), 6_000); picture("skills-pack-run")
    }
}

/** Questions of one section are practice too: they count for the day and stand in the history. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class FreePracticeTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app, "f-") { "free" } }

    @Test fun aSection() = walk.through {
        tapButton("More"); tap("Open library"); tap("questions ready"); tap("Practise this section")
        for (i in 1..3) { waitFor("Question $i of 3"); SystemClock.sleep(30_000); answerSomething(); onward("Check"); onward(if (i < 3) "Next" else "See your result") }
        waitFor("of 3 right"); picture("end"); back(); tapButton("Results"); tap("History"); waitFor("Free practice"); waitFor("3 questions"); picture("history")
        assertEquals(90, runBlocking { first.parts.engine().today.first() }.credit)
    }
}

/** The first start: every step can be skipped, and what was chosen is kept. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class FirstStartTest {
    @get:Rule(order = 0) val first = Prepared(started = false) { Invented.install(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app, "s-") { "start" } }

    @Test fun allSteps() = walk.through {
        for (i in 1..6) { waitFor("Step $i of 6"); picture("step$i"); if (i == 3) tap("Light"); if (i == 4) { tap("Choose a position"); tap("Accounting") }; if (i < 6) tapButton("Next") }
        tapButton("Start practising"); waitFor("Today's plan"); picture("today"); assertTrue(runBlocking { first.parts.settings().now() }.started); assertEquals(Tier.LIGHT, runBlocking { first.parts.engine().today.first() }.plan.tier)
    }
    @Test fun skipped() = walk.through { waitFor("Step 1 of 6"); tapButton("Skip"); waitFor("Today's plan"); app.activityRule.scenario.recreate(); waitFor("Today's plan") }
}

/** The narrowest space: a small phone, Indonesian, the largest text, at night. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargeTodayTest {
    @get:Rule(order = 0) val first = Prepared { Invented.install(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "tl-") { test.methodName } }

    @Test fun today() = walk.through { waitFor("Hari ini"); picture("today"); waitFor("Ukur kemampuan awal"); picture("today-2"); tap("Beresin paket"); waitFor("Terpanjang"); picture("calendar") }
    @Test fun daily() = walk.through {
        waitFor("Hari ini"); tapButton("Mulai"); waitFor("Jenis baru"); picture("daily-example"); while (sees("Jenis baru")) onward("Sudah paham"); picture("daily-question"); onward("Nggak tahu"); picture("daily-answer"); app.activityRule.scenario.recreate(); waitFor("Lanjut"); picture("daily-again")
    }
    @Test fun check() = walk.through { tap("Mulai: "); waitFor("6 soal"); picture("check-rules"); tap("Mulai Check"); waitFor("1/6"); picture("check-question"); back(); waitFor("30 menit"); picture("check-leave") }
    @Test fun results() = walk.through { tapButton("Hasil"); waitFor("Kemampuan"); picture("results"); tapButton("Pilih posisi"); waitFor("Bidang kerja"); picture("position"); tap("Atur susunan"); waitFor("Talentics"); tap("Pakai contoh"); waitFor("Bagian 1"); picture("layout") }
    @Test fun training() = walk.through { tapButton("Lainnya"); picture("more"); tap("Buka setelan"); picture("training"); waitFor("streak"); picture("training-2") }
    @Test fun exam() = walk.through { tapButton("Hasil"); tapButton("Pilih posisi"); tap("Atur di rencana"); waitFor("Tes kamu"); picture("exam"); tap("Tambah bagian"); picture("exam-part") }
}
