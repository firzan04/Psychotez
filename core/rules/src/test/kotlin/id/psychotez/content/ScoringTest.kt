package id.psychotez.content

import id.psychotez.content.imports.fits
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.asKey
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isEmpty
import id.psychotez.content.model.isRight
import id.psychotez.content.model.score
import id.psychotez.content.model.short
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoringTest {
    private class Case(val response: Response, val key: AnswerKey, val right: Answer, vararg val others: Pair<Answer, Double>)

    private val rows = listOf(Option("1", words("one")), Option("2", words("two")))
    private val cases = listOf(
        Case(Response.Choice(options("a", "b", "c")), AnswerKey.Choice(listOf("B")), Answer.Choice(listOf("B")), Answer.Choice(listOf("A")) to 0.0),
        Case(Response.Choice(options("a", "b", "c"), max = 3), AnswerKey.Choice(listOf("A", "C")), Answer.Choice(listOf("C", "A")), Answer.Choice(listOf("A")) to 0.0, Answer.Choice(listOf("A", "B", "C")) to 0.0),
        // Two options fit: either of them is right, and both together are not an answer.
        Case(Response.Choice(options("a", "b", "c")), AnswerKey.Choice(listOf("B"), also = listOf(listOf("C"))), Answer.Choice(listOf("C")), Answer.Choice(listOf("B")) to 1.0, Answer.Choice(listOf("A")) to 0.0, Answer.Choice(listOf("B", "C")) to 0.0),
        Case(Response.Choice(options("a", "b", "c"), 2, 2), AnswerKey.Choice(listOf("A", "B"), also = listOf(listOf("A", "C"))), Answer.Choice(listOf("C", "A")), Answer.Choice(listOf("A", "B")) to 1.0, Answer.Choice(listOf("B", "C")) to 0.0),
        Case(Response.Fields(listOf(field("A"), field("B"))), AnswerKey.Fields(mapOf("A" to listOf("4"), "B" to listOf("-6"))), Answer.Fields(mapOf("A" to "4", "B" to "\u22126")), Answer.Fields(mapOf("A" to "4", "B" to "6")) to 0.5),
        Case(Response.Fields(listOf(field("1", FieldKind.DECIMAL))), AnswerKey.Fields(mapOf("1" to listOf("12.50")), "0.01"), Answer.Fields(mapOf("1" to "12,5")), Answer.Fields(mapOf("1" to "12.51")) to 1.0, Answer.Fields(mapOf("1" to "12.52")) to 0.0),
        Case(Response.Fields(listOf(field("1", FieldKind.WORDS))), AnswerKey.Fields(mapOf("1" to listOf("ne pu"))), Answer.Fields(mapOf("1" to " Ne  PU ")), Answer.Fields(mapOf("1" to "nepu")) to 0.0),
        Case(Response.Solutions(listOf("X", "Y"), 2), AnswerKey.Equations(listOf("X + Y = 5"), 0, 9, listOf(mapOf("X" to 1, "Y" to 4))),
            Answer.Solutions(listOf(mapOf("X" to "0", "Y" to "5"), mapOf("X" to "3", "Y" to "2"))),
            Answer.Solutions(listOf(mapOf("X" to "0", "Y" to "5"), mapOf("X" to "0", "Y" to "5"))) to 0.5, Answer.Solutions(listOf(mapOf("X" to "10", "Y" to "-5"), mapOf("X" to "1"))) to 0.0),
        Case(Response.Cells(2, 3, exactly = 2), AnswerKey.Cells(listOf("r1c1", "r2c3")), Answer.Cells(listOf("r2c3", "r1c1")), Answer.Cells(listOf("r1c1", "r1c2")) to 0.0, Answer.Cells(listOf("r1c1")) to 0.5),
        // A tile that looks like a right one counts like it, but never more than the question asks for.
        Case(Response.Cells(2, 3, exactly = 2), AnswerKey.Cells(listOf("r1c1", "r2c3"), also = listOf("r1c3")), Answer.Cells(listOf("r1c3", "r1c1")), Answer.Cells(listOf("r1c1", "r2c3")) to 1.0, Answer.Cells(listOf("r1c3", "r1c2")) to 0.0, Answer.Cells(listOf("r1c3")) to 0.5),
        Case(Response.Pairs(labels("a", "b", "c", "d"), 2), AnswerKey.Pairs(listOf(listOf("a", "b"), listOf("c", "d"))), Answer.Pairs(listOf(listOf("d", "c"), listOf("a", "b"))), Answer.Pairs(listOf(listOf("a", "c"), listOf("b", "d"))) to 0.0),
        Case(Response.Order(labels("a", "b", "c", "d")), AnswerKey.Order(listOf("a", "b", "c", "d")), Answer.Order(listOf("a", "b", "c", "d")), Answer.Order(listOf("a", "b", "d", "c")) to 0.5),
        Case(Response.Matrix(rows, labels("x", "y")), AnswerKey.Matrix(mapOf("1" to "x", "2" to "y")), Answer.Matrix(mapOf("1" to "x", "2" to "y")), Answer.Matrix(mapOf("1" to "x", "2" to "x")) to 0.5),
        Case(Response.Cloze(listOf(labels("a", "b"), labels("c", "d"))), AnswerKey.Cloze(listOf("a", "d")), Answer.Cloze(mapOf(0 to "a", 1 to "d")), Answer.Cloze(mapOf(1 to "d")) to 0.5),
        Case(Response.Matrix(rows, (1..5).map { Label("$it", "$it") }), AnswerKey.Ratings(mapOf("1" to 1, "2" to 5)), Answer.Matrix(mapOf("1" to "1", "2" to "5")), Answer.Matrix(mapOf("1" to "2", "2" to "4")) to 0.75, Answer.Matrix(mapOf("1" to "5", "2" to "1")) to 0.0),
    )

    @Test fun everyKindOfAnswerIsScored() {
        for (case in cases) {
            val body = ItemBody(stem = words("q"), response = case.response)
            assertTrue("$case", case.key.fits(body))
            assertTrue("complete: ${case.right}", case.response.isComplete(case.right))
            assertEquals("${case.right}", 1.0, score(body, case.key, case.right), 0.0)
            for ((answer, part) in case.others) assertEquals("$answer", part, score(body, case.key, answer), 0.001)
            val nothing = case.response.emptyAnswer()
            assertTrue(nothing.isEmpty()); assertFalse(case.response.isComplete(nothing)); assertEquals(0.0, score(body, case.key, nothing), 0.0)
        }
    }

    @Test fun answersAndKeysSurviveTheDatabase() {
        fun <T> same(serializer: KSerializer<T>, value: T) = assertEquals(value, ContentJson.decodeFromString(serializer, ContentJson.encodeToString(serializer, value)))
        for (case in cases) { same(Response.serializer(), case.response); same(AnswerKey.serializer(), case.key); same(Answer.serializer(), case.right) }
        same(Response.serializer(), Response.QSort(labels("a", "b"), mapOf(-1 to 1, 1 to 1))); same(Answer.serializer(), Answer.Board(mapOf("a" to -1)))
        same(Response.serializer(), Response.Free(90)); same(Answer.serializer(), Answer.Free("so", true)); same(AnswerKey.serializer(), AnswerKey.Scales(mapOf("a" to mapOf("E" to 1))))
    }

    @Test fun theUserCanNameTheRightAnswer() {
        for (case in cases) {
            val key = case.right.asKey(case.response) ?: continue
            assertTrue("$key", key.fits(ItemBody(stem = words("q"), response = case.response)) || case.key is AnswerKey.Ratings)
            case.key.asAnswer()?.let { assertEquals(1.0, score(ItemBody(stem = words("q"), response = case.response), case.key, it), 0.0) }
        }
    }

    @Test fun aWrongSolutionIsNeverFullyRight() {
        val body = ItemBody(stem = words("q"), response = Response.Fields(listOf(field("A"), field("B"))))
        val key = AnswerKey.Equations(listOf("A x B = 12", "A + B = 7"), 0, 9, listOf(mapOf("A" to 3, "B" to 4)))
        assertEquals(1.0, score(body, key, Answer.Fields(mapOf("A" to "4", "B" to "3"))), 0.0)
        assertEquals(0.5, score(body, key, Answer.Fields(mapOf("A" to "3", "B" to "5"))), 0.0)
        assertFalse(isRight(0.5, key))
    }

    @Test fun severalAnswersThatCount() {
        val body = ItemBody(stem = words("q"), response = Response.Choice(options("a", "b", "c"))); val key = AnswerKey.Choice(listOf("B"), listOf(listOf("C")))
        assertEquals("B / C", key.short(body)); assertEquals("B", AnswerKey.Choice(listOf("B")).short(body)); assertEquals(listOf("B"), (key.asAnswer() as Answer.Choice).ids)
        assertEquals("keys with one answer are written as before", """{"k":"choice","ids":["B"]}""", ContentJson.encodeToString(AnswerKey.serializer(), AnswerKey.Choice(listOf("B"))))
        for (wrong in listOf(listOf("D"), listOf("B"), emptyList(), listOf("A", "C"))) assertFalse("$wrong", AnswerKey.Choice(listOf("B"), listOf(wrong)).fits(body))
    }

    @Test fun ratingsAreRightFromThreeQuartersOn() {
        val key = AnswerKey.Ratings(mapOf("1" to 1))
        assertTrue(isRight(0.75, key)); assertFalse(isRight(0.74, key)); assertFalse(isRight(0.99, AnswerKey.Choice(listOf("A"))))
    }
}
