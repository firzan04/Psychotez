package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.HistoryKind
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.Place
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunResult
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.ai.Cause
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Lang
import id.psychotez.content.model.asAnswer
import id.psychotez.engine.AnswerClass
import id.psychotez.engine.Bar
import id.psychotez.engine.Kind
import id.psychotez.engine.Positions
import id.psychotez.engine.Stage
import id.psychotez.engine.Target
import id.psychotez.engine.Tier
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.Phase
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.RunMode
import id.psychotez.pack.Source
import id.psychotez.progress.AttemptRow
import id.psychotez.progress.ExamPlanRow
import id.psychotez.review.Mistake
import id.psychotez.review.Share
import id.psychotez.review.Span
import id.psychotez.review.Tag
import id.psychotez.review.TagSource
import id.psychotez.review.compare
import id.psychotez.review.week
import id.psychotez.widget.WidgetState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What a result says about itself, and what many results say together. Everything is worked out from saved answers. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class LookBackTest {
    private class HandClock(start: String) : SessionClock { var time = Instant.parse(start).toEpochMilli(); private val from = time; override fun elapsed() = time - from + 50_000; override fun wall() = time; override val bootCount = 3 }

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val clock = HandClock("2027-01-04T02:00:00Z"); private val dao = parts.progress().engine(); private val luck = Random(7) // a Monday
    private fun opened() = EngineStore(parts.progress(), parts.content(), parts.feeder(), parts.loader(), clock, parts.engine().settings, CoroutineScope(Dispatchers.Default))
    private var engine = opened()
    private val store = RunStore(parts.progress(), PracticeContent(context), parts.feeder(), parts.loader(), clock, CoroutineScope(Dispatchers.Default), engine)
    private val book = MistakeBook(parts.progress(), parts.loader(), clock)

    private fun Question.answer(right: Boolean): Answer? = if (right) key!!.asAnswer() else (key as? AnswerKey.Choice)?.let { k -> Answer.Choice(listOf("ABCDE".map { "$it" }.first { it !in k.ids })) }
    private fun pack(n: Int, vararg skills: String) = Pack("made-$n", title = Both("Tes buatan", "Made test"), clock = ClockKind.ITEM, sections = listOf(PackSection(Both("Bagian", "Part"), count = n, secondsNext = 40, secondsFirst = 40, source = listOf(Source(banks = listOf("made:test"), skills = skills.toList())))))
    /** @param right how many of the first answers are right. @param late places where the clock closes the question */
    private suspend fun run(id: String, right: Int, seconds: Int = 20, late: Set<Int> = emptySet()): RunResult {
        val run = checkNotNull(store.open(id)); run.begin()
        while (run.state.value.phase == Phase.RUNNING || run.state.value.phase == Phase.CHECKED) {
            if (run.state.value.phase == Phase.CHECKED) { run.next(); continue }
            val at = run.state.value.at; val q = run.question(0, at)!!
            if (at in late) { clock.time += 41_000; run.timeUp() } else { clock.time += seconds * 1000L; run.answer(checkNotNull(q.answer(at < right)) { "${q.ref} ${q.body.response::class.simpleName} ${q.key}" }); run.submit() }
        }
        clock.time += 60_000; return store.result(id)!!
    }
    private suspend fun start(p: Pack, mode: RunMode = RunMode.SIMULATION) = store.start(p, mode, 1.0, Lang.EN)
    private suspend fun tags(r: RunResult) = book.tags(r.questions.map(r::session).distinct()).first().mapKeys { it.key.position }

    @Test fun theSameTestForTheSecondTime() = runBlocking {
        Invented.install(parts, each = 120, skills = listOf("num.percent")); val p = pack(20, "num.percent")
        val first = run(start(p), right = 12, seconds = 20); assertNull("nothing to compare yet", store.before(first))
        run(start(pack(10, "num.percent")), right = 10); val other = store.start(p, RunMode.SIMULATION, 1.5, Lang.EN).let { run(it, right = 1) }; assertNull("other rules, other test", store.before(other))
        val second = run(start(p), right = 16, seconds = 17); val before = store.before(second)!!; assertEquals(first.run.runId, before.run.runId)
        val c = compare(before.share, second.share, before.pace, second.pace)!!; assertEquals(20, c.points); assertEquals(1.38, c.z!!, 0.005); assertFalse(c.clear); assertEquals(-3, c.seconds)
        assertEquals(listOf(1, 2, 3), store.history(p.id).first().map { it.runNo }.sorted()); store.delete(second.run.runId); assertEquals(4, run(start(p), 1).run.runNo)
        assertEquals("names in the history", listOf(1, 2, 4), engine.history().filter { it.pack?.id == p.id }.map { it.number }.sorted())
    }

    @Test fun wrongOnesOnceMoreCountAsPracticeOnly() = runBlocking {
        Invented.install(parts); val r = run(start(pack(8, "num.percent", "ver.analogy")), right = 5); assertEquals(3, r.missed.size)
        val skills = dao.skills(); val credit = engine.today.first().credit
        val id = store.again(r.pack.id, Both("Ulangan", "Again"), r.missed, Lang.EN); val again = run(id, right = 3)
        assertEquals(r.missed.map { it.name }, again.questions.map { it.ref.name }); assertEquals(Share(3, 3), again.share); assertEquals(RunMode.TRAINING, again.mode); assertTrue(again.missed.isEmpty())
        assertEquals("no estimate moves", skills, dao.skills()); assertTrue("but it is practice", engine.today.first().credit > credit)
        assertNull("without a clock nothing closes", again.timed.first().target?.takeIf { again.pack.clock != ClockKind.NONE }); assertEquals(40, again.timed.first().target)
    }

    @Test fun aShortDrill() = runBlocking {
        Invented.install(parts); val r = store.result(store.drill(listOf("num.rate", "spa.rotation"), Lang.EN)!!)!!
        assertEquals(6, r.questions.size); assertEquals(setOf("num.rate", "spa.rotation"), r.questions.map { it.ref.skill }.toSet()); assertEquals(Pack::class, r.pack::class)
        assertNull("no questions of this kind anywhere", store.drill(listOf("nothing.like_this"), Lang.EN)); assertNull(store.drill(emptyList(), Lang.EN))
    }

    @Test fun kindsOfMistakes() = runBlocking {
        Invented.install(parts); val r = run(start(pack(6, "num.percent")), right = 3, late = setOf(5)); book.look()
        assertEquals(mapOf(5 to listOf(Tag(Mistake.TIMEOUT_PER_QUESTION, TagSource.RULE))), tags(r)); assertTrue(r.questions[5].slot.timedOut)
        val at = Place(r.session(r.questions[3]), 3); book.suggest(at, Cause.WRONG_ROW_OR_YEAR); assertTrue(tags(r).getValue(3).single().suggested)
        assertEquals(listOf(1, 1), book.counts(0).map { it.n }); assertEquals(1, book.counts(0).single { it.code == Mistake.WRONG_ROW_OR_YEAR }.hints)
        book.tap(at, Mistake.WRONG_ROW_OR_YEAR); assertEquals("a tap makes it the user's own word", Tag(Mistake.WRONG_ROW_OR_YEAR, TagSource.USER), tags(r).getValue(3).single())
        book.suggest(at, Cause.WRONG_ROW_OR_YEAR); assertEquals(TagSource.USER, tags(r).getValue(3).single().source); book.tap(at, Mistake.WRONG_ROW_OR_YEAR); assertNull(tags(r)[3])
        val late = Place(at.session, 5); book.tap(late, Mistake.TIMEOUT_PER_QUESTION); book.look(); assertNull("what the user took away does not come back", tags(r)[5])
        book.tap(at, Mistake.ARITHMETIC_SLIP); clock.time += 40L * 86_400_000; assertTrue("older than the chart", book.counts(clock.time - 30L * 86_400_000).isEmpty()); assertEquals(listOf("num.percent"), book.counts(0).single().skills)
    }

    @Test fun aCorrectedKeyChangesAnOldResult() = runBlocking {
        Invented.install(parts); val r = run(start(pack(5, "num.percent")), right = 4); assertEquals(Share(4, 5), r.share); assertEquals(0, r.remarked); val wrong = r.questions[4]
        ReviewStore(parts.content()).useKey((wrong.ref as QuestionRef.Book).id, AnswerKey.Choice((wrong.answer as Answer.Choice).ids))
        val now = store.result(r.run.runId)!!; assertEquals(Share(5, 5), now.share); assertEquals(1, now.remarked); assertEquals("said once, however often it is opened", 1, store.result(r.run.runId)!!.remarked)
    }

    @Test fun ownNotesAboutAKindOfQuestion() = runBlocking {
        Invented.install(parts); val r = run(start(pack(5, "num.percent")), right = 0); val at = Place(r.session(r.questions[2]), 2)
        book.write("num.percent", "  Take 10% first. ", at); clock.time += 1000; book.write("num.percent", "Turn it round."); book.write("num.percent", "  ")
        var notes = book.notes("num.percent").first(); assertEquals(listOf("Turn it round.", "Take 10% first."), notes.map { it.text }); assertEquals((r.questions[2].ref as QuestionRef.Book).id, notes[1].itemId)
        book.pin(notes[1]); notes = book.notes("num.percent").first(); assertEquals("Take 10% first.", notes[0].text); book.change(notes[1], ""); assertEquals(1, book.notes("num.percent").first().size)
        store.delete(r.run.runId); assertEquals("a note outlives the result that it came from", 1, book.notes("num.percent").first().size); assertEquals(listOf("num.percent" to 1), book.noted.first().map { it.skillId to it.n })
    }

    /** Does today's plan. */
    private suspend fun day(pRight: Double) { var n = 0; while (true) { check(n++ < 200)
        when (val w = engine.next(Lang.EN) ?: break) {
            is Work.Ask -> { clock.time += 25_000; engine.answer(w, w.question.answer(luck.nextDouble() < pRight), 25_000, guessed = false, aided = false, broken = false, lang = Lang.EN, id = UUID.randomUUID().toString()) }
            is Work.Example -> { clock.time += 30_000; engine.exampleRead(w.slot.id, 30_000) }
            is Work.Drill -> { clock.time += 60_000; engine.drillDone(w.slot.id, w.slot.ref, 20, 2, 2, 60_000) }
            else -> engine.skip(w.slot.id)
        }
    } }
    private fun tomorrow() { clock.time = (clock.time / 86_400_000 + 1) * 86_400_000 + 2 * 3_600_000 }

    @Test fun twoWeeksInCharts() = runBlocking {
        Invented.install(parts); repeat(10) { engine.chooseTier(Tier.LIGHT); day(0.85); tomorrow(); engine.refresh() }
        val t = engine.trends(Span.MONTH); assertEquals(30, t.minutes.size); assertEquals(t.day, t.minutes.last().from); assertEquals(10, t.minutes.count { it.tier == Tier.LIGHT }); assertEquals(0, t.minutes.last().minutes)
        assertEquals(listOf("2027-01-04", "2027-01-11"), t.success.map { it.monday.toString() }); assertEquals(dao.attempts().count { it.correct != null && it.kind in setOf(Kind.PRACTICE, Kind.REVIEW, Kind.STRETCH) && it.cls == AnswerClass.SCORED }.toDouble(), t.success.sumOf { it.share.all }.toDouble(), 12.0)
        assertEquals("the last week is the live state", dao.skills().count { it.stage == Stage.MAINTAIN }, t.learned.last().count); assertEquals("2027-01-11", t.learned.last().monday.toString())
        assertEquals(7, engine.trends(Span.WEEK).minutes.size); assertTrue(engine.trends(Span.QUARTER).minutes.all { it.from.dayOfWeek == DayOfWeek.MONDAY || it.from == Span.QUARTER.from(t.day).week() })
        val skill = dao.skills().maxBy { it.evidenceCount }; val line = engine.ratings(skill.skillId); assertEquals(skill.rating, line.last().second, 1e-9); assertEquals(line.map { it.first }.sorted(), line.map { it.first })
        // The sitting of a day, with the time that each question should take.
        val s = engine.sitting(engine.history().first { it.kind == HistoryKind.DAILY }.id); assertTrue(s.answers.isNotEmpty()); s.answers.filter { it.right != null }.forEach { assertTrue("${it.ref} ${it.target} ${it.millis} ${it.there}", it.there && ((it.ref as? QuestionRef.Book)?.bank != "made:test" || it.target == 40) && it.target!! > 0 && it.millis == 25_000L) }; assertEquals(0, s.remarked)
        val w = engine.widget("en"); assertEquals(t.day.toString(), w.dayKey); assertEquals(10, w.streak); assertEquals(7, w.lastSeven.size); assertEquals(List(6) { "DONE" } + "PENDING", w.lastSeven); assertEquals(0, w.minutes.last()); assertTrue(w.minutes.dropLast(1).all { it >= 5 }); assertTrue(w.open); assertFalse(w.canResume)
        assertEquals(WidgetState.Line.OPEN, w.line(Instant.ofEpochMilli(clock.time))); assertEquals(w, WidgetState.read(w.write()))
    }

    @Test fun theWidgetKnowsNoTitle() = runBlocking {
        Invented.install(parts); engine.aim(Target("DAT", Positions.cluster("DAT")?.weights.orEmpty(), null, Bar.ABOVE, true, null)); val title = "Secret Company Test"
        dao.saveExam(ExamPlanRow("e", title, clock.time + 5 * 86_400_000L, clock.time + 6 * 86_400_000L, "Asia/Jakarta", false, "DAT", false, 0)); val w = engine.widget("id"); assertEquals(5, w.daysToExam(Instant.ofEpochMilli(clock.time)))
        val text = w.write(); assertFalse(text.contains("Secret")); assertFalse(text.contains("Company")); assertFalse(text, text.contains("DAT"))
    }

    /** Ten thousand answers are about two years of Medium. */
    @Test fun tenThousandAnswersAreQuick() = runBlocking {
        Invented.install(parts); engine.today.first(); val items = Invented.SKILLS; val start = LocalDate.parse("2026-10-06")
        val rows = ArrayList<AttemptRow>(); for (i in 0 until 10_000) { val day = start.plusDays(i / 112L); rows += AttemptRow("a$i", 1 + i.toLong(), "made:test:${items[i % items.size]}-${i % 24}", items[i % items.size], null, null, null, Kind.PRACTICE, AnswerClass.SCORED, i % 4 != 0, false, null, null, 30_000, 40, day.atTime(3, 0).toInstant(ZoneOffset.UTC).toEpochMilli() + i, day.toString(), 30, null, 0.75, 0.0, 0.0, 1.0, null, null, 1) }; dao.addAttempts(rows)
        engine = opened(); engine.today.first(); val times = Span.entries.map { s -> val t = System.nanoTime(); engine.trends(s); (System.nanoTime() - t) / 1_000_000 }; println("trends with 10,000 answers: $times ms")
        assertTrue("$times", times.drop(1).all { it < 300 }); assertTrue("$times", times[0] < 3_000)
    }
}
