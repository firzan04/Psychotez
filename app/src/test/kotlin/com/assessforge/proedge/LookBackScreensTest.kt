package com.assessforge.proedge

import android.app.Application
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.engine.CheckWork
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Lang
import id.psychotez.content.model.asAnswer
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Tier
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.Phase
import id.psychotez.pack.Question
import id.psychotez.pack.RunMode
import id.psychotez.pack.Source
import id.psychotez.progress.MistakeRow
import id.psychotez.review.Mistake
import id.psychotez.review.Mistakes
import id.psychotez.review.TagSource
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ten days of invented practice and two tests, before the app opens. */
internal suspend fun tenDays(parts: TestParts) {
    val context = ApplicationProvider.getApplicationContext<Application>(); Invented.install(parts); parts.settings().reminder(null); val luck = Random(5)
    val clock = object : SessionClock { var time = System.currentTimeMillis() / 86_400_000 * 86_400_000 - 10 * 86_400_000L + 3 * 3_600_000; override fun elapsed() = time; override fun wall() = time; override val bootCount = 1 }
    val engine = EngineStore(parts.progress(), parts.content(), parts.feeder(), parts.loader(), clock, parts.settings(), CoroutineScope(Dispatchers.Default))
    fun Question.answer(right: Boolean): Answer? = if (right) key!!.asAnswer() else (key as? AnswerKey.Choice)?.let { k -> Answer.Choice(listOf("ABCDE".map { "$it" }.first { it !in k.ids })) }
    suspend fun check(d: AbilityDomain, p: Double) { val id = engine.startCheck(d, placement = false, slotId = null); var w = engine.checkWork(id, Lang.EN); while (w is CheckWork.Ask) { clock.time += 20_000; engine.answerCheck(w, w.question.answer(luck.nextDouble() < p), 20_000, false, Lang.EN, UUID.randomUUID().toString()); w = engine.checkWork(id, Lang.EN) } }
    for (d in 0 until 10) {
        engine.refresh(); engine.today.first(); if (d == 4) { clock.time += 86_400_000; continue }; engine.chooseTier(if (d % 4 == 3) Tier.MEDIUM else Tier.LIGHT); var n = 0
        while (true) { check(n++ < 200); when (val w = engine.next(Lang.EN) ?: break) {
            is Work.Ask -> { val ms = luck.nextLong(12_000, 50_000); clock.time += ms; engine.answer(w, w.question.answer(luck.nextDouble() < 0.78), ms, guessed = false, aided = false, broken = false, lang = Lang.EN, id = UUID.randomUUID().toString()) }
            is Work.Example -> { clock.time += 30_000; engine.exampleRead(w.slot.id, 30_000) }
            is Work.Drill -> { clock.time += 60_000; engine.drillDone(w.slot.id, w.slot.ref, 20, 2, 2, 60_000) }
            else -> engine.skip(w.slot.id)
        } }
        if (d == 1) check(AbilityDomain.NUM, 0.8); if (d == 3) check(AbilityDomain.VER, 0.55); if (d == 6) check(AbilityDomain.SPA, 0.7)
        if (d == 2 || d == 8) {
            val store = RunStore(parts.progress(), PracticeContent(context), parts.feeder(), parts.loader(), clock, CoroutineScope(Dispatchers.Default), engine); val pack = Pack("made-20", title = Both("Tes buatan", "Made test"), clock = ClockKind.ITEM, sections = listOf(PackSection(Both("Bagian", "Part"), count = 20, secondsFirst = 40, secondsNext = 40, source = listOf(Source(skills = listOf("num.percent", "ver.analogy"))))))
            val run = store.open(store.start(pack, RunMode.TRAINING, 1.5, Lang.EN))!!; run.begin(); var i = 0
            while (run.state.value.phase != Phase.FINISHED) { if (run.state.value.phase == Phase.CHECKED) { run.next(); continue }; val at = run.state.value.at; clock.time += if (at % 7 == 3) 90_000 else 15_000 + at * 1_500L; val q = run.question(0, at)!!; val good = at % 5 != 2 && (d == 8 || at % 3 != 1); q.answer(good)?.let(run::answer) ?: run.answer(q.key!!.asAnswer()!!); run.submit(); i++ }
        }
        clock.time = (clock.time / 86_400_000 + 1) * 86_400_000 + 3 * 3_600_000
    }
    // Whether the rules find a kind of mistake depends on the questions of the day, and a next step needs one.
    parts.progress().review().let { dao -> val wrong = dao.unexamined(0, Mistakes.VERSION).last(); dao.saveTags(listOf(MistakeRow(wrong.sessionId, wrong.position, Mistake.IGNORED_FIRST_MATCH_RULE, TagSource.USER, clock.time))) }
}

/** Looking back at results: one test, all trends, kinds of mistakes and own notes. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class LookBackScreensTest {
    @get:Rule(order = 0) val first = Prepared { tenDays(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "r-") { test.methodName } }

    /** After the third finished day, and only until the first answer. */
    @Test fun theWidgetIsOfferedOnce() = walk.through {
        waitFor("Today on your home screen"); picture("widget-offer"); tapButton("Add the widget"); waitFor("Did your phone not ask anything?"); waitFor("3. Drag one"); picture("widget-steps"); assertFalse(sees("Today on your home screen")); tapButton("Got it")
        tapButton("Results"); waitFor("Abilities"); tapButton("Today"); waitFor("Today's plan"); runCatching { waitFor("Today on your home screen", 2_000) }.onSuccess { error("offered twice") }
    }

    @Test fun aResultToItsNotes() = walk.through {
        tapButton("Results"); tap("All practice, tests and Checks"); waitFor("Made test · test 2"); picture("history"); tapButton("Tests"); waitFor("Made test · test 1"); assertFalse(sees("Daily practice, ")); tap("Made test · test 2")
        waitFor("Practise the wrong ones again"); picture("result"); waitFor("Compared with last time"); picture("result-2"); waitFor("Time for each question"); waitFor("Not learned yet"); picture("result-time"); tap("Right, but slow"); picture("result-cell")
        waitFor("Kinds of questions"); picture("result-kinds"); waitFor(hasContentDescription("over your last 2 sessions", substring = true)); picture("result-sessions")
    }

    @Test fun aWrongAnswer() = walk.through {
        tapButton("Results"); tap("All practice, tests and Checks"); tap("Made test · test 2"); waitFor("All questions"); app.onAllNodes(hasText("Wrong", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitFor("What went wrong?"); picture("wrong"); tapButton("Add a kind of mistake"); tapButton("Wrong row or year"); waitFor("Wrong row or year"); tapButton("Close the list"); picture("wrong-tagged")
        tapButton("Write down the trick"); waitFor("What is the trick"); type("Take ten percent first, then count up."); picture("note-write"); tapButton("Save"); waitFor("Open the question"); picture("note"); tapButton("Open the question"); waitFor("What went wrong?"); waitFor("Write down the trick"); back(); waitFor("Your trick"); back()
        waitFor("What went wrong?"); back(); waitFor("Kinds of mistakes"); picture("result-mistakes"); back(); back(); tap("What goes wrong most often"); waitFor("Wrong row or year"); picture("mistakes"); tap("Wrong row or year"); waitFor("Start"); picture("drill")
    }

    @Test fun trends() = walk.through {
        tapButton("Results"); tap("Minutes, Checks, speed"); waitFor("Minutes per day"); picture("trends"); waitFor("Kinds of questions kept up"); picture("trends-2"); waitFor("Right answers in practice"); picture("trends-3"); waitFor("Your next step"); picture("trends-4")
        tapButton("7 days"); waitFor(hasContentDescription("of 7 bars", substring = true)); picture("trends-week"); tapButton("90 days"); waitFor("Minutes per week"); picture("trends-quarter")
    }

    @Test fun aSkill() = walk.through { tapButton("Results"); tap("Kinds of questions"); waitFor("still new"); app.onAllNodes(hasText("Kept up", substring = true) or hasText("Practising", substring = true)).onFirst().performClick(); waitFor("Your trick"); waitFor("How it went"); picture("skill") }

    @Test fun theDailySitting() = walk.through { tapButton("Results"); tap("All practice, tests and Checks"); tapButton("Daily practice"); app.onAllNodes(hasText("Daily practice") and hasText("questions", substring = true)).onFirst().performClick(); waitFor("Practise the wrong ones again"); picture("sitting"); tapButton("Practise the wrong ones again"); waitFor("Start"); tapButton("Start"); waitFor("1/"); picture("again") }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h780dp-night-xhdpi", fontScale = 2f)
class LookBackLargeTest {
    @get:Rule(order = 0) val first = Prepared { tenDays(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "rl-") { test.methodName } }

    @Test fun trends() = walk.through { tapButton("Hasil"); tap("Menit latihan"); waitFor("Menit per hari"); picture("trends"); waitFor("Jenis soal yang dikuasai"); picture("trends-2"); waitFor("Jawaban benar"); picture("trends-3"); waitFor("Langkah berikutnya"); picture("trends-4") }
    @Test fun result() = walk.through { tapButton("Hasil"); tap("Semua latihan"); picture("history"); tap("Tes buatan · tes 2"); waitFor("Dibanding terakhir"); picture("result"); waitFor("Belum dikuasai"); picture("result-time"); waitFor("Semua soal") }
}
