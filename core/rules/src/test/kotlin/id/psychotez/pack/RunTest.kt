package id.psychotez.pack

import id.psychotez.content.model.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTest {
    private val t = Both("Bagian", "Part")
    private val a = Answer.Choice(listOf("A"))
    private fun pack(clock: ClockKind, vararg parts: PackSection, seconds: Int? = null, back: Back = Back.NO, onTimeout: OnTimeout = OnTimeout.SUBMIT_SELECTED, wrong: Int = 0) =
        Pack("x", title = t, clock = clock, seconds = seconds, sections = parts.toList(), back = back, onTimeout = onTimeout, wrongPoints = wrong)
    private fun start(p: Pack, mode: RunMode = RunMode.SIMULATION, factor: Double? = 1.0) = Run.start(p, mode, factor, p.sections.map { it.count ?: 0 }).begin(5_000)

    @Test fun oneClockPerQuestionReachesZero() {
        for (rule in OnTimeout.entries) {
            val p = pack(ClockKind.ITEM, PackSection(t, count = 2, secondsFirst = 90, secondsNext = 75, groupSize = 3), onTimeout = rule)
            var r = start(p); assertEquals(90_000L, r.remaining(5_000)); r = r.answer(a); assertEquals(0L, r.remaining(95_000))
            r = r.timeUp(95_000); assertEquals(1, r.at); assertEquals(75_000L, r.remaining(95_000))
            assertTrue(r.slots[0].timedOut); assertEquals(90_000L, r.slots[0].activeMs)
            val m = p.mark(r.slots[0], 1.0); assertEquals(rule == OnTimeout.SUBMIT_SELECTED, m.right); assertFalse(m.empty)
            // Nothing selected is empty under both rules.
            assertTrue(p.mark(r.timeUp(170_000).parts[0].slots[1], 0.0).empty)
        }
    }

    @Test fun aSectionLocksAtZero() {
        val p = pack(ClockKind.SECTION, PackSection(t, count = 3, seconds = 60), PackSection(t, count = 2, seconds = 30), back = Back.SECTION)
        var r = start(p).answer(a).submit(15_000).answer(a)
        assertEquals(50_000L, r.remaining(15_000))
        r = r.timeUp(65_000); assertEquals(Phase.PART, r.phase); assertEquals(1, r.part)
        assertEquals("the card between two parts costs no time", 30_000L, r.remaining(99_000))
        r = r.begin(100_000); assertEquals(30_000L, r.remaining(100_000)); assertEquals(20_000L, r.remaining(110_000))
        assertEquals("only questions of the open part can be reached", 1, r.goTo(1, 101_000).part)
        assertEquals(2, r.parts[0].slots.count { it.submitted }); assertFalse(r.parts[0].slots[2].seen)
        assertEquals(Phase.FINISHED, r.timeUp(130_000).phase)
    }

    @Test fun trainingStopsTheClockWhileTheAnswerIsShown() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 2), seconds = 100); var r = start(p, RunMode.TRAINING).answer(a).submit(15_000)
        assertEquals(Phase.CHECKED, r.phase); assertEquals(90_000L, r.remaining(60_000))
        r = r.next(60_000); assertEquals(90_000L, r.remaining(60_000)); r = r.pause(70_000); assertEquals(80_000L, r.remaining(200_000)); r = r.resume(200_000)
        r = r.answer(a).submit(205_000); assertEquals(15_000L, r.slot.activeMs); assertEquals(Phase.FINISHED, r.next(210_000).phase)
        assertEquals("a pause exists only in training", Phase.RUNNING, start(p).pause(9_000).phase)
    }

    @Test fun goingBackKeepsTimeAndFlags() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 3), seconds = 100, back = Back.YES)
        var r = start(p).answer(a).flag().submit(10_000).skip(12_000).answer(a).submit(20_000)
        assertEquals(Phase.OVERVIEW, r.phase); assertTrue(r.slots[0].flagged); assertEquals(85_000L, r.remaining(20_000))
        r = r.goTo(1, 25_000).answer(a).submit(26_000); assertEquals(2, r.at); assertEquals(3_000L, r.slots[1].activeMs)
        r = r.overview(27_000).endPart(28_000); assertEquals(Phase.FINISHED, r.phase); assertEquals(3, r.slots.count { it.submitted })
        assertEquals("without going back the call does nothing", 1, start(pack(ClockKind.TOTAL, PackSection(t, count = 3), seconds = 100)).skip(6_000).goTo(0, 7_000).at)
    }

    @Test fun questionsThatAreChosenOneByOne() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 2, pick = PickKind.ADAPTIVE), seconds = 100)
        var r = Run.start(p, RunMode.SIMULATION, 1.0, listOf(1)).begin(0).answer(a).submit(5_000)
        assertTrue(r.waits); r = r.add().next(5_100); assertEquals(1, r.at); assertFalse(r.waits)
        assertEquals(Phase.FINISHED, r.answer(a).submit(9_000).phase)
        val endless = Run.start(pack(ClockKind.TOTAL, PackSection(t, count = null), seconds = 10), RunMode.SIMULATION, 1.0, listOf(1)).begin(0).answer(a).submit(5_000)
        assertTrue(endless.waits); assertEquals(Phase.FINISHED, endless.timeUp(10_000).phase)
    }

    @Test fun extraTimeAndNoLimit() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 1), seconds = 100)
        assertEquals(150_000L, start(p, factor = 1.5).remaining(5_000)); assertNull(start(p, factor = null).remaining(5_000))
    }

    @Test fun pointsWithAndWithoutThePenalty() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 17), seconds = 100, wrong = -1); val done = Slot(a, submitted = true)
        val s = p.score(List(10) { p.mark(done, 1.0) } + List(4) { p.mark(done, 0.0) } + List(3) { p.mark(Slot(), 0.0) })
        assertEquals(6.0, s.points, 0.0); assertEquals(10.0, s.plain, 0.0); assertEquals(listOf(10, 4, 3), listOf(s.right, s.wrong, s.empty))
        assertEquals("a question without a key counts nowhere", 1, p.score(listOf(p.mark(done, null))).unscored)
        assertEquals("an untouched question is empty even when no tick would be right", 0, p.score(listOf(p.mark(Slot(), 1.0))).right)
    }

    @Test fun aBankThatIsTooSmall() {
        val p = pack(ClockKind.TOTAL, PackSection(t, count = 40), seconds = 1_200)
        assertEquals(listOf(25, 750), p.shortened(mapOf(0 to 25)).let { listOf(it.questions, it.seconds) })
        val two = pack(ClockKind.SECTION, PackSection(t, count = 10, seconds = 600), PackSection(t, count = 10, seconds = 600)).shortened(mapOf(0 to 0, 1 to 5))
        assertEquals(listOf(5 to 300), two.sections.map { it.count to it.seconds })
    }

    @Test fun readsThePackOfTheSpecification() {
        val p = PackJson.decodeFromString(Pack.serializer(), """{"id":"kf-num","v":1,"title":{"en":"Numerical, one clock per question","id":"Numerik, waktu per soal"},"formatOf":"Korn Ferry Elements Numerical","origin":"SECOND_HAND","checkedOn":"2026-12-31",
            "clock":"ITEM","calculator":true,"scratchpad":true,"back":false,"wrongPoints":0,"onTimeout":"SUBMIT_SELECTED","sections":[{"title":{"en":"Tables","id":"Tabel"},"count":12,"groupSize":3,"secondsFirst":90,"secondsNext":75,
            "pick":"ADAPTIVE","source":[{"skills":["num.table","num.chart","num.financials"],"types":["SINGLE_CHOICE","NUMERIC"]},{"generator":"table_statement"}]}]}""")
        assertEquals(12, p.questions); assertEquals(4 * (90 + 75 + 75), p.totalSeconds); assertEquals(Back.NO, p.back)
        assertEquals(p, PackJson.decodeFromString(Pack.serializer(), PackJson.encodeToString(Pack.serializer(), p)))
        val endless = p.copy(back = Back.SECTION, sections = listOf(p.sections[0].copy(count = null)))
        assertEquals(endless, PackJson.decodeFromString(Pack.serializer(), PackJson.encodeToString(Pack.serializer(), endless))); assertNull(endless.questions)
    }

    @Test fun calculator() {
        fun r(s: String) = Calculator.result(s)?.stripTrailingZeros()?.toPlainString()
        assertEquals("14", r("2 + 3 × 4")); assertEquals("20", r("(2+3)×4")); assertEquals("0.3", r("0.1+0.2")); assertEquals("220", r("200+10%")); assertEquals("20", r("200×10%"))
        assertEquals("-6", r("−2×3")); assertEquals("0.3333333333333333", r("1÷3")); assertNull(r("1÷0")); assertNull(r("2+")); assertNull(r("1.2.3")); assertEquals("10", r("(2+3)×2"))
    }

    @Test fun easierQuestionsForSomebodyWithLowAbility() {
        val cells = (1..5).map { CellKey("adu", "num.series", it, 5) }; val rng = kotlin.random.Random(1)
        fun mean(ability: Double) = (1..400).map { pickCell(cells + (6..9).map { n -> CellKey("adu", "num.series", null, n) }, ability, rng)!!.level ?: 2 }.average()
        assertTrue(mean(-2.0) < mean(2.0))
        assertEquals("a skill that came up is left out until the others had their turn", "b", pickCell(listOf(CellKey("x", "a", 1, 4), CellKey("x", "b", 1, 4)), 0.0, rng, mapOf("a" to 1))!!.skill)
        assertEquals(-0.25, StartDifficulty.of("adu", "num.series", 2), 0.0); assertEquals(1.5, StartDifficulty.of("ugb", "log.proof", null), 0.0); assertEquals(0.0, StartDifficulty.of("sova", "num.table", null), 0.0)
    }
}
