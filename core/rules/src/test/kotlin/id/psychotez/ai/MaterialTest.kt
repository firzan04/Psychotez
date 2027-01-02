package id.psychotez.ai

import id.psychotez.content.imports.textBlock
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialTest {
    private fun question(body: ItemBody, type: ItemType, key: AnswerKey?, shared: List<Block> = emptyList(), bank: String = "") = Question(QuestionRef.Book("x", "num", bank = bank), body, type, shared, key, listOf(textBlock("Because B is twice as much.")), null, null)
    private fun option(id: String, text: String) = Option(id, listOf(textBlock(text)))
    private val stem = listOf(textBlock("How many boxes are left?"))

    @Test fun lettersAsOnTheScreen() {
        val table = Block.Table(listOf("Day", "Boxes"), listOf(listOf("Monday", "12"))); val all = listOf(option("A", "6"), option("B", "12"), option("C", "18")); val key = AnswerKey.Choice(listOf("B"))
        val e = question(ItemBody(stem = stem, response = Response.Choice(all)), ItemType.SINGLE_CHOICE, key, listOf(table)).exercise(Answer.Choice(listOf("C")))!!
        assertEquals("Day | Boxes\nMonday | 12\n\nHow many boxes are left?", e.question); assertEquals(listOf("A", "B", "C"), e.options.map { it.name }); assertEquals("B", e.key); assertEquals("C", e.learner); assertEquals("Because B is twice as much.", e.explanation)
        // Mixed: the book's B stands in third place, and its explanation would now speak of the wrong letter.
        val m = question(ItemBody(stem = stem, response = Response.Choice(listOf(all[2], all[0], all[1]))), ItemType.SINGLE_CHOICE, key).exercise(Answer.Choice(listOf("C")))!!
        assertEquals(listOf(Choice("A", "18"), Choice("B", "6"), Choice("C", "12")), m.options); assertEquals("C", m.key); assertEquals("A", m.learner); assertNull(m.explanation)
    }
    @Test fun otherKindsOfAnswers() {
        val fields = ItemBody(stem = stem, response = Response.Fields(listOf(Field("a", "Monday", FieldKind.INTEGER), Field("b", "Friday", FieldKind.INTEGER))))
        val e = question(fields, ItemType.FIELDS, AnswerKey.Fields(mapOf("a" to listOf("4"), "b" to listOf("7")))).exercise(Answer.Fields(mapOf("a" to "4", "b" to "")))!!; assertEquals("Monday = 4; Friday = 7", e.key); assertEquals("Monday = 4", e.learner); assertEquals("How many boxes are left?\n\n- Monday\n- Friday", e.question)
        val order = ItemBody(stem = stem, response = Response.Order(listOf(Label("1", "open"), Label("2", "close")))); assertEquals("close → open", question(order, ItemType.SEQUENCE, AnswerKey.Order(listOf("2", "1"))).exercise(null)!!.key)
        assertNull(question(order, ItemType.SEQUENCE, AnswerKey.Order(listOf("2", "1"))).exercise(Answer.Order())!!.learner)
    }
    @Test fun noPicturesAndNoBoards() {
        val choice = Response.Choice(listOf(option("A", "1"), option("B", "2"))); val key = AnswerKey.Choice(listOf("A"))
        assertNull(question(ItemBody(stem = stem + Block.Figure("f", "a chart"), response = choice), ItemType.SINGLE_CHOICE, key).exercise(null)); assertNull("a picture as an option", question(ItemBody(stem = stem, response = Response.Choice(listOf(Option("A", listOf(Block.Figure("f", ""))), option("B", "2")))), ItemType.SINGLE_CHOICE, key).exercise(null))
        assertNull("no key", question(ItemBody(stem = stem, response = choice), ItemType.SINGLE_CHOICE, null).exercise(null)); assertNull(question(ItemBody(stem = stem, response = Response.Cells(2, 2)), ItemType.CELL_SELECT, AnswerKey.Cells(listOf("r1c1"))).exercise(null))
    }

    // ---------- What the pages ask ----------
    private val pair = Response.Choice(listOf(option("A", "6"), option("B", "12")))
    private fun asked(bank: String = "", stem: List<Block> = this.stem, key: AnswerKey? = AnswerKey.Choice(listOf("B"))) = question(ItemBody(stem = stem, response = pair), ItemType.SINGLE_CHOICE, key, bank = bank)

    @Test fun onlyWrongAnswersNeedAWhy() {
        assertNull(asked().askWhy(Answer.Choice(listOf("B")), Lang.EN)); assertNull("without a key nobody knows who is right", asked(key = null).askWhy(Answer.Choice(listOf("A")), Lang.EN))
        val why = asked().askWhy(Answer.Choice(listOf("A")), Lang.EN)!!; assertEquals("book:x", why.refId); assertEquals("x", bookOf(why.refId)); assertNull(bookOf("code:num")); assertFalse(why.stays); assertEquals("B", why.exercise.key)
    }
    /** The rules of one book forbid to pass its questions on, so they never leave the phone, whatever is asked about them. */
    @Test fun aBookThatStays() {
        val long = listOf(textBlock("A shop had some boxes on Monday and sold a few of them before noon. How many boxes are left in the shop?")); fun asks(bank: String) = asked(bank, long).let { q -> listOf(q.askWhy(Answer.Choice(listOf("A")), Lang.EN), q.askEasy(Lang.EN), q.askKey(Lang.EN)) }
        // A question file says itself whether its questions may be passed on.
        for (bank in listOf("cog", "fs-harbour")) for (ask in asks(bank)) assertTrue(ask.toString(), ask!!.stays)
        for (ask in asks("f-harbour")) assertFalse(ask.toString(), ask!!.stays)
        assertNull(question(ItemBody(stem = long, response = Response.Free(200)), ItemType.PROMPT, null, bank = "cog").askRating(Answer.Free("word ".repeat(40)), Lang.EN))
    }
    /** Whoever solves or rewrites a question must not see the key, or it only repeats it. */
    @Test fun theKeyIsNotGivenAway() {
        assertNull("short enough already", asked().askEasy(Lang.ID)); val long = asked(stem = listOf(textBlock("A shop had some boxes on Monday and sold a few of them before noon. How many boxes are left in the shop?")))
        for (e in listOf(long.askEasy(Lang.EN)!!.exercise, long.askKey(Lang.EN)!!.exercise)) { assertEquals("", e.key); assertNull(e.explanation); assertNull(e.learner) }
        assertEquals("a question without a key can be solved too", "", asked(key = null).askKey(Lang.EN)!!.exercise.key)
        assertNull("two results cannot be compared with one", question(ItemBody(stem = stem, response = Response.Fields(listOf(Field("a", "Monday", FieldKind.INTEGER), Field("b", "Friday", FieldKind.INTEGER)))), ItemType.FIELDS, null).askKey(Lang.EN))
    }
    @Test fun aTextToRate() {
        val q = question(ItemBody(stem = listOf(textBlock("Describe a day at work.")), response = Response.Free(300)), ItemType.PROMPT, null)
        assertNull("too few words", q.askRating(Answer.Free("It was fine."), Lang.EN)); assertNull(q.askRating(null, Lang.EN)); val a = q.askRating(Answer.Free("  " + "We fixed the pump. ".repeat(8)), Lang.EN)!!; assertEquals("Describe a day at work.", a.answer.task); assertEquals("We fixed the pump.", a.answer.text.take(18))
    }
    private fun solved(answer: String) = AiResult.Solution(listOf("because"), answer)
    @Test fun aSecondSolution() {
        assertEquals(AnswerKey.Choice(listOf("B")), asked().keyOf(solved("B"))); assertEquals(AnswerKey.Choice(listOf("B")), asked().keyOf(solved("b) 12"))); assertEquals(AnswerKey.Choice(listOf("B")), asked().keyOf(solved("12"))); assertNull("no such option", asked().keyOf(solved("E"))); assertNull("only one may be chosen", asked().keyOf(solved("A, B")))
        // On the screen the options are mixed: the model says A, and the book calls it B.
        val mixed = question(ItemBody(stem = stem, response = Response.Choice(listOf(option("B", "12"), option("A", "6")))), ItemType.SINGLE_CHOICE, AnswerKey.Choice(listOf("B"))); assertEquals(AnswerKey.Choice(listOf("B")), mixed.keyOf(solved("A"))); assertEquals(KeyOpinion.SAME, mixed.compare(solved("A"), computed = false))
        assertEquals(KeyOpinion.ASK, asked().compare(solved("A"), computed = false)); assertEquals(KeyOpinion.COMPUTED_WINS, asked().compare(solved("A"), computed = true)); assertEquals(KeyOpinion.UNCLEAR, asked().compare(solved("none of them"), computed = false)); assertNull(asked(key = null).compare(solved("A"), computed = false))
        // Where several options count, a second solution may name any of them, and the explanation hears of all.
        val both = asked(key = AnswerKey.Choice(listOf("B"), listOf(listOf("A")))); for (x in listOf("A", "B")) assertEquals(KeyOpinion.SAME, both.compare(solved(x), computed = false)); assertNull(both.askWhy(Answer.Choice(listOf("A")), Lang.EN)); assertEquals("B / A", both.exercise(null)!!.key)
        val one = question(ItemBody(stem = stem, response = Response.Fields(listOf(Field("a", "Boxes", FieldKind.INTEGER)))), ItemType.FIELDS, AnswerKey.Fields(mapOf("a" to listOf("1200")))); assertEquals(AnswerKey.Fields(mapOf("a" to listOf("1,200"))), one.keyOf(solved("1,200."))); assertEquals(KeyOpinion.ASK, one.compare(solved("1300"), computed = false))
    }
}
