package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.engine.CheckWork
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Today
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.content.db.AnswerKeyEntity
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.asAnswer
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.AnswerClass
import id.psychotez.engine.Bar
import id.psychotez.engine.DayState
import id.psychotez.engine.Kind
import id.psychotez.engine.Positions
import id.psychotez.engine.SlotState
import id.psychotez.engine.Stage
import id.psychotez.engine.Stop
import id.psychotez.engine.Target
import id.psychotez.engine.Tier
import id.psychotez.engine.TrainingRule
import id.psychotez.pack.Question
import id.psychotez.pack.RunMode
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The practice engine with the real databases, an invented bank, and a clock that the test moves by hand. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class EngineTest {
    private class HandClock(start: String) : SessionClock { var time = Instant.parse(start).toEpochMilli(); private val from = time; override fun elapsed() = time - from + 50_000; override fun wall() = time; override val bootCount = 3 }

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val clock = HandClock("2027-01-04T02:00:00Z"); private val dao = parts.progress().engine(); private val luck = Random(7)          // 09:00 in Jakarta, a Monday
    private val settings = parts.engine().settings
    private var engine = opened()
    /** As after the app was closed and opened again. */
    private fun opened() = EngineStore(parts.progress(), parts.content(), parts.feeder(), parts.loader(), clock, settings, CoroutineScope(Dispatchers.Default))
    private fun runs() = RunStore(parts.progress(), PracticeContent(context), parts.feeder(), parts.loader(), clock, CoroutineScope(Dispatchers.Default), engine)
    private suspend fun today(): Today = engine.today.first()
    private fun Question.answer(right: Boolean): Answer? = if (right) key!!.asAnswer() else (key as? AnswerKey.Choice)?.let { k -> Answer.Choice(listOf("ABCDE".map { "$it" }.first { it !in k.ids })) }

    /** Does the slot on the screen. @return false when the plan has nothing left */
    private suspend fun step(pRight: Double = 0.8, seconds: Int = 25, block: Boolean = true): Boolean {
        when (val w = engine.next(Lang.EN) ?: return false) {
            is Work.Ask -> { clock.time += seconds * 1000L; assertNotNull(engine.answer(w, w.question.answer(luck.nextDouble() < pRight), seconds * 1000L, guessed = false, aided = false, broken = false, lang = Lang.EN, id = UUID.randomUUID().toString())) }
            is Work.Example -> { clock.time += 30_000; engine.exampleRead(w.slot.id, 30_000) }
            is Work.Drill -> { clock.time += 60_000; engine.drillDone(w.slot.id, w.slot.ref, 20, 2, 2, 60_000) }
            is Work.Block -> if (block) { val r = runs(); val id = r.start(PracticeContent(context).pack("aon-switch")!!, RunMode.SIMULATION, 1.0, Lang.EN, slotId = w.slot.id); val run = r.open(id)!!; run.begin(); while (run.remaining()!! > 0 && run.state.value.phase.name == "RUNNING") { clock.time += 9_000; run.answer(Answer.Choice(listOf("A"))); run.submit() }; if (run.state.value.phase.name != "FINISHED") run.timeUp(); engine.next(Lang.EN)?.let { n -> if (n.slot.id == w.slot.id) engine.skip(n.slot.id) } } else engine.skip(w.slot.id)
            is Work.Check -> error("no Check was accepted")
        }
        return true
    }
    private suspend fun finishDay(pRight: Double = 0.8) { var n = 0; while (step(pRight)) check(n++ < 200) }
    /** Everything that is worked out from the log, as it stands in the database. */
    private suspend fun derived() = listOf(dao.ladders(), dao.skills(), dao.abilities(), dao.cards(), dao.days()).map { rows -> rows.map { it.toString() }.sorted() }

    @Test fun oneLightDayInOneSitting() = runBlocking {
        Invented.install(parts); var t = today()
        assertEquals(LocalDate.parse("2027-01-04"), t.day); assertEquals(Tier.MEDIUM, t.plan.tier); assertEquals(0, t.credit); assertFalse(t.short); assertEquals(0, t.streak.current)
        engine.chooseTier(Tier.LIGHT); t = today(); assertEquals(600, t.plan.slots.sumOf { it.planned }, 60); val first = clock.time
        finishDay(); t = today()
        assertEquals(Tier.LIGHT, t.reached); assertTrue(t.done); assertEquals(1f, t.share); assertEquals(1, t.streak.current); assertEquals(DayState.DONE, t.streak.days[t.day]); assertTrue("${(clock.time - first) / 1000} s", clock.time - first < 15 * 60_000)
        val snap = dao.snapshot().first()!!; assertEquals(listOf(1, 300, t.credit), listOf(snap.streak, snap.goalSeconds, snap.credit)); assertEquals(DayState.DONE, snap.dayState)
        assertEquals("answers can be read again later", dao.attempts().count { it.itemId != null && it.kind != Kind.EXAMPLE }, dao.attempts().filter { it.sessionId != null && it.kind != Kind.EXAMPLE }.onEach { a -> assertEquals(a.itemId, parts.progress().progress().items(a.sessionId!!).single { it.position == a.position }.ref) }.size)
        // An hour later "Do more" adds practice, and the day stays finished.
        engine.doMore(); val open = today(); assertTrue(open.done); assertTrue(open.plan.open.isNotEmpty() && open.plan.open.all { it.extra }); finishDay(); assertTrue(today().credit > t.credit)
    }
    private fun assertEquals(want: Int, got: Int, within: Int) = assertTrue("$got instead of $want", kotlin.math.abs(want - got) <= within)

    @Test fun whatIsSavedEqualsWhatTheLogSays() = runBlocking {
        Invented.install(parts); engine.aim(Target("DAT", Positions.cluster("DAT")?.weights.orEmpty(), null, Bar.ABOVE, true, null))
        repeat(5) { day ->
            engine.chooseTier(if (day % 2 == 0) Tier.LIGHT else Tier.MEDIUM)
            // The app is closed after every third answer.
            var n = 0; while (step(0.7)) if (++n % 3 == 0) { val before = today().let { Triple(it.plan, it.credit, it.streak) }; engine = opened(); assertEquals(before, today().let { Triple(it.plan, it.credit, it.streak) }) }
            clock.time += 24 * 3_600_000L - (clock.time - Instant.parse("2027-01-04T02:00:00Z").toEpochMilli()) % (24 * 3_600_000L)
        }
        val live = derived(); assertTrue(live.all { it.isNotEmpty() } || live[2].isEmpty()); assertEquals(5, today().streak.current)
        dao.clearDerived(); settings.forgetDerived(); engine = opened(); today(); assertEquals(live.map { it.size }, derived().map { it.size }); assertEquals(live, derived())
    }

    @Test fun aPackAfterThePlanRaisesTheDayAndNothingElse() = runBlocking {
        Invented.install(parts); engine.chooseTier(Tier.LIGHT); finishDay(); val t = today(); val before = derived().take(4)
        val r = runs(); val pack = PracticeContent(context).pack("kf-ver")!!.let { p -> p.copy(sections = p.sections.map { it.copy(count = 10) }) }; val id = r.start(pack, RunMode.SIMULATION, 1.0, Lang.EN); val run = r.open(id)!!; run.begin()
        repeat(10) { clock.time += 30_000; run.answer(run.question(0, it)!!.answer(true)!!); run.submit() }
        if (run.state.value.phase.name != "FINISHED") run.endPart()
        val after = today(); assertEquals(t.credit + 300, after.credit); assertEquals(before, derived().take(4)); assertEquals(Tier.LIGHT, after.reached)
        assertEquals(11, dao.attempts().count { it.kind == Kind.FREE }); engine.ended(id); assertEquals("a run counts once", t.credit + 300, today().credit)
        val shown = parts.progress().progress().parts(id).flatMap { parts.progress().progress().items(it.sessionId) }.map { it.ref }; assertEquals(10, shown.distinct().size)
        engine.chooseTier(Tier.MEDIUM); val seen = dao.attempts().mapNotNull { it.itemId }.toSet(); repeat(5) { engine.next(Lang.EN).let { w -> if (w is Work.Ask) assertFalse(w.ref.id in seen) }; step(block = false) }
    }

    @Test fun aCheckSurvivesARestartButNotHalfAnHour() = runBlocking {
        Invented.install(parts); assertTrue(today().placement.contains(AbilityDomain.NUM))
        val id = engine.startCheck(AbilityDomain.NUM, placement = false, slotId = null); var n = 0; var w = engine.checkWork(id, Lang.EN)
        while (w is CheckWork.Ask) {
            clock.time += 20_000; engine.answerCheck(w, w.question.answer(luck.nextDouble() < 0.8), 20_000, left = n == 2, lang = Lang.EN, id = "c$n"); n++
            if (n == 5) { val next = (engine.checkWork(id, Lang.EN) as CheckWork.Ask).ref.id; engine.checkLeft(id); clock.time += 20 * 60_000; engine = opened(); engine.checkBack(id); assertEquals("the same question after the restart", next, (engine.checkWork(id, Lang.EN) as CheckWork.Ask).ref.id) }
            w = engine.checkWork(id, Lang.EN)
        }
        val done = (w as CheckWork.Done).result; assertTrue("$done", done.itemCount in 10..20); assertEquals(done.itemCount + 1, n); assertTrue(done.used); assertNotNull(done.mean); assertEquals(done.itemCount, dao.checkItems(id).size)
        assertEquals(done.mean!!, engine.standing().abilities.getValue(AbilityDomain.NUM).mean, 1e-12); assertEquals(1, dao.attempts().count { it.checkId == id && it.cls == AnswerClass.VOID }); assertTrue(today().credit > 300)
        engine = opened(); assertEquals(done, engine.check(id)); assertEquals(done.mean, engine.standing().abilities.getValue(AbilityDomain.NUM).mean)
        assertFalse("not again within two weeks", AbilityDomain.NUM in engine.checkable())

        val other = engine.startCheck(AbilityDomain.VER, placement = false, slotId = null); val first = engine.checkWork(other, Lang.EN) as CheckWork.Ask; engine.answerCheck(first, null, 30_000, false, Lang.EN, "x"); engine.checkLeft(other); clock.time += 31 * 60_000
        assertNull(today().openCheck); val ended = engine.check(other)!!; assertEquals(Stop.EXPIRED, ended.stopReason); assertFalse(ended.used); assertNull(engine.standing().abilities[AbilityDomain.VER])
    }

    @Test fun anAcceptedCheckTakesThePlaceOfPractice() = runBlocking {
        Invented.install(parts); val before = today().plan; engine.acceptCheck(AbilityDomain.SPA); val plan = today().plan
        assertEquals("SPA", plan.slots.single { it.kind == Kind.CHECK }.ref); assertTrue(plan.slots.count { it.kind == Kind.PRACTICE } < before.slots.count { it.kind == Kind.PRACTICE })
        while (true) { val w = engine.next(Lang.EN)!!; if (w is Work.Check) { val id = engine.startCheck(w.domain, false, w.slot.id); var c = engine.checkWork(id, Lang.EN); var i = 0; while (c is CheckWork.Ask) { clock.time += 20_000; engine.answerCheck(c, c.question.answer(true), 20_000, false, Lang.EN, "k${i++}"); c = engine.checkWork(id, Lang.EN) }; break }; step(block = false) }
        assertEquals(SlotState.DONE, today().plan.slots.single { it.kind == Kind.CHECK }.state); engine = opened(); assertEquals(SlotState.DONE, today().plan.slots.single { it.kind == Kind.CHECK }.state)
    }

    @Test fun theDemoFillsLightAndMediumSaysThatItNeedsMore() = runBlocking {
        parts.demo().install(); engine.chooseTier(Tier.LIGHT); assertFalse(today().short); finishDay(); assertTrue(today().done)
        engine.chooseTier(Tier.MEDIUM); assertTrue(today().short)
        assertTrue("no measurement with 40 questions", today().placement.isEmpty())
    }

    @Test fun aBookAddedTodayChangesThePlanOfToday() = runBlocking {
        // The app puts its samples in by itself while it starts. Here they have to be gone for certain.
        parts.demo().install(); parts.library().removeBank(DemoSet.BANK)
        engine.chooseTier(Tier.LIGHT); assertTrue("nothing to ask yet", today().plan.slots.all { it.kind == Kind.SPEED || it.kind == Kind.BLOCK }); step(); val done = today().plan.slots.filter { it.state == SlotState.DONE }.map { it.ref }
        Invented.install(parts); engine = opened(); val plan = today().plan; assertTrue(plan.slots.any { it.kind == Kind.PRACTICE }); assertEquals(done, plan.slots.filter { it.state == SlotState.DONE }.map { it.ref }); assertEquals(plan.slots.indices.toList(), plan.slots.map { it.position })
        engine = opened(); assertEquals("and only once", plan, today().plan); finishDay(); assertTrue(today().done)
    }

    @Test fun rulesHoldFromTomorrowAndRestDaysKeepTheStreak() = runBlocking {
        Invented.install(parts); engine.saveRule(TrainingRule(tier = Tier.LIGHT, rest = setOf(3))); assertEquals("on the very first day at once", Tier.LIGHT, today().plan.tier); finishDay()
        engine.saveRule(TrainingRule(tier = Tier.BOLD, rest = setOf(3))); assertEquals(Tier.LIGHT, today().plan.tier)
        clock.time += 24 * 3_600_000L; engine.refresh(); assertEquals(Tier.BOLD, today().plan.tier); engine.chooseTier(Tier.LIGHT); finishDay(); assertEquals(2, today().streak.current)
        clock.time += 24 * 3_600_000L; engine.refresh(); assertTrue("Wednesday", today().rest); clock.time += 24 * 3_600_000L; engine.refresh(); assertEquals(2, today().streak.current); assertEquals(DayState.REST, today().streak.days[LocalDate.parse("2027-01-06")])
        clock.time += 24 * 3_600_000L; engine.refresh(); val t = today(); assertEquals("Thursday went by without work and there was no freeze", 0, t.streak.current)
    }

    @Test fun anOwnKeyChangesThePast() = runBlocking {
        Invented.install(parts); engine.chooseTier(Tier.LIGHT); var ask: Work.Ask? = null
        while (ask == null) { val w = engine.next(Lang.EN)!!; if (w is Work.Ask) ask = w else step(block = false) }
        val wrong = ask.question.answer(false); engine.answer(ask, wrong, 20_000, false, false, false, Lang.EN, "one"); val before = dao.skills().single { it.skillId == ask.ref.skill }
        parts.content().items().confirmKey(AnswerKeyEntity(itemId = ask.ref.id, origin = KeyOrigin.USER, keyJson = ContentJson.encodeToString(AnswerKey.serializer(), AnswerKey.Choice((wrong as Answer.Choice).ids)), evidence = null, updatedAt = clock.time))
        engine = opened(); today(); val after = dao.skills().single { it.skillId == ask.ref.skill }; assertNotEquals(before, after); assertTrue(after.rating > before.rating); assertEquals("the log itself stays as it was", false, dao.attempts().single { it.attemptId == "one" }.correct)
    }

    @Test fun aBrokenQuestionIsReplacedAndAFinishedSkillSaysSo() = runBlocking {
        Invented.install(parts, each = 40, skills = listOf("num.series", "num.percent")); engine.chooseTier(Tier.LIGHT); while (engine.next(Lang.EN) !is Work.Ask) step(block = false)
        val w = engine.next(Lang.EN) as Work.Ask; val f = engine.answer(w, null, 15_000, false, false, broken = true, lang = Lang.EN, id = "b")!!; assertEquals(AnswerClass.VOID, f.cls); assertFalse(f.closed)
        val n = engine.next(Lang.EN) as Work.Ask; assertEquals(w.slot.id, n.slot.id); assertNotEquals(w.ref.id, n.ref.id); assertNull("the same touch twice", engine.answer(w, null, 15_000, false, false, true, Lang.EN, "b"))
        assertEquals(Stage.LEARN, engine.skills().single { it.id == w.ref.skill }.state!!.stage)
    }
}
