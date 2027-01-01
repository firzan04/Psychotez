package id.psychotez.content

import id.psychotez.content.imports.CheckRules
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.Equation
import id.psychotez.content.imports.Identity
import id.psychotez.content.imports.NearRepeats
import id.psychotez.content.imports.check
import id.psychotez.content.imports.corrected
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.sameShape
import id.psychotez.content.imports.speedPairKey
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Correction
import id.psychotez.content.model.CorrectionPack
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.Option
import id.psychotez.content.model.PairNote
import id.psychotez.content.model.Response
import id.psychotez.content.model.Usage
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SameQuestionTest {
    private val shape = listOf(0f to 0f, 10f to 0f, 10f to 7f, 22f to 7f)
    private fun turned(points: List<Pair<Float, Float>>, degrees: Double, scale: Float = 1f): List<Pair<Float, Float>> {
        val a = Math.toRadians(degrees); val c = cos(a).toFloat() * scale; val s = sin(a).toFloat() * scale
        return points.map { (x, y) -> c * x - s * y + 31 to s * x + c * y - 8 }
    }

    @Test fun aTurnedCopyIsTheSameShapeAndAMirroredOneIsNot() {
        val mirror = shape.map { (x, y) -> -x to y }
        for (degrees in 0..350 step 10) {
            assertTrue(sameShape(shape, turned(shape, degrees.toDouble(), 0.6f), mirrored = false))
            assertFalse(sameShape(shape, turned(mirror, degrees.toDouble()), mirrored = false))
            assertTrue(sameShape(shape, turned(mirror, degrees.toDouble(), 1.7f), mirrored = true))
            assertFalse(sameShape(shape, turned(shape, degrees.toDouble()), mirrored = true))
        }
        assertFalse("another shape", sameShape(shape, listOf(0f to 0f, 10f to 0f, 10f to 9f, 22f to 9f), mirrored = false))
        assertFalse(sameShape(shape, shape.dropLast(1), mirrored = false))
    }

    private fun question(stem: String, options: List<Option>, figure: String? = null) = ItemBody(stem = words(stem) + listOfNotNull(figure?.let { Block.Figure(it, "") }), response = Response.Choice(options))
    private fun content(body: ItemBody, right: String) = Identity(body, AnswerKey.Choice(listOf(right)), null).content

    @Test fun questionsAreToldApartByWhatTheyShow() {
        val body = question("How many?", options("one", "two", "three")); val hash = content(body, "B")
        assertEquals("options in another order", hash, content(question("How  many?", options("two", "three", "one")), "A"))
        assertNotEquals("another right answer", hash, content(body, "A"))
        assertNotEquals("another figure", content(question("How many?", options("one", "two", "three"), "f1"), "B"), content(question("How many?", options("one", "two", "three"), "f2"), "B"))
        assertNotEquals("another text above it", hash, Identity(body, AnswerKey.Choice(listOf("B")), "s1").content)
        assertEquals("differs in the answer only", Identity(body, AnswerKey.Choice(listOf("A")), null).withoutKey, Identity(body, null, null).withoutKey)
    }

    @Test fun nearRepeatsHaveTheSameNumbersAndNearlyTheSameWords() {
        fun text(id: String, text: String, group: String? = null) = NearRepeats.Text(id, text, group)
        val a = "A train leaves the northern station at 9 and arrives in the harbour town at 12 after three long stops."
        val found = NearRepeats().find(listOf(text("1", a), text("2", a.replace("three long", "three longer")), text("3", a.replace("9", "8")), text("4", "Something else between 9 and 12 that nobody would mix up with it.")))
        assertEquals(listOf("1" to "2"), found.map { it.a to it.b }); assertTrue(found.single().score in 0.8f..0.99f)
        assertTrue("one template", NearRepeats().find(listOf(text("1", a, "t"), text("2", a, "t"))).isEmpty())
    }

    @Test fun equationsAreCheckedForEveryValue() {
        val e = checkNotNull(Equation.parse("2 X + 3 Y = X x Y + 7"))
        assertEquals(setOf("X", "Y"), e.names)
        assertEquals((0..9).flatMap { x -> (0..9).map { y -> x to y } }.filter { (x, y) -> 2 * x + 3 * y == x * y + 7 }, (0..9).flatMap { x -> (0..9).map { y -> x to y } }.filter { (x, y) -> e.holds(mapOf("X" to x, "Y" to y)) })
        assertFalse(e.holds(mapOf("X" to 1))); assertNull(Equation.parse("no equation")); assertNull(Equation.parse("1 + = 2"))
    }

    @Test fun aCorrectionChangesTheAnswerAndTheTask() {
        val cells = Response.Cells(2, 2, exactly = 2); val source = "0123456789abcdef"
        val draft = Draft(ItemDraft("1.001", "1", lang = "id", body = ItemBody(stem = words("Cari yang sama.") + words("Sebutkan 2 nomornya."), response = cells), key = AnswerKey.Cells(listOf("r1c1", "r1c2")), keyOrigin = "PRINTED", explanation = words("why"), page = 1), emptyMap())
        val pack = CorrectionPack(1, listOf(Correction(source, "1.001", AnswerKey.Cells(listOf("r1c1", "r1c2", "r2c2")), listOf("look_alike"), hideExplanation = true, why = "test"), Correction("other", "1.001", why = "another file")))
        val corrections = Corrections(listOf(pack), source + "00"); val now = draft.corrected(corrections["1.001"])
        assertEquals(1, corrections.size); assertEquals(3, (now.item.body.response as Response.Cells).exactly); assertEquals("Cari yang sama.", now.item.body.stem.plainText())
        assertEquals(AnswerKey.Cells(listOf("r1c1", "r1c2", "r2c2")), now.computed); assertTrue(now.item.explanation.isEmpty()); assertEquals(listOf("look_alike"), now.item.tags)
        assertEquals(draft, draft.corrected(null))
    }

    @Test fun aCorrectionMendsADamagedText() {
        val source = "0123456789abcdef"; val figure = Block.Figure("f1", "chart")
        val draft = Draft(ItemDraft("7", "1", lang = "en", body = ItemBody(stem = listOf(figure) + words("How nnany ships?"), response = Response.Choice(options("one", "tw0"))), key = AnswerKey.Choice(listOf("A")), keyOrigin = "HIGHLIGHT", explanation = words("nnany of them"), page = 1), emptyMap())
        val old = CorrectionPack(1, listOf(Correction(source, "7", status = "NEEDS_REVIEW", why = "TEXT_DAMAGED")))
        val new = CorrectionPack(2, listOf(Correction(source, "7", AnswerKey.Choice(listOf("B")), status = Correction.CHECKED, text = "How many ships\nare in the harbour?", add = "Count them all.", explain = "There are two.\nLook again.", why = "TEXT_MENDED"), Correction(source, "s1", text = "A new text.", why = "TEXT_MENDED")),
            listOf(PairNote("x:1", "x:2", true)), mapOf(source to mapOf("nnany" to "many", "tw0" to "two"), "other" to mapOf("one" to "1")))
        val corrections = Corrections(listOf(new, old), source + "00"); val now = corrections.mend(draft).corrected(corrections["7"])
        assertEquals(listOf(figure) + words("How many ships") + words("are in the harbour?") + words("Count them all."), now.item.body.stem)
        assertEquals(listOf("one", "two"), (now.item.body.response as Response.Choice).options.map { it.blocks.plainText() }); assertEquals(words("There are two.") + words("Look again."), now.item.explanation)
        assertEquals("a shared text", words("A new text.") + figure, corrections.shared("s1", words("An 0ld text.") + figure)); assertEquals(words("so many"), corrections.shared("s2", words("so nnany")))
        assertEquals("only whole words", words("nnanyone"), corrections.mend(words("nnanyone"))); assertEquals(1, corrections.pairs.size)
        assertNotEquals("the file is read again", corrections.fingerprint, Corrections(listOf(new.copy(words = emptyMap())), source + "00").fingerprint)

        // Somebody has looked at it, so nothing waits any more: neither the other key in the file nor the first import.
        val rules = CheckRules(2..5, firstReview = true); fun status(d: Draft, c: Correction?) = check(d, Usage.PRACTICE, rules, c?.status, c?.why).status
        assertEquals(ItemStatus.ACTIVE, status(now, corrections["7"])); assertEquals(ItemStatus.NEEDS_REVIEW, status(draft, null)); assertEquals(ItemStatus.NEEDS_REVIEW, status(draft, old.corrections[0]))
        assertEquals("a key that is no option still waits", ItemStatus.NEEDS_REVIEW, status(draft.corrected(Correction(source, "7", AnswerKey.Choice(listOf("D")), status = Correction.CHECKED, why = "X")), Correction(source, "7", status = Correction.CHECKED, why = "X")))
    }

    @Test fun speedPairs() { assertEquals("A", speedPairKey("K7Q ", "K7Q")); assertEquals("B", speedPairKey("K7Q", "KQ7")) }
}
