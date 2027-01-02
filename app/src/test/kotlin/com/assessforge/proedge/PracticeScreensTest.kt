package com.assessforge.proedge

import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasScrollToNodeAction
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Opens every kind of pack as a person does, and leaves a picture of each. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class PracticeScreensTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "p-") { test.methodName } }

    private fun Walker<MainActivity>.open(title: String, name: String, training: Boolean = false) {
        tapButton("Practise"); waitFor("Short practice"); tap(title); waitFor("Start"); picture("$name-brief")
        if (training) tap("Training")
        tapButton("Start")
    }
    private fun Walker<MainActivity>.question(title: String, name: String) { open(title, name); waitFor("Start"); tapButton("Start"); app.waitForIdle(); waitFor(hasContentDescription("Flag this question"), 6_000); picture("$name-run") }

    @Test fun list() = walk.through { tapButton("Practise"); waitFor("Short practice"); picture("list") }
    @Test fun codes() = walk.through { question("Same or different", "compare") }
    @Test fun inbox5() = walk.through { question("Inbox, 5 messages", "triage") }
    @Test fun turned() = walk.through { question("Turned shapes", "turn") }
    @Test fun paper() = walk.through { question("Folded paper", "paper") }
    @Test fun nets() = walk.through { question("Cube nets", "net") }
    @Test fun logic() = walk.through { question("Logic boards", "logic") }
    @Test fun english() = walk.through { tapButton("Practise"); waitFor("Short practice"); tap("English, 60 questions"); waitFor("sound check"); picture("english-brief") }
    @Test fun charts() = walk.through { question("Interactive numerical", "charts") }
    @Test fun schedules() = walk.through { question("Interactive deductive", "schedules") }
    @Test fun chains() = walk.through { question("Interactive inductive", "chains") }
    @Test fun tabs() = walk.through { question("Numerical with tabs", "tabs") }
    @Test fun gaps() = walk.through { question("Gap fill", "gaps") }
    @Test fun switch() = walk.through { question("Switch", "switch") }
    @Test fun digit() = walk.through { question("Digit", "digit") }
    @Test fun grid() = walk.through { question("Grid", "grid") }
    @Test fun motion() = walk.through { question("Motion", "motion") }
    @Test fun code() = walk.through {
        question("Coding test", "code"); fun sql() = app.onAllNodes(hasText("Run") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        for (i in 2..4) if (!sql()) { SystemClock.sleep(600); tapButton("Next"); waitFor("$i/4") }
        if (!sql()) return@through // four JavaScript tasks, and no engine for them outside a phone
        waitFor("Hide the tables"); Thread.sleep(700); picture("code-tables"); type("SELECT name, COUNT(*) AS n\nFROM sqlite_master GROUP BY name"); tapButton("Run"); waitFor("Rows:"); picture("code-rows")
    }
    @Test fun codeRead() = walk.through { question("Reading code", "read") }
    @Test fun tapGrid() = walk.through { open("Tap the numbers", "tap"); waitFor("Sheet 1"); picture("tap-run"); back(); tapButton("End it and see the result"); waitFor("Once more"); picture("tap-result") }
    @Test fun sheet() = walk.through { open("Number sheet, 45 columns", "sheet"); waitFor("Column 1"); repeat(12) { tapButton("5") }; picture("sheet-run"); back(); tapButton("End it and see the result"); waitFor("Once more"); picture("sheet-result") }
    @Test fun etray() = walk.through { open("Emails at work", "etray"); waitFor(hasContentDescription("Diary")); picture("etray-run"); app.onAllNodes(hasContentDescription("Diary")).onFirst().performClick(); picture("etray-diary") }
    @Test fun games() = walk.through { for (i in 0..11) game("Twelve games", i, "a") }
    @Test fun tasks() = walk.through { for (i in 0..8) game("Nine tasks", i, "b") }
    private fun Walker<MainActivity>.game(pack: String, at: Int, name: String) {
        if (at == 0) tapButton("Practise"); waitFor("Short practice"); tap(pack); tapButton("Start"); waitFor("Skip")
        repeat(at) { tapButton("Skip this game") }; picture("game-$name$at-intro"); tapButton("Start"); Thread.sleep(900); picture("game-$name$at")
        back(); tapButton("End it and see the result"); waitFor("Once more"); picture("game-$name$at-result"); back(); back(); app.waitUntil(5_000) { !sees("How to practise") }
    }
    @Test fun wholeRun() = walk.through {
        question("Inbox, 5 messages", "triage")
        for (i in 1..4) { waitFor("$i/4"); SystemClock.sleep(600); app.onAllNodes(isSelectable()).onFirst().performClick(); picture("triage-$i"); tapButton("Next") }
        waitFor("1/1"); SystemClock.sleep(600); app.onAllNodes(isSelectable()).onFirst().performClick(); picture("diary"); tapButton("Finish")
        waitFor("Once more"); picture("triage-result"); tap("1.1"); picture("triage-review")
    }
    @Test fun training() = walk.through { open("Turned shapes", "turn2", training = true); tapButton("Start"); waitFor(hasContentDescription("Flag this question"), 6_000); repeat(5) { app.onAllNodes(hasClickAction() and hasContentDescription("Figure ${it + 1}", substring = true)).onFirst().performClick() }; tapButton("Check"); picture("turn-checked") }
    @Test fun forms() = walk.through {
        tapButton("Practise"); waitFor("Short practice"); tap("Application forms"); waitFor("Workday"); picture("forms"); tapButton("Start"); waitFor("How to apply"); picture("form-1")
        tapButton("Save and continue"); picture("form-error"); tap("Attach the example CV"); tapButton("Save and continue"); waitFor("My Information"); picture("form-2")
    }
    @Test fun brokenData() = walk.through {
        tapButton("Practise"); waitFor("Short practice"); tap("Application forms"); waitFor("BrassRing"); app.onAllNodes(hasText("Start") and hasClickAction()).onLast().performClick(); picture("form-brass")
    }
    @Test fun cv() = walk.through { tapButton("Practise"); waitFor("Short practice"); tap("Application forms"); tap("CV text check"); tap("Use the example CV"); picture("cv"); tapButton("Check"); waitFor("What the check found"); app.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("hints, not a score", substring = true)); picture("cv-result") }
    @Test fun editor() = walk.through { tapButton("Practise"); waitFor("Short practice"); tap("Same or different"); waitFor("How to practise"); app.onAllNodes(hasContentDescription("Make a copy to change")).onFirst().performClick(); picture("editor") }
}

/** The narrowest space: a small phone, Indonesian, the largest text, at night. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargePracticeTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "pl-") { test.methodName } }
    private fun Walker<MainActivity>.open(title: String, name: String) { tapButton("Latihan"); waitFor("Latihan singkat"); tap(title); waitFor(hasText("Mulai")); picture("$name-brief"); tapButton("Mulai") }
    private fun Walker<MainActivity>.question(title: String, name: String) { open(title, name); waitFor("Mulai"); tapButton("Mulai"); app.waitForIdle(); waitFor(hasContentDescription("Tandai", substring = true), 6_000); picture("$name-run") }

    @Test fun list() = walk.through { tapButton("Latihan"); waitFor("Latihan singkat"); picture("list") }
    @Test fun triage() = walk.through { question("Kotak masuk, 5", "triage") }
    @Test fun turned() = walk.through { question("Putar bentuk", "turn") }
    @Test fun paper() = walk.through { question("Lipat kertas", "paper") }
    @Test fun schedules() = walk.through { question("Deduktif interaktif", "schedules") }
    @Test fun motion() = walk.through { question("Motion", "motion") }
    @Test fun code() = walk.through { question("Tes koding", "code") }
    @Test fun tapGrid() = walk.through { open("Ketuk angka", "tap"); waitFor("Lembar 1"); picture("tap-run") }
    @Test fun sheet() = walk.through { open("45 kolom", "sheet"); waitFor("Kolom 1"); picture("sheet-run") }
    @Test fun etray() = walk.through { open("Surel di kantor", "etray"); waitFor(hasContentDescription("Jadwal")); picture("etray-run") }
    @Test fun games() = walk.through { open("Dua belas", "games"); waitFor("Balon"); picture("game-intro"); tapButton("Mulai"); picture("game") }
    @Test fun forms() = walk.through { tapButton("Latihan"); waitFor("Latihan singkat"); tap("Formulir lamaran"); waitFor("Workday"); picture("forms"); tapButton("Mulai isi"); waitFor("Cara melamar"); picture("form") }
}
