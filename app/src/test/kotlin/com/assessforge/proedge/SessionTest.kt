package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.QuestionRef
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.board.Boards
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.pack.Pack
import id.psychotez.pack.Phase
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import id.psychotez.pack.shortened
import id.psychotez.progress.EndState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

/** Timed runs with the real database and a clock that the test moves by hand. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SessionTest {
    private class HandClock : SessionClock { var time = 50_000L; var boots = 3; override fun elapsed() = time; override fun wall() = 1_800_000_000_000 + time; override val bootCount get() = boots }

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val clock = HandClock(); private val content = PracticeContent(context)
    private val store = RunStore(parts.progress(), content, parts.feeder(), parts.loader(), clock, CoroutineScope(Dispatchers.Default))
    private suspend fun open(id: String): LiveRun = checkNotNull(store.open(id))
    private fun pack(id: String): Pack = checkNotNull(content.pack(id)) { id }

    private suspend fun LiveRun.right(): Answer { val q = question(state.value.part, state.value.at)!!; val play = q.body.response as? Response.Play
        return if (play == null) checkNotNull(q.key?.asAnswer()) { "${q.ref.name} ${q.key}" } else { @Suppress("UNCHECKED_CAST") val b = Boards.of(play.kind) as id.psychotez.board.Board<Any, Any>; Answer.Play(b.write(checkNotNull(b.solution(b.readTask(play.task))) { play.kind })) } }

    @Test fun aRunThatWasKilledOpensAtTheSamePlace() = runBlocking {
        val id = store.start(pack("tal-eng").let { it.copy(sections = it.sections.take(1)) }, RunMode.SIMULATION, 1.0, Lang.EN)
        val run = open(id); assertEquals(Phase.PART, run.state.value.phase); assertEquals(15, run.state.value.slots.size)
        run.begin(); clock.time += 10_000; run.answer(run.right()); run.submit(); clock.time += 5_000
        val chosen = run.right(); run.answer(chosen); run.flag(); clock.time += 60_000

        val again = open(id)
        assertEquals(1, again.state.value.at); assertEquals(chosen, again.state.value.slot.answer); assertTrue(again.state.value.slot.flagged); assertEquals(900_000L - 75_000, again.remaining()!!)
        assertEquals("three questions share one dialogue", again.question(0, 0)!!.shared, again.question(0, 2)!!.shared); assertTrue(again.question(0, 0)!!.shared.single() is Block.Speech)
        assertNotEquals(again.question(0, 2)!!.shared, again.question(0, 3)!!.shared)

        clock.boots++
        assertNull("the clock is worthless after a restart of the phone", store.open(id))
        assertEquals(EndState.INTERRUPTED, store.history("tal-eng").first().single().endState); assertNull(store.openRun.first())
    }

    @Test fun questionsFollowTheAnswersUntilTheTimeIsUp() = runBlocking {
        val id = store.start(pack("aon-switch"), RunMode.SIMULATION, 1.0, Lang.ID); var run = open(id); run.begin()
        repeat(6) { clock.time += 4_000; run.answer(run.right()); run.submit() }
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4), (0..6).map { run.ref(0, it)!!.level })
        run = open(id); assertEquals(6, run.state.value.at); run.answer(Answer.Choice(listOf((run.right() as Answer.Choice).ids.let { r -> listOf("A", "B").first { it !in r } }))); run.submit()
        assertEquals("one step down after a mistake", 3, run.ref(0, 7)!!.level)
        clock.time += 400_000; assertTrue(run.remaining()!! <= 0); run.timeUp()
        assertEquals(Phase.FINISHED, run.state.value.phase)
        val result = store.result(id)!!; assertEquals(listOf(6, 1, 1), result.total.let { listOf(it.right, it.wrong, it.empty) }); assertEquals(6.0, result.total.points, 0.0)
        val card = store.history("aon-switch").first().single(); assertEquals(6.0, card.points!!, 0.0); assertEquals(1, card.runNo)
        store.delete(id); assertEquals("a deleted run does not free its number", 2, parts.progress().progress().nextRunNo("aon-switch"))
    }

    @Test fun trainingShowsTheAnswerAndStopsTheClock() = runBlocking {
        val id = store.start(pack("spa-mix").at(3), RunMode.TRAINING, 1.5, Lang.EN); val run = open(id); run.begin(); assertEquals(180_000L, run.remaining())
        clock.time += 30_000; run.answer(run.right()); run.submit(); assertEquals(Phase.CHECKED, run.state.value.phase); clock.time += 500_000; assertEquals(150_000L, run.remaining())
        run.next(); assertEquals(1, run.state.value.at); assertEquals(180_000L, run.remaining())
        clock.time += 1_000; run.left(); clock.time += 90_000; run.back(); assertEquals(Phase.PAUSED, run.state.value.phase); run.resume(); assertEquals(179_000L, run.remaining())
        run.end(); val r = store.result(id)!!; assertEquals(90_000L, r.away.single().ms); assertEquals(1, r.total.right); assertEquals(9, r.total.empty)
    }

    @Test fun aSmallBankIsNeverFilledUpInSilence() = runBlocking {
        parts.demo().install(); val pack = pack("kf-ver")
        val have = parts.feeder().supply(pack, Lang.EN).single(); assertTrue("$have", have.short); val n = have.have!!; assertTrue(n in 1..14)
        val short = pack.shortened(mapOf(0 to n)); assertEquals(n, short.questions)
        val run = open(store.start(short, RunMode.SIMULATION, null, Lang.EN)); run.begin(); assertNull(run.remaining())
        repeat(n) { run.answer(run.right()); run.submit() }; assertEquals(Phase.FINISHED, run.state.value.phase)
        assertEquals("the user has met them now", n, parts.feeder().supply(short, Lang.EN).single().seen)
        val names = parts.feeder().plan(pack.copy(sections = pack.sections.map { it.copy(pick = id.psychotez.pack.PickKind.RANDOM) }), 1, Lang.EN, repeats = true).single().map { it.name }
        assertEquals(15, names.size); assertEquals(n, names.toSet().size)
        assertFalse("text of a book is never saved", run.ref(0, 0)!!.write().contains("stem")); assertTrue(run.ref(0, 0) is QuestionRef.Book)
    }

    @Test fun everyPackThatNeedsNoBookCanBePlayed() = runBlocking {
        for (p in content.packs.filter { it.runner == Runner.QUESTIONS && it.sections.isNotEmpty() }) for (lang in Lang.entries.filter { it != Lang.ZXX }) {
            val pack = if (p.levels) p.at(2) else p
            if (parts.feeder().supply(pack, lang).any { it.short }) continue
            val run = open(store.start(pack, RunMode.SIMULATION, 1.0, lang)); var steps = 0
            while (run.state.value.phase != Phase.FINISHED && steps < 60) {
                val s = run.state.value
                when (s.phase) {
                    Phase.PART -> run.begin(); Phase.OVERVIEW -> run.endPart()
                    else -> { val q = assertNotNull(run.question(s.part, s.at)).let { run.question(s.part, s.at)!! }; if ((q.body.response as? Response.Play)?.kind == "code") run.skip() else { val a = run.right(); assertTrue("${pack.id} ${q.ref.name}", q.body.response.isComplete(a)); run.answer(a); clock.time += 1_000; run.submit() }; steps++ }
                }
            }
            if (run.state.value.phase != Phase.FINISHED) run.end()
            val r = store.result(run.runId)!!; assertEquals("${pack.id} $lang", 0, r.total.wrong); assertTrue(pack.id, r.total.right > 0 || pack.id == "code-screen")
        }
    }

    @Test fun theBookCanChangeAfterwards() = runBlocking {
        parts.demo().install(); val pack = pack("aon-ix").let { it.copy(sections = it.sections.map { s -> s.copy(count = 1, source = listOf(id.psychotez.pack.Source(types = listOf(id.psychotez.content.model.ItemType.SINGLE_CHOICE)))) }) }
        val run = open(store.start(pack, RunMode.SIMULATION, 1.0, Lang.EN)); run.begin(); val right = run.right() as Answer.Choice; run.answer(right); run.submit(); delay(50)
        assertEquals(1, store.result(run.runId)!!.total.right)
        parts.review().useKey(run.ref(0, 0)!!.name, AnswerKey.Choice(listOf(if (right.ids == listOf("A")) "B" else "A")))
        assertEquals("a corrected key also corrects old results", 0, store.result(run.runId)!!.total.right)
    }
}
