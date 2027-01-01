package id.psychotez.ai

import id.psychotez.content.model.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskTest {
    private val sum = Exercise("A shop sells 3 pens for 12 dollars. How much is one pen?", listOf(Choice("A", "3"), Choice("B", "4"), Choice("C", "6")), "B", "C")

    @Test fun aSavedTextBelongsToExactlyOneRequest() {
        val ask = AiAsk.Explain("q1", sum, Lang.EN); val id = ask.id(AiPlace.CLAUDE, "m")
        assertEquals(id, AiAsk.Explain("q1", sum.copy(), Lang.EN).id(AiPlace.CLAUDE, "m")); assertEquals(32, id.length)
        val others = listOf(ask.copy(lang = Lang.ID).id(AiPlace.CLAUDE, "m"), ask.copy(exercise = sum.copy(learner = "A")).id(AiPlace.CLAUDE, "m"), ask.copy(exercise = sum.copy(key = "A")).id(AiPlace.CLAUDE, "m"), ask.id(AiPlace.HOME, "m"), ask.id(AiPlace.CLAUDE, "n"), AiAsk.Simplify("q1", sum, Lang.EN).id(AiPlace.CLAUDE, "m"))
        assertEquals(6, others.toSet().size); for (o in others) assertNotEquals(id, o)
    }
    @Test fun whatASmallModelIsWriting() {
        assertEquals(WrittenPart.READING, Progress.of(AiTask.EXPLAIN, "").part); val all = "Step 1: a\nWhy 4 is right: b\nWhy 6 is wrong: c"; for ((n, p) in listOf(5 to WrittenPart.STEPS, 12 to WrittenPart.STEPS, 24 to WrittenPart.RIGHT, all.length to WrittenPart.WRONG)) assertEquals(p, Progress.of(AiTask.EXPLAIN, all.take(n)).part)
        assertEquals(WrittenSoFar(WrittenPart.POINT, 2, 5), Progress.of(AiTask.RATE_ANSWER, "Situation: none\nOwn part: sent"))
    }
    @Test fun aSecondSolutionNeverChangesTheKeyByItself() {
        fun o(theirs: String, ours: String = "B", computed: Boolean = false) = KeyOpinion.of(theirs, ours, sum.options, computed)
        for (s in listOf("B", "b", "B.", "(b) 4", "4")) assertEquals(s, KeyOpinion.SAME, o(s)); assertEquals(KeyOpinion.ASK, o("C")); assertEquals(KeyOpinion.COMPUTED_WINS, o("C", computed = true)); assertEquals(KeyOpinion.UNCLEAR, o("none of them")); assertEquals(KeyOpinion.UNCLEAR, o("E"))
        assertEquals(KeyOpinion.SAME, o("A and C", "C, A")); assertEquals(KeyOpinion.SAME, KeyOpinion.of("4.50", "4.5", emptyList(), false)); assertEquals(KeyOpinion.ASK, KeyOpinion.of("5", "4.5", emptyList(), false)); assertEquals(KeyOpinion.SAME, KeyOpinion.of("North-east", "north-east", emptyList(), false))
    }
    @Test fun fivePairsToSort() {
        val pairs = RaterCheck.pairs; assertEquals(5, pairs.size); assertEquals(setOf(Lang.ID, Lang.EN), pairs.map { it.lang }.toSet())
        for (p in pairs) { assertTrue(p.question, p.strong.length > 3 * p.weak.length); assertTrue(AiChecks.speaks(p.strong, p.lang) && AiChecks.speaks(p.weak, p.lang)); assertTrue(p.strong in p.ask(true).prompt(small = false).user); assertTrue(Evidence.parts(p.strong).all { it in p.ask(true).prompt(small = true).user }) }
        fun marks(vararg m: Int?) = AiResult.Rating(m.map { Mark("", it) }, "x")
        assertTrue(RaterCheck.sorts(marks(1, 1, 2, 1, 2), marks(4, 4, 3, 5, 4))); assertEquals(false, RaterCheck.sorts(marks(3, 3, 3, 3, 3), marks(3, 3, 3, 3, 3))); assertEquals("no proof counts as 1", 5, RaterCheck.sum(marks(null, null, null, null, null)))
    }
    @Test fun anAnswerOfAnotherKindIsNotShown() { assertTrue(AiAsk.Explain("q", sum, Lang.EN).check(AiResult.Simple("x")) is Verdict.Again); assertNull(AiAnswers.read(AiTask.EXPLAIN, "{\"t\":\"x\"}")) }
}
