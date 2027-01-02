package id.psychotez.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class InsightTest {
    /** One letter for each question: r right, w wrong, e empty, o without a key. */
    private fun session(marks: String, skill: (Int) -> String = { "a" }, seconds: (Int) -> Int = { 50 }, target: Int? = 60) =
        marks.mapIndexed { i, c -> Timed(i, when (c) { 'r' -> true; 'o' -> null; else -> false }, c == 'e', seconds(i) * 1000L, target, skill(i)) }

    @Test fun theWeakestKindComesFirst() {
        val s = session("rrrrwwwr", { if (it < 4) "a" else "b" })
        assertEquals(listOf("b" to Share(1, 4), "a" to Share(4, 4)), kinds(s, mapOf("b" to Share(5, 20), "c" to Share(1, 1))).map { it.skill to it.share })
        assertEquals(Share(5, 20), kinds(s, mapOf("b" to Share(5, 20)))[0].earlier); assertEquals(listOf(4, 5, 6), kinds(s)[0].at); assertEquals(50, kinds(s)[0].seconds); assertEquals(60, kinds(s)[0].target)
        assertEquals(listOf(Finding.Weak("b", Share(1, 4), listOf(4, 5, 6))), findings(s, Basis.FIXED))
        assertEquals("only the time counts in a Check", listOf(Finding.InTime), findings(s, Basis.MEASURED))
    }

    @Test fun oneKindAloneIsNotWeakerThanTheRest() {
        assertEquals(listOf(Finding.Even(listOf(3, 7), Share(6, 8))), findings(session("rrrwrrrw"), Basis.FIXED))
        assertEquals("two answers say nothing about a kind", listOf(Finding.Even(listOf(0, 1), Share(4, 6))), findings(session("wwrrrr", { if (it < 2) "b" else "a" }), Basis.FIXED))
    }

    @Test fun theBasicsComeBeforeTheClock() {
        val f = findings(session("wwwwrr", seconds = { 200 }), Basis.FIXED); assertEquals(Finding.Basics(Share(2, 6)), f[0]); assertEquals(Finding.Sinks((0..5).toList(), 4, 840), f[1])
    }

    @Test fun aQuestionWithoutAnAnswerDependsOnThePrice() {
        assertEquals(listOf(Finding.Open(listOf(4), true)), findings(session("rrrre"), Basis.FIXED, costs = true))
        assertEquals("the plan never leaves one open by mistake", listOf(Finding.Good(Share(4, 5))), findings(session("rrrre"), Basis.PLANNED))
        assertEquals(emptyList<Finding>(), findings(session("eee"), Basis.FIXED)); assertEquals(emptyList<Finding>(), findings(emptyList(), Basis.FIXED))
    }

    @Test fun hurryAndSlownessAreTwoThings() {
        assertEquals(listOf(Finding.Rushed(listOf(1, 3))), findings(session("rwrwrr", seconds = { if (it % 2 == 1) 20 else 50 }), Basis.FIXED))
        assertEquals(listOf(Finding.Slow(listOf(0, 1, 2, 3, 4), 5)), findings(session("rrrrr", seconds = { 80 }), Basis.FIXED))
        assertEquals("without a time to aim at nobody is slow", listOf(Finding.Good(Share(5, 5))), findings(session("rrrrr", seconds = { 800 }, target = null), Basis.FIXED))
    }

    @Test fun aSecondHalfThatFallsIsSeenOnlyWhereQuestionsStayTheSame() {
        val s = session("rrrrrrrrrrrwwwrw".let { it.take(8) + it.drop(8) }); assertEquals(listOf(Finding.Fading(Share(8, 8), Share(4, 8))), findings(s, Basis.FIXED)); assertFalse(findings(s, Basis.PLANNED).any { it is Finding.Fading })
        val parts = course(s); assertEquals(listOf(0 to 3, 4 to 7, 8 to 11, 12 to 15), parts.map { it.from to it.to }); assertEquals(listOf(4, 4, 3, 1), parts.map { it.share.right }); assertEquals(emptyList<Stretch>(), course(s.take(11)))
    }

    @Test fun noMoreThanThreeAndQuestionsWithoutAKeyCountOnlyForTime() {
        val s = session("rrrrrrwwwweewwww", { if (it < 6) "a" else "b" }, { if (it == 7) 300 else if (it > 12) 10 else 50 }); assertEquals(3, findings(s, Basis.FIXED).size)
        assertEquals(listOf(Finding.InTime), findings(session("ooo"), Basis.FIXED)); assertEquals(emptyList<KindResult>(), kinds(session("ooo")))
    }
}
