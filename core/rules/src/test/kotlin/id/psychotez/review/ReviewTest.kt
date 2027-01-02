package id.psychotez.review

import id.psychotez.board.Board
import id.psychotez.board.ChainBoard
import id.psychotez.board.Chain
import id.psychotez.board.Makers
import id.psychotez.board.Marked
import id.psychotez.board.Picked
import id.psychotez.board.RoutingBoard
import id.psychotez.board.SheetsBoard
import id.psychotez.board.TilesBoard
import id.psychotez.board.Walk
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewTest {
    private fun words(t: String) = listOf<Block>(Block.Text(listOf(Run(t))))
    private fun choice(stem: String, options: List<String>, right: Int) = Question(QuestionRef.Book("x", "ver"), ItemBody(stem = words(stem), response = Response.Choice(options.mapIndexed { i, t -> Option("${'A' + i}", words(t)) })), ItemType.SINGLE_CHOICE, emptyList(), AnswerKey.Choice(listOf("${'A' + right}")), emptyList(), null, null)
    private fun typed(stem: String, key: String, kind: FieldKind = FieldKind.DECIMAL) = Question(QuestionRef.Book("x", "num"), ItemBody(stem = words(stem), response = Response.Fields(listOf(Field("v", "", kind)))), ItemType.NUMERIC, emptyList(), AnswerKey.Fields(mapOf("v" to listOf(key))), emptyList(), null, null)
    private fun find(q: Question, answer: Answer?, timedOut: Boolean = false, millis: Long = 30_000, target: Int? = 60, penalty: Boolean = false) = Mistakes.find(q, answer, timedOut, millis, target, penalty).map { it.code }.toSet()
    private fun pick(id: String) = Answer.Choice(listOf(id))

    // ---- the same test twice ----
    @Test fun twentyQuestionsCanBeChance() {
        val c = compare(Share(12, 20), Share(16, 20), 40.0, 31.6)!!
        assertEquals(20, c.points); assertEquals(1.38, c.z!!, 0.005); assertFalse(c.clear); assertEquals(-8, c.seconds)
    }
    @Test fun aHundredQuestionsAreClear() { val c = compare(Share(60, 100), Share(80, 100))!!; assertEquals(3.09, c.z!!, 0.005); assertTrue(c.clear); assertNull(c.seconds) }
    @Test fun allRightTwiceNeedsNoComparison() { val c = compare(Share(5, 5), Share(20, 20))!!; assertNull(c.z); assertEquals(0, c.points); assertFalse(c.clear); assertNull(compare(Share(0, 0), Share(3, 5))) }

    // ---- time ----
    @Test fun timeMeetsRightAndWrong() {
        fun t(right: Boolean?, s: Int, empty: Boolean = false) = Timed(0, right, empty, s * 1000L, 40)
        assertEquals(listOf(Pace.SECURE, Pace.SLOW, Pace.HASTY, Pace.NOT_YET), listOf(t(true, 40), t(true, 41), t(false, 12), t(false, 90)).map { it.pace })
        assertNull(t(null, 30).pace); assertNull(t(false, 30, empty = true).pace); assertNull(Timed(0, true, false, 9_000, null).pace)
        assertTrue(t(true, 80).sink); assertFalse(t(true, 79).sink)
    }
    @Test fun theClockOfTheTestSetsTheTarget() {
        val s = PackSection(Both("A", "A"), count = 30, seconds = 600, secondsFirst = 75, secondsNext = 45, groupSize = 3); val p = Pack("p", title = Both("P", "P"), clock = ClockKind.TOTAL, seconds = 1020, sections = listOf(s))
        assertEquals(34, p.target(0, 4, 60)); assertEquals(20, p.copy(clock = ClockKind.SECTION).target(0, 4, 60)); assertEquals(listOf(75, 45), p.copy(clock = ClockKind.ITEM).let { listOf(it.target(0, 3, 60), it.target(0, 4, 60)) })
        assertEquals(60, p.copy(clock = ClockKind.NONE).target(0, 4, 60)); assertEquals(60, p.copy(sections = listOf(s.copy(count = null))).target(0, 4, 60)); assertNull(p.copy(clock = ClockKind.NONE).target(0, 4, 0))
    }

    // ---- kinds of mistakes ----
    @Test fun slipsInACalculation() {
        fun slip(given: String, key: String) = Mistakes.isSlip(given.toBigDecimal(), key.toBigDecimal())
        assertTrue(slip("1284", "1248")); assertTrue(slip("12.5", "125")); assertTrue(slip("12500", "12.5")); assertTrue(slip("1260", "1248")); assertTrue(slip("5.4", "4.5"))
        assertFalse("a rounding", slip("1250", "1248")); assertFalse("a rounding", slip("12.5", "12.48")); assertFalse("a rounding", slip("1200", "1248")); assertFalse(slip("1300", "1248")); assertFalse(slip("0", "3")); assertFalse(slip("1482", "1248"))
        assertEquals(setOf(Mistake.ARITHMETIC_SLIP), find(typed("Total?", "1248"), Answer.Fields(mapOf("v" to "1284")))); assertEquals(emptySet<Mistake>(), find(typed("Total?", "1248"), Answer.Fields(mapOf("v" to "900"))))
    }
    @Test fun slipsInPrintedOptions() {
        val q = choice("Berapa totalnya?", listOf("Rp 1.248", "Rp 1.284", "Rp 2.100", "Rp 12.480"), 0)
        assertEquals(setOf(Mistake.ARITHMETIC_SLIP), find(q, pick("B"))); assertEquals(emptySet<Mistake>(), find(q, pick("C"))); assertEquals(setOf(Mistake.ARITHMETIC_SLIP), find(q, pick("D")))
        assertEquals("words are no numbers", emptySet<Mistake>(), find(choice("?", listOf("12 people in 3 rooms", "21 people in 3 rooms"), 0), pick("B")))
    }
    @Test fun falseIsNotCannotSay() {
        for (names in listOf(listOf("True", "False", "Cannot say"), listOf("Benar", "Salah", "Tidak dapat disimpulkan"), listOf("Ya", "Tidak", "Informasi tidak cukup"))) {
            assertEquals(setOf(Mistake.FALSE_VS_CANNOT_SAY), find(choice("The shop sells shoes.", names, 2), pick("B"))); assertEquals(setOf(Mistake.FALSE_VS_CANNOT_SAY), find(choice("The shop sells shoes.", names, 1), pick("C")))
            assertEquals("True for Cannot say is another mistake", emptySet<Mistake>(), find(choice("The shop sells shoes.", names, 2), pick("A")))
        }
        assertEquals("only two answers", emptySet<Mistake>(), find(choice("?", listOf("False", "Cannot say"), 0), pick("B")))
    }
    @Test fun aNotIsOnlyAHint() {
        val q = choice("Which of these is NOT a fruit?", listOf("Apple", "Chair", "Pear"), 1); val tags = Mistakes.find(q, pick("A"), false, 30_000, 60, false)
        assertEquals(listOf(Mistake.REVERSE_ITEM_MISREAD), tags.map { it.code }); assertTrue(tags.single().suggested)
        assertEquals(emptySet<Mistake>(), find(choice("A note on notable things", listOf("a", "b"), 0), pick("B")))
        assertEquals(setOf(Mistake.REVERSE_ITEM_MISREAD), find(choice("Semua benar, kecuali …", listOf("a", "b"), 0), pick("B")))
    }
    @Test fun theClockAndBlindGuesses() {
        val q = choice("?", listOf("a", "b"), 0)
        assertEquals(setOf(Mistake.TIMEOUT_PER_QUESTION), find(q, null, timedOut = true)); assertEquals(setOf(Mistake.AON_BLIND_GUESS_PENALTY), find(q, pick("B"), millis = 9_000, target = 40, penalty = true))
        assertEquals("no penalty", emptySet<Mistake>(), find(q, pick("B"), millis = 9_000, target = 40)); assertEquals("long enough", emptySet<Mistake>(), find(q, pick("B"), millis = 10_000, target = 40, penalty = true))
    }

    /** Looks for a wrong answer of the wanted kind in questions that the app builds itself. */
    private fun <T : Any, S : Any> built(maker: String, board: Board<T, S>, wrong: (T) -> List<S>): Map<Set<Mistake>, Int> = (1L..30L).flatMap { seed ->
        val m = Makers.of(maker).make(3, seed, Lang.EN); val q = Question(QuestionRef.Own(m), m.body, m.type, m.shared, m.key, m.why, m.task, null); val t = board.readTask((m.body.response as Response.Play).task)
        wrong(t).filter { board.points(t, it) < 1 }.map { find(q, Answer.Play(board.write(it))) }
    }.groupingBy { it }.eachCount()

    @Test fun theMakerKnowsHowAWrongAnswerCameAbout() {
        val tiles = built("rotation", TilesBoard) { t -> val other = t.tiles.indices.first { TilesBoard.slip(t, it) == TilesBoard.Slip.MIRRORED }; listOf(Marked(t.key.drop(1).toSet() + other)) }
        assertEquals(mapOf(setOf(Mistake.MIRROR_VS_ROTATION) to 30), tiles)
        val sheets = built("paper_choice", SheetsBoard) { t -> t.options.indices.map(::Picked) }; assertTrue("$sheets", sheets.keys.any { Mistake.PAPER_FOLD_AXIS_ERROR in it })
        val routes = built("routing", RoutingBoard) { t -> t.rules.indices.map { e -> Walk((0..e).map { it == e }) } }; assertTrue("$routes", setOf(Mistake.IGNORED_FIRST_MATCH_RULE) in routes.keys && emptySet<Mistake>() in routes.keys)
val chains = built("chain", ChainBoard) { t -> val right = ChainBoard.solution(t)!!.at; listOf(Chain(listOf(right[0]) + right.drop(2) + right[1]), Chain(listOf(0) + right.drop(1).reversed())) }
        assertTrue("$chains", (chains[setOf(Mistake.EARLY_DOMINO_CARRYOVER)] ?: 0) in 15..45)
    }
    @Test fun aMissedOverlap() { val m = Makers.of("diary").make(2, 5, Lang.EN); val q = Question(QuestionRef.Own(m), m.body, m.type, m.shared, m.key, m.why, m.task, null); val wrong = (m.body.response as Response.Choice).options.first { it.id !in (m.key as AnswerKey.Choice).ids }.id; assertEquals(setOf(Mistake.DIARY_OVERLAP_MISS), find(q, pick(wrong))) }
}
