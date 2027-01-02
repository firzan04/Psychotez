package id.psychotez.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented questions: ladders of five levels in two banks, skills without a level, words that come back exactly, and texts with three questions. */
internal object World {
    val p = EngineParams.current
    private val skills = listOf("num.series", "num.percent", "num.rate", "num.algebra", "num.chart", "spa.rotation", "spa.mirror", "spa.cube_net", "log.figure_series", "log.figure_matrix", "log.figure_odd", "log.syllogism", "log.seating", "log.conditional", "ver.reading", "ver.analogy", "ver.true_false", "mem.span", "eng.grammar", "tec.petroleum")
    fun items(perSkill: Int = 40, seed: Int = 1): List<EngineItem> { val rng = Random(seed)
        return skills.flatMapIndexed { s, skill -> List(perSkill) { i ->
            val bank = if (s % 3 == 2) "b51" else if (i % 4 == 3) "iqs" else "adu"; val text = skill == "ver.reading"
            EngineItem(
                "$skill-%03d".format(i), bank, skill, level = if (bank == "b51") null else i % 5 + 1, conflict = i % 17 == 0, options = listOf(0, 3, 4, 5)[s % 4], seconds = listOf(30, 40, 60, 75)[s % 4], exact = skill == "ver.analogy",
                template = if (i % 3 == 0) "$skill-t${i / 9}" else "$skill-%03d".format(i), stimulus = if (text) "$skill-text${i / 3}" else null, ordinal = if (text) i % 3 else null, explained = rng.nextInt(5) > 0,
            )
        } }
    }
    fun at(day: LocalDate, minute: Int): Long = day.atTime(LocalTime.of(8, 0)).plusMinutes(minute.toLong()).toInstant(ZoneOffset.ofHours(7)).toEpochMilli()
    val monday: LocalDate = LocalDate.of(2027, 1, 4)
}

class CoachTest {
    private val p = World.p
    private fun grades(all: Map<String, Card>) = all.mapValues { (_, c) -> listOf(c.stability, c.difficulty, c.interval, c.reps, c.lapses, c.missSlot) }

    /** Everything that changes, as text, with numbers to nine places. */
    private fun state(m: EngineMemory): String {
        fun n(x: Double) = "%.9f".format(x).replace("-0.000000000", "0.000000000")
        return buildString {
            m.ladders.toSortedMap().forEach { (k, l) -> appendLine("$k ${l.offset.map(::n)} ${l.cov.map { it.map(::n) }}") }
            m.skills.toSortedMap().forEach { (k, s) -> appendLine("$k ${n(s.rating)} ${n(s.ratingVar)} ${n(s.pLearned)} ${s.stage} ${s.evidence} ${s.evidenceDays} ${s.evidenceDay} ${s.templates.sorted()} ${s.lastFour} ${n(s.speed)} ${s.speedCount} ${s.lastDay}") }
            m.abilities.toSortedMap().forEach { (k, a) -> appendLine("$k ${n(a.mean)} ${n(a.variance)} ${a.day} ${a.checkId}") }
            m.cards.toSortedMap().forEach { (k, c) -> appendLine("$k ${n(c.stability)} ${n(c.difficulty)} ${c.lastDay} ${c.due} ${c.reps} ${c.lapses} ${c.missSlot}") }
            appendLine(m.days); appendLine(m.seen.toSortedMap()); appendLine(m.templates.toSortedMap()); appendLine(m.bar)
        }
    }

    /** Somebody who trains for some days in every possible way, with a clock that is sometimes wrong. */
    private class Life(seed: Int, val library: Library, days: Int, val onStep: (Life, Step) -> Unit = { _, _ -> }) {
        val rng = Random(seed); var n = 0
        val coach = Coach(EngineMemory(library)) { "id${n++}" }; val m get() = coach.memory
        val log = mutableListOf<LogEvent>(); val served = mutableListOf<String>()
        private var minute = 0; var today: LocalDate = World.monday
        fun now() = World.at(today, minute).also { minute += 1 }
        fun keep(s: Step?) { s ?: return; s.rows.forEach { log += LogEvent.Row(it) }; onStep(this, s) }
        private fun answer(right: Double = 0.7) = Answer(rng.nextDouble() < right, if (rng.nextInt(15) == 0) 900 else rng.nextLong(4_000, 200_000), guessed = rng.nextInt(8) == 0, aided = rng.nextInt(20) == 0, broken = rng.nextInt(40) == 0)

        init { repeat(days) { if (rng.nextInt(6) > 0) day(); today = today.plusDays(1); minute = 0; if (rng.nextInt(25) == 0) today = today.plusDays(rng.nextLong(-4, 30)) } }

        private fun day() {
            if (rng.nextInt(10) == 0) {
                val t = Target("PE", Positions.cluster("PE")!!.weights, if (rng.nextBoolean()) Positions.layouts[0] else null, Bar.entries.random(rng), true, if (rng.nextBoolean()) today.plusDays(rng.nextLong(0, 30)) else null)
                coach.target = if (rng.nextInt(4) == 0) null else t; log += LogEvent.Aim(++coach.seq, m.bar)
            }
            val day = coach.day(now()); val rule = TrainingRule(blocks = rng.nextBoolean())
            if (coach.plan?.day != day) coach.makePlan(day, Tier.entries.random(rng), rule, rng.nextLong(), AbilityDomain.entries.filter { it.measured && coach.picker.enoughForCheck(it) }.randomOrNull(rng)?.takeIf { rng.nextInt(4) == 0 })
            val stopAt = if (rng.nextInt(3) == 0) rng.nextInt(12) else 99
            for (turn in 0..120) {
                if (turn >= stopAt) break
                if (rng.nextInt(40) == 0) coach.changeTier(Tier.entries.random(rng))
                val s = coach.next(coach.day(now())) ?: break
                when (s.kind) {
                    Kind.CHECK -> check(AbilityDomain.valueOf(s.ref), false, s.id).let { if (!it) keep(coach.skip(s.id, now())) }
                    Kind.SPEED -> keep(coach.drill(s.id, s.ref, rng.nextInt(30), rng.nextInt(5), 4, 60_000, now()))
                    Kind.BLOCK -> if (rng.nextInt(4) == 0) keep(coach.skip(s.id, now())) else {
                        val item = library.skills.values.random(rng).items.random(rng); log += LogEvent.Row(coach.shown(item.id, rng.nextBoolean(), 20_000, now(), s.id)); keep(coach.block(s.id, rng.nextInt(60, 900), now()))
                    }
                    Kind.EXAMPLE -> keep(coach.exampleRead(s.id, rng.nextLong(1_000, 60_000), now()))
                    else -> { served += s.itemId!!; check(library[s.itemId]!!.active); keep(coach.answer(s.id, answer(), now())) }
                }
            }
            if (rng.nextInt(5) == 0) keep(coach.free(rng.nextInt(20, 600), now()))
            if (rng.nextInt(12) == 0) { coach.doMore(coach.day(now())); while (true) { val s = coach.next(coach.day(now())) ?: break; keep(if (s.itemId != null && s.kind != Kind.EXAMPLE) coach.answer(s.id, answer(), now()) else coach.skip(s.id, now())) } }
            if (rng.nextInt(15) == 0) check(AbilityDomain.entries.filter { it.measured }.random(rng), rng.nextBoolean(), null)
        }
        private fun check(d: AbilityDomain, placement: Boolean, slot: String?): Boolean {
            if (!coach.picker.enoughForCheck(d, placement)) return false
            log += coach.startCheck(d, placement, rng.nextLong(), now()); val used = mutableSetOf<String>(); val leave = if (rng.nextInt(5) == 0) rng.nextInt(20) else 99; var reason: Stop? = null
            while (reason == null) {
                val next = coach.checkNext()!!; reason = coach.picker.stop(m.check!!, next) ?: if (used.size >= leave) Stop.EXPIRED else null; if (reason != null) break
                check(used.add(next.item!!.id)) { "a Check asked the same question twice" }; check(next.item.active)
                keep(coach.answerCheck(next.item.id, answer(0.6).copy(aided = false), now(), slot))
            }
            val (end, s) = coach.endCheck(reason!!, now(), slot)!!; log += end; keep(s)
            return s.closed
        }
    }

    @Test fun `working through the log again gives the same state`() {
        val library = Library(World.items(), p)
        repeat(60) { seed ->
            val life = Life(seed, library, days = 45); val again = replay(library, life.log.shuffled(Random(seed)))
            assertEquals("life $seed", state(life.m), state(again))
            life.m.check?.let { assertEquals(it.mean, again.check!!.mean, 1e-12) }
        }
    }

    @Test fun `rules that hold in every history`() {
        val library = Library(World.items(), p); var steps = 0; var checks = 0
        repeat(120) { seed ->
            var rating = mapOf<String, SkillState>(); var abilities = mapOf<AbilityDomain, AbilityState>(); var cards = mapOf<String, Card>(); var variances = mapOf<String, Double>(); val counted = mutableMapOf<Pair<String, LocalDate>, MutableList<String>>()
            val life = Life(seed + 1000, library, days = 30) { l, step ->
                steps++; val m = l.m
                val row = step.rows.singleOrNull(); val cls = row?.cls
                if (step.result == null && row?.kind != Kind.CHECK) assertEquals("only a Check measures ability", abilities, m.abilities.mapValues { it.value })
                if (step.result != null || row?.kind == Kind.CHECK) { assertEquals("a Check leaves reviews alone", grades(cards), grades(m.cards)); checks++ }
                if (row != null && row.kind != Kind.CHECK && row.itemId != null && cls == AnswerClass.SCORED) library[row.itemId]!!.let { i ->
                    val before = rating[i.skill]; val after = m.skills.getValue(i.skill); if (before != null) assertTrue("right never lowers the rating", if (row.correct == true) after.rating >= before.rating - 1e-12 else after.rating <= before.rating + 1e-12)
                    if (before != null && after.evidence > before.evidence) counted.getOrPut(i.skill to row.day) { mutableListOf() } += i.template
                }
                if (row != null && (cls == AnswerClass.RAPID || cls == AnswerClass.VOID)) assertEquals("rushed answers bring nothing", 0, if (row.kind == Kind.CHECK) 0 else row.credit)
                m.skills.values.forEach { assertTrue(it.pLearned in p.bkt.low..p.bkt.high) }
                m.cards.values.forEach { assertTrue(it.interval in 1..365 && it.stability >= 0.001 && it.difficulty in 1.0..10.0) }
                m.ladders.forEach { (k, v) -> assertEquals(k, 0.0, v.offset.sum(), 1e-9); val sum = v.cov.indices.sumOf { v.variance(it) }; assertTrue("uncertainty never grows", sum <= (variances[k] ?: 9.0) + 1e-9) }
                rating = m.skills.toMap(); abilities = m.abilities.toMap(); cards = m.cards.toMap(); variances = m.ladders.mapValues { (_, v) -> v.cov.indices.sumOf { v.variance(it) } }
            }
            counted.forEach { (k, v) -> assertEquals("one kind of question counts once a day: $k", v.size, v.toSet().size) }
            assertTrue(life.log.isNotEmpty())
        }
        assertTrue("$steps steps, $checks in Checks", steps > 10_000 && checks > 500)
    }

    private fun coach(items: List<EngineItem> = World.items()): Coach { var n = 0; return Coach(EngineMemory(Library(items, p))) { "x${n++}" } }
    private fun Coach.work(day: LocalDate, right: (PlanSlot) -> Boolean = { true }, until: (PlanSlot) -> Boolean = { false }): Tier? {
        var minute = 0
        while (true) {
            val s = next(day) ?: break; if (until(s)) break; val at = World.at(day, minute++)
            when (s.kind) { Kind.EXAMPLE -> exampleRead(s.id, 30_000, at); Kind.SPEED -> drill(s.id, s.ref, 15, 1, 4, 60_000, at); Kind.BLOCK -> block(s.id, 9_999, at); else -> answer(s.id, Answer(right(s), 30_000), at) }
        }
        return reached(day)
    }

    @Test fun `a first day fills the plan and reaches its tier`() {
        for (tier in Tier.entries) {
            val c = coach(); val day = World.monday; val plan = c.makePlan(day, tier, TrainingRule(), 5)
            assertEquals("new skills", p.tier(tier).skills, plan.slots.count { it.kind == Kind.EXAMPLE })
            assertTrue(abs(plan.slots.sumOf { it.planned } - p.tier(tier).budget) < 105)
            assertEquals(tier, c.work(day)); assertTrue(c.plan!!.open.isEmpty()); assertEquals(plan.slots.sumOf { it.planned }, c.memory.days.getValue(day).credit)
            assertEquals("the tier does not ask whether answers were right", tier, coach().run { makePlan(day, tier, TrainingRule(), 5); work(day, right = { false }) })
        }
    }

    @Test fun `the worked example of a day`() {
        fun v(id: String, d: String, stage: Stage, r: Double, seconds: Int = 40, yesterday: Boolean = false) = SkillView(id, d, stage, r, .5, seconds, 1.0, yesterday)
        val skills = listOf(v("F02", "IND", Stage.PRACTISE, -.10), v("F13", "NUM", Stage.PRACTISE, .45, yesterday = true), v("F33", "VER", Stage.PRACTISE, .60), v("J11", "DED", Stage.MAINTAIN, 1.10, 75), v("F07", "SPA", Stage.NEW, -.25), v("F24", "DED", Stage.NEW, -.25))
        val due = listOf(Due("F02", "F02", .90, 40), Due("J11", "J11", .88, 75), Due("F38", "F38", .81, 40)); val days = Tier.entries.map { composeDay(it, skills, due, null) }
        assertEquals(listOf(10, 22, 30), days.map { it.size }); assertEquals(listOf(627, 1776, 3588), days.map { d -> d.sumOf { it.planned } })
        assertEquals(
            "REVIEW F38, REVIEW J11, REVIEW F02, EXAMPLE F07, PRACTICE F07, PRACTICE F02, PRACTICE F33, STRETCH F02, PRACTICE F07, PRACTICE F02, PRACTICE F33, STRETCH F33, PRACTICE F07, PRACTICE F02, PRACTICE F33, PRACTICE F07, PRACTICE F02, PRACTICE F33, PRACTICE F07, SPEED speed-1, SPEED speed-2, BLOCK sprint",
            days[1].joinToString { "${it.kind} ${it.ref}" },
        )
        assertEquals(listOf(1.1, .4, .275, .04), skills.filter { it.stage != Stage.NEW }.associate { it.id to priority(it) }.let { m -> listOf("F02", "F33", "F13", "J11").map { String.format(java.util.Locale.ROOT, "%.3f", m.getValue(it)).toDouble() } })
    }

    @Test fun `another tier keeps what was done`() {
        val c = coach(); val day = World.monday; c.makePlan(day, Tier.BOLD, TrainingRule(), 9); var n = 0
        c.work(day, until = { n++ >= 9 }); val credit = c.memory.days.getValue(day).credit; val done = c.plan!!.slots.filter { it.state == SlotState.DONE }
        val light = c.changeTier(Tier.LIGHT)!!; assertTrue(light.slots.containsAll(done.map { d -> light.slots.first { it.id == d.id } })); assertEquals(credit, c.memory.days.getValue(day).credit)
        assertEquals(done.size, light.slots.count { it.state == SlotState.DONE })
        val medium = c.changeTier(Tier.MEDIUM)!!; assertEquals(done.size, medium.slots.count { it.state == SlotState.DONE }); assertEquals(medium.slots.size, medium.slots.map { it.id }.toSet().size)
        assertTrue(c.work(day)!! >= Tier.MEDIUM)
    }

    @Test fun `a missed review asks once more before it is graded`() {
        val c = coach(); val day = World.monday; c.makePlan(day, Tier.LIGHT, TrainingRule(), 3)
        val first = c.plan!!.slots.first { it.kind == Kind.PRACTICE }.ref; c.work(day, right = { it.ref != first })
        val card = c.memory.cards.getValue(Card.method(first)); assertEquals(1, card.interval); assertEquals(card.stability, 0.212, 1e-9)
        for ((again, grade) in listOf(true to 2, false to 1)) {
            val d = coach(); d.makePlan(day, Tier.LIGHT, TrainingRule(), 3); d.work(day, right = { it.ref != first }); val next = day.plusDays(1); d.makePlan(next, Tier.LIGHT, TrainingRule(), 4)
            val s = d.next(next)!!; assertEquals(Kind.REVIEW, s.kind); assertEquals(Card.method(first), s.ref)
            val miss = d.answer(s.id, Answer(false, 30_000), World.at(next, 0))!!; assertTrue(miss.second); assertFalse(miss.closed); assertEquals(0, miss.rows[0].credit); assertEquals("not graded yet", card.stability, d.memory.cards.getValue(s.ref).stability, 0.0)
            val t = d.next(next)!!; assertEquals(s.id, t.id); assertNotNull(t.itemId); assertTrue(t.itemId != s.itemId)
            val end = d.answer(t.id, Answer(again, 30_000), World.at(next, 1))!!; assertTrue(end.closed); assertEquals(s.planned, end.rows[0].credit)
            val fsrs = Fsrs(); assertEquals(fsrs.nextS(card.difficulty, card.stability, fsrs.recall(1, card.stability), grade), d.memory.cards.getValue(s.ref).stability, 1e-12)
        }
    }

    @Test fun `a rushed question is replaced three times and then left`() {
        val c = coach(); val day = World.monday; c.makePlan(day, Tier.LIGHT, TrainingRule(), 3); c.work(day, until = { it.kind == Kind.PRACTICE }); val s = c.next(day)!!; val seen = mutableSetOf<String>()
        repeat(4) { n -> val q = c.next(day)!!; assertEquals(s.id, q.id); assertTrue(seen.add(q.itemId!!)); assertEquals(n == 3, c.answer(q.id, Answer(true, 500), World.at(day, n))!!.closed) }
        assertEquals(SlotState.CLOSED, c.plan!!.slots.first { it.id == s.id }.state); assertEquals(0, c.plan!!.slots.first { it.id == s.id }.credited); assertNull("nothing was learned from it", c.memory.skills.getValue(s.ref).lastFour.firstOrNull())
    }

    @Test fun `words come back themselves and methods with another question`() {
        val c = coach(World.items().filter { it.skill == "ver.analogy" }); val day = World.monday; c.makePlan(day, Tier.LIGHT, TrainingRule(), 3); c.work(day, right = { false })
        val facts = c.memory.cards.values.filter { it.fact }; assertTrue(facts.size >= 4); val next = day.plusDays(1); c.makePlan(next, Tier.LIGHT, TrainingRule(review = 0.5), 3)
        val s = generateSequence { c.next(next)?.takeIf { it.kind == Kind.REVIEW }?.also { c.answer(it.id, Answer(true, 30_000), World.at(next, 0)) } }.toList()
        assertTrue(s.any { it.ref.startsWith("F:") }); s.filter { it.ref.startsWith("F:") }.forEach { assertEquals(it.ref, "F:" + it.itemId) }
    }

    @Test fun `questions about one text follow each other`() {
        val c = coach(World.items().filter { it.skill == "ver.reading" }); val day = World.monday; c.makePlan(day, Tier.LIGHT, TrainingRule(), 3); val shown = mutableListOf<EngineItem>()
        c.work(day, until = { s -> if (s.kind == Kind.PRACTICE) shown += c.memory.library[s.itemId]!!; false })
        val example = c.plan!!.slots.first { it.kind == Kind.EXAMPLE }.itemId!!
        shown.filter { it.stimulus != c.memory.library[example]!!.stimulus }.groupBy { it.stimulus }.values.forEach { q -> assertEquals(q.sortedBy { it.ordinal }, q); val at = shown.indexOf(q[0]); assertEquals(q, shown.subList(at, at + q.size)); assertTrue(q.size == 3 || q.last() == shown.last()) }
    }

    @Test fun `midnight and a wrong clock`() {
        val c = coach(); val day = World.monday; fun utc(s: String) = Instant.parse(s).toEpochMilli()
        assertEquals(day, c.day(utc("2027-01-04T16:59:59Z"))); assertEquals(day.plusDays(1), c.day(utc("2027-01-04T17:00:00Z")))
        c.makePlan(day, Tier.LIGHT, TrainingRule(), 1); c.free(120, utc("2027-01-04T16:59:00Z")); c.free(200, utc("2027-01-04T17:01:00Z"))
        assertEquals(listOf(120, 200), c.memory.days.values.map { it.credit })
        c.free(100, utc("2027-01-04T16:00:00Z")); assertEquals("one day back stays on the last day", listOf(120, 300), c.memory.days.values.map { it.credit }); assertEquals(Tier.LIGHT, c.reached(day.plusDays(1)))
        c.free(300, utc("2029-03-01T05:00:00Z")); assertEquals(3, c.memory.days.size)
        c.free(50, utc("2027-01-06T05:00:00Z")); assertEquals("days from the future move to the real one", mapOf(day to 120, day.plusDays(1) to 300, day.plusDays(2) to 350), c.memory.days.mapValues { it.value.credit }); assertTrue(c.memory.days.getValue(day.plusDays(2)).redated)
    }

    @Test fun `a plan finished without work does not count`() {
        fun plan(credited: Int) = List(20) { PlanSlot("$it", World.monday, it, Kind.PRACTICE, "a", .8, 1776 / 20, SlotState.CLOSED, credited = if (it == 0) credited else 0) }
        assertNull(finishedPlan(plan(1000), Tier.MEDIUM, p)); assertEquals(Tier.LIGHT, tierReached(1000, null)); assertEquals(Tier.MEDIUM, finishedPlan(plan(1400), Tier.MEDIUM, p)); assertNull(finishedPlan(plan(1400) + plan(0)[0].copy(state = SlotState.OPEN), Tier.MEDIUM, p))
        val c = coach(); c.makePlan(World.monday, Tier.LIGHT, TrainingRule(), 1); val slots = c.plan!!.slots; slots.forEachIndexed { i, s -> c.skip(s.id, World.at(World.monday, i)) }; assertNull(c.reached(World.monday))
    }

    @Test fun `a finished plan counts although some slots brought nothing`() {
        val c = coach(); val day = World.monday; val plan = c.makePlan(day, Tier.MEDIUM, TrainingRule(), 1); val drop = plan.slots.filter { it.kind == Kind.PRACTICE }.take(3).map { it.id }; var minute = 0; var last: Step? = null
        while (true) { val s = c.next(day) ?: break; val at = World.at(day, minute++); last = if (s.id in drop) c.skip(s.id, at) else when (s.kind) { Kind.EXAMPLE -> c.exampleRead(s.id, 30_000, at); Kind.SPEED -> c.drill(s.id, s.ref, 9, 0, 4, 60_000, at); Kind.BLOCK -> c.block(s.id, 420, at); else -> c.answer(s.id, Answer(true, 30_000), at) } }
        assertTrue(c.memory.days.getValue(day).credit < p.tier(Tier.MEDIUM).finish); assertEquals(Tier.MEDIUM, last!!.rows[0].planFinished); assertEquals(Tier.MEDIUM, c.reached(day))
    }

    @Test fun `a block may be continued until its time is used`() {
        val c = coach(); val day = World.monday; c.makePlan(day, Tier.MEDIUM, TrainingRule(), 1); val b = c.plan!!.slots.single { it.kind == Kind.BLOCK }
        assertFalse(c.block(b.id, 200, World.at(day, 1))!!.closed); val end = c.block(b.id, 900, World.at(day, 2))!!; assertTrue(end.closed); assertEquals(listOf(200, 220), listOf(200, end.rows[0].credit)); assertNull(c.block(b.id, 10, World.at(day, 3)))
    }

    @Test fun `a Check stops by its rules and says how sure it is`() {
        val library = Library(World.items(60), p)
        for (ability in listOf(-1.5, 0.0, 1.5)) repeat(10) { seed ->
            var n = 0; val c = Coach(EngineMemory(library)) { "c${n++}" }; val rng = Random(seed); c.startCheck(AbilityDomain.NUM, false, seed.toLong(), World.at(World.monday, 0)); var reason: Stop? = null
            while (reason == null) { val next = c.checkNext()!!; reason = c.picker.stop(c.memory.check!!, next); if (reason != null) break; val q = next.item!!; val h = c.memory.hardness(q); c.answerCheck(q.id, Answer(rng.nextDouble() < pCorrect(ability - h.b, aEff(0.0), h.guess), 30_000), World.at(World.monday, n), null) }
            val (_, s) = c.endCheck(reason!!, World.at(World.monday, n), null)!!; val r = s.result!!; assertTrue("${r.answers.size}", r.answers.size in p.check.min..p.check.max); assertTrue(r.used); assertTrue("${r.mean} for $ability", abs(r.mean - ability) < 3 * r.se)
            assertEquals(r.answers.size, r.answers.map { it.itemId }.toSet().size); r.answers.groupingBy { library[it.itemId]!!.template }.eachCount().values.forEach { assertTrue(it <= 2) }
            assertEquals(r.mean, c.memory.abilities.getValue(AbilityDomain.NUM).mean, 0.0); assertTrue("credit for the work", s.rows[0].credit > 600)
        }
        // Three rushed answers: the result is kept but changes nothing.
        var n = 0; val c = Coach(EngineMemory(library)) { "c${n++}" }; c.startCheck(AbilityDomain.NUM, false, 1, World.at(World.monday, 0)); var reason: Stop? = null
        while (reason == null) { val next = c.checkNext()!!; reason = c.picker.stop(c.memory.check!!, next); if (reason == null) c.answerCheck(next.item!!.id, Answer(true, if (n < 5) 300 else 30_000), World.at(World.monday, n), null) }
        val r = c.endCheck(reason, World.at(World.monday, n), null)!!.second.result!!; assertTrue(r.lowEffort); assertFalse(r.used); assertTrue(c.memory.abilities.isEmpty())
        // Left after four questions: thrown away, but the questions count as seen.
        c.startCheck(AbilityDomain.NUM, false, 1, World.at(World.monday, 99)); val before = c.memory.seen.size; repeat(4) { c.answerCheck(c.checkNext()!!.item!!.id, Answer(true, 30_000), World.at(World.monday, 100), null) }
        val left = c.endCheck(Stop.EXPIRED, World.at(World.monday, 200), null)!!.second; assertFalse(left.result!!.used); assertTrue(left.rows.isEmpty()); assertEquals(before + 4, c.memory.seen.size)
    }

    @Test fun `the placement asks six questions and the first practice starts from it`() {
        val c = coach(); c.startCheck(AbilityDomain.SPA, true, 1, World.at(World.monday, 0)); var n = 0
        while (c.picker.stop(c.memory.check!!, c.checkNext()!!) == null) c.answerCheck(c.checkNext()!!.item!!.id, Answer(true, 30_000), World.at(World.monday, n++), null)
        assertEquals(6, n); c.endCheck(Stop.MAX_ITEMS, World.at(World.monday, n), null); val a = c.memory.abilities.getValue(AbilityDomain.SPA); val start = c.memory.rating("spa.mirror", World.monday)
        assertEquals(a.mean - 0.25, start.r, 1e-12); assertEquals(minOf(1.0, a.variance + 0.25), start.v, 1e-12); assertEquals(-0.25, c.memory.rating("num.rate", World.monday).r, 0.0)
    }

    @Test fun `when a Check is offered`() {
        val c = coach(World.items(60)); var day = World.monday
        repeat(7) { assertNull(c.planner.checkOffer(day, null, emptyList())); c.free(1700, World.at(day, 0)); day = day.plusDays(1) }
        val t = Target("PE", Positions.cluster("PE")!!.weights, null, Bar.ABOVE, true, null)
        assertEquals("nothing measured yet, so the first domain", AbilityDomain.IND, c.planner.checkOffer(day, null, emptyList())); assertEquals("most to gain", AbilityDomain.IND, c.planner.checkOffer(day, t, emptyList()))
        assertNull("not in the two weeks before the test", c.planner.checkOffer(day, t.copy(exam = day.plusDays(14)), emptyList())); assertNotNull(c.planner.checkOffer(day, t.copy(exam = day.plusDays(15)), emptyList()))
        assertNull("seven more days first", c.planner.checkOffer(day, t, listOf(Measured(AbilityDomain.IND, day.minusDays(1), 0.0, 0.4))))
        assertFalse("no domain twice in two weeks", AbilityDomain.IND in c.planner.checkable(day, listOf(Measured(AbilityDomain.IND, day.minusDays(13), 0.0, 0.4)))); assertTrue(AbilityDomain.IND in c.planner.checkable(day, listOf(Measured(AbilityDomain.IND, day.minusDays(14), 0.0, 0.4))))
        assertFalse("too few new questions", coach(World.items(7)).picker.enoughForCheck(AbilityDomain.NUM))
    }

    @Test fun `a question with a wrong key is forgotten, its credit stays`() {
        val items = World.items(); val c = coach(items); val day = World.monday; c.makePlan(day, Tier.LIGHT, TrainingRule(), 3); val rows = mutableListOf<LogEvent>(); var minute = 0
        while (true) { val s = c.next(day) ?: break; val at = World.at(day, minute++); rows += when (s.kind) { Kind.EXAMPLE -> c.exampleRead(s.id, 30_000, at); Kind.SPEED -> c.drill(s.id, s.ref, 9, 0, 4, 60_000, at); else -> c.answer(s.id, Answer(false, 30_000), at) }!!.rows.map { LogEvent.Row(it) } }
        val bad = rows.map { (it as LogEvent.Row).row }.first { it.kind == Kind.PRACTICE }; val fixed = Library(items.map { if (it.id == bad.itemId) it.copy(active = false, badKey = true) else it }, p); val m = replay(fixed, rows)
        assertEquals(c.memory.days, m.days); assertTrue(m.skills.getValue(bad.skillId!!).rating > c.memory.skills.getValue(bad.skillId!!).rating); assertTrue(bad.itemId in m.seen)
    }

    @Test fun `what comes next when a skill has no question left`() {
        val few = World.items().filter { it.skill == "num.series" || it.skill == "ver.true_false" }.groupBy { it.skill }.flatMap { it.value.take(5) }; val c = coach(few); val day = World.monday
        c.makePlan(day, Tier.MEDIUM, TrainingRule(blocks = false), 1); val shown = mutableListOf<String>(); c.work(day, until = { s -> if (s.kind == Kind.PRACTICE) shown += s.itemId!!; false })
        assertEquals("no question comes twice", shown.size, shown.toSet().size); assertTrue(shown.size in 8..10); assertTrue(c.plan!!.slots.any { it.state == SlotState.CLOSED }); assertTrue(c.plan!!.open.isEmpty())
    }

    @Test fun `rest days and the state of each day`() {
        val m = World.monday; val s = evaluateStreak(mapOf(m to Tier.LIGHT, m.plusDays(1) to null, m.plusDays(3) to Tier.LIGHT), m.plusDays(4), isRest = { it.dayOfWeek == DayOfWeek.WEDNESDAY })
        assertEquals(listOf(DayState.DONE, DayState.MISSED, DayState.REST, DayState.DONE, DayState.PENDING), s.days.values.toList()); assertEquals(1, s.current)
    }

    @Test fun `suggesting another tier`() {
        fun days(n: Int, hit: Int, right: Int = 8, leftover: Int = 0) = List(n) { PastDay(Tier.MEDIUM, if (it < hit) Tier.MEDIUM else Tier.LIGHT, leftover, right, 10) }
        assertNull(suggestTier(days(6, 0), p)); assertEquals(Tier.LIGHT, suggestTier(days(7, 3), p)); assertNull(suggestTier(days(7, 4), p)); assertNull(suggestTier(days(7, 5), p)); assertEquals(Tier.BOLD, suggestTier(days(7, 6), p))
        assertNull("too hard already", suggestTier(days(7, 7, right = 7), p)); assertNull("reviews pile up", suggestTier(days(7, 7, leftover = 1), p))
    }

    @Test fun `credit for work outside the plan`() { assertEquals(listOf(30, 120, 180, 0), listOf(activeCredit(30_000, 40, p), activeCredit(500_000, 40, p), activeCredit(500_000, null, p), activeCredit(-5, 40, p))) }

    @Test fun `honest predictions`() {
        val rng = Random(3); val good = List(4000) { rng.nextDouble(0.2, 0.95).let { q -> q to (rng.nextDouble() < q) } }; val h = honesty(good, p.copy(mon = p.mon.copy(window = 4000))); assertTrue(h.error < 0.04); assertFalse(h.alarm)
        val off = honesty(List(200) { 0.9 to (it % 2 == 0) }, p); assertEquals(0.4, off.error, 1e-9); assertTrue(off.alarm); assertEquals(0.5 * 0.01 + 0.5 * 0.81, off.brier, 1e-9)
    }
}

class TargetTest {
    private val p = World.p
    private val known = World.items().map { it.skill }.toSet() + setOf("spa.entangled", "spa.paper_fold", "ver.vocabulary_id")

    @Test fun `weights of the clusters and of the shipped layout`() {
        assertEquals(30, Positions.clusters.size); assertEquals(30, Positions.clusters.map { it.code }.toSet().size); Positions.clusters.forEach { assertEquals(it.code, 1.0, it.weights.values.sum(), 1e-9); assertEquals(AbilityDomain.CORE.toSet(), it.weights.keys) }
        val w = Positions.layouts.single().weights()!!; listOf(AbilityDomain.IND to .25, AbilityDomain.SPA to .25, AbilityDomain.NUM to .25, AbilityDomain.DED to .115, AbilityDomain.VER to .135).forEach { (d, v) -> assertEquals(v, w.getValue(d), 1e-12) }
        assertEquals(emptyList<LayoutFault>(), Positions.layouts.single().faults(p, known)); assertEquals(Positions.layouts.single(), TestLayout.read(Positions.layouts.single().write()))
    }
    @Test fun `a layout with mistakes is refused`() {
        val l = TestLayout("mine", listOf(LayoutPart("A", 10, mapOf(AbilityDomain.NUM to .6, AbilityDomain.VER to .5)), LayoutPart("B", 10, mapOf(AbilityDomain.NUM to 1.004), listOf("num.nothing")), LayoutPart("Interview", 3)))
        assertEquals(listOf("SharesNotOne", "UnknownSkill"), l.faults(p, known).map { it.javaClass.simpleName }); assertNull(TestLayout("x", listOf(LayoutPart("Interview", 3))).weights())
    }

    private fun memory(theta: List<Double>, se: List<Double>, speed: Double = .1) = EngineMemory(Library(World.items(), p)).also { m ->
        AbilityDomain.CORE.forEachIndexed { i, d -> m.abilities[d] = AbilityState(d, theta[i], se[i] * se[i], World.monday, 0, "c$i") }
        World.items().map { it.skill }.toSet().forEach { m.skills[it] = SkillState(it, 0.0, .5, .5, Stage.PRACTISE, speed = speed, speedCount = 9) }
    }
    @Test fun `the worked example of a position`() {
        val theta = listOf(.60, .10, .40, .90, .30); val se = listOf(.44, .45, .43, .44, .45); val meter = PositionMeter(memory(theta, se)); val day = World.monday
        val t = Target("MEE", Positions.cluster("MEE")!!.weights, null, Bar.ABOVE, true, null); val done = AbilityDomain.CORE.mapIndexed { i, d -> Measured(d, day, theta[i], se[i]) }; val none = meter.shift(emptyList())
        val r = meter.readiness(t, done, day, none); assertEquals(.2511, r.composite!!.value, 5e-5); assertEquals(.2865, r.probability!!, 5e-5); assertEquals(Readiness.Label.CLOSE, r.label)
        assertEquals(.8276, meter.readiness(t.copy(bar = Bar.CUT), done, day, none).probability!!, 5e-5); assertEquals(Readiness.Label.ABOVE, meter.readiness(t.copy(bar = Bar.CUT), done, day, none).label); assertEquals(Readiness.Label.BELOW, meter.readiness(t.copy(bar = Bar.TOP), done, day, none).label)
        assertEquals(AbilityDomain.SPA, meter.bestNext(t)); listOf(.7924, 1.5, 1.2895, .5, .8216).forEachIndexed { i, f -> assertEquals(f, meter.focus(t).getValue(AbilityDomain.CORE[i]), 5e-5) }; assertEquals(.5, meter.focus(t).getValue(AbilityDomain.MEM), 0.0)
        val shift = meter.shift(listOf(RealResult("1", "x", day, Band.ABOVE, r.composite!!))); assertEquals(.3769, shift.value, 5e-5); assertEquals(.0952, shift.variance, 5e-5); val after = meter.readiness(t, done, day, shift); assertEquals(.5868, after.probability!!, 5e-5); assertEquals(Readiness.Label.CLOSE, after.label)
        val old = meter.readiness(t, done, day.plusDays(61), none); assertEquals(Readiness.Label.NOT_ENOUGH, old.label); assertEquals("only domains that weigh enough", AbilityDomain.CORE - AbilityDomain.VER, old.missing)
        assertNotNull(meter.compositeNear(t, done, day.minusDays(30))); assertNull(meter.compositeNear(t, done, day.minusDays(31)))
        assertEquals(Readiness.Label.NOT_ENOUGH, meter.readiness(t.copy(cluster = null), done, day, none).label); assertTrue(meter.focus(null).values.all { it == 1.0 }); assertNull(meter.bestNext(null))
    }
    @Test fun `what a date for the test would open`() {
        val layout = Positions.layouts.single(); val items = known.flatMap { s -> List(20) { i -> EngineItem("$s$i", "adu", s, i % 5 + 1, options = 4, seconds = 40) } } + layout.parts.flatMap { it.skills }.distinct().filter { it !in known }.flatMap { s -> List(20) { i -> EngineItem("$s$i", "adu", s, i % 5 + 1, options = 4, seconds = 40) } }
        val planner = Planner(EngineMemory(Library(items, p))); val day = World.monday; fun t(n: Long) = Target(null, emptyMap(), layout, Bar.ABOVE, true, day.plusDays(n))
        assertEquals(16, layout.parts.sumOf { it.skills.size }); assertEquals(listOf(6, 16, 16), Tier.entries.map { planner.forecast(planner.input(day, TrainingRule(), t(4)), it) }); assertEquals(listOf(16, 16, 16), Tier.entries.map { planner.forecast(planner.input(day, TrainingRule(), t(11)), it) })
    }
}

class ExamPlanTest {
    private val jakarta = ZoneId.of("Asia/Jakarta")
    private fun at(s: String) = java.time.LocalDateTime.parse(s).atZone(jakarta).toInstant()
    @Test fun `the latest safe start`() { assertEquals(at("2027-03-10T13:45"), ExamPlans.latestStart(at("2027-03-10T17:00"), listOf(30, 15, 15, 65))) }
    @Test fun `one suggestion a day`() {
        val d = ExamDates(at("2027-03-10T08:00"), at("2027-03-10T17:00"), jakarta); val parts = listOf(ExamPart(0, "A", 30, listOf(.9, .5, .1)), ExamPart(1, "B", 15), ExamPart(2, "C", 15, listOf(.4)), ExamPart(3, "D", 65))
        fun on(s: String, p: List<ExamPart> = parts, asked: Boolean = false) = ExamPlans.advice(d, p, true, asked, at(s))
        assertEquals(ExamAdvice.Weekly(parts[1]), on("2027-02-23T10:00")); assertEquals(ExamAdvice.Daily(parts[1]), on("2027-02-24T10:00")); assertEquals(ExamAdvice.Daily(parts[1]), on("2027-03-06T10:00"))
        assertEquals(ExamAdvice.AllParts(true), on("2027-03-07T10:00")); assertEquals(ExamAdvice.Repair(listOf(parts[1], parts[3])), on("2027-03-08T23:59")); assertEquals("never tried anything", ExamAdvice.Daily(ExamPart(0, "A", 30)), on("2027-03-08T10:00", parts.map { it.copy(shares = emptyList()) }.let { l -> listOf(l[0].copy(name = "A")) + l.drop(1) }))
        assertEquals(ExamAdvice.Short, on("2027-03-09T10:00")); assertEquals(ExamAdvice.Short, on("2027-03-10T07:00")); assertEquals("the check of the phone needs no parts", ExamAdvice.Short, on("2027-03-09T10:00", emptyList())); assertNull(on("2027-03-08T10:00", emptyList())); assertEquals(ExamAdvice.Window(at("2027-03-10T13:45")), on("2027-03-10T09:00")); assertEquals(ExamAdvice.AskResult, on("2027-03-10T17:00")); assertNull(on("2027-03-11T17:00", asked = true))
        assertEquals("C", ExamPlans.weakest(parts.filter { it.shares.isNotEmpty() }).first().name)
    }
}
