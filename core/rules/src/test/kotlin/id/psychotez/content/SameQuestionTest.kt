package id.psychotez.content

import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.Equation
import id.psychotez.content.imports.Identity
import id.psychotez.content.imports.NearRepeats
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
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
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

    @Test fun speedPairs() { assertEquals("A", speedPairKey("K7Q ", "K7Q")); assertEquals("B", speedPairKey("K7Q", "KQ7")) }
}
