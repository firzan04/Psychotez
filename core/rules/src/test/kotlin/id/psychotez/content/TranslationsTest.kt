package id.psychotez.content

import id.psychotez.content.imports.TextPack
import id.psychotez.content.imports.Translations
import id.psychotez.content.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationsTest {
    private fun words(vararg t: String) = t.map { Block.Text(listOf(Run(it))) }
    private val body = ItemBody(
        stem = listOf(Block.Text(listOf(Run("How many "), Run("crates", 1), Run(" are in Pier 4?"))), Block.Table(listOf("Pier", "Crates"), listOf(listOf("North", "4")))),
        response = Response.Choice(listOf(Option("A", words("4 crates")), Option("B", words("12")), Option("C", words("X"))), 1, 1),
    )
    private val pack = TextPack(1, TextPack.KIND, id = mapOf("How many" to "Berapa banyak", "crates" to "peti", "are in Pier 4?" to "ada di Dermaga 4?", "Pier" to "Dermaga", "Crates" to "Peti", "4 crates" to "4 peti"), keep = listOf("North"))

    @Test fun everyWordOfAQuestionIsFoundByItself() {
        val now = Translations(listOf(pack)).body(body, Lang.ID, "b:1", "num.table", TranslationPolicy.FREE)!!
        assertEquals("Berapa banyak |peti| ada di Dermaga 4?", (now.stem[0] as Block.Text).runs.joinToString("|") { it.t }) // the spaces stay where they were
        assertEquals(listOf("North", "4"), (now.stem[1] as Block.Table).rows[0]); assertEquals(listOf("Dermaga", "Peti"), (now.stem[1] as Block.Table).header)
        val r = now.response as Response.Choice; assertEquals(listOf("A", "B", "C"), r.options.map { it.id }); assertEquals(words("4 peti"), r.options[0].blocks); assertEquals(words("12"), r.options[1].blocks)
    }

    @Test fun halfAQuestionIsNone() {
        assertNull("nobody knows what North is", Translations(listOf(pack.copy(keep = emptyList()))).body(body, Lang.ID, "b:1", "num.table", TranslationPolicy.FREE))
        assertNull("the other direction", Translations(listOf(pack)).body(body, Lang.EN, "b:1", "num.table", TranslationPolicy.FREE))
    }

    @Test fun aTestOfWordsStaysInItsLanguage() {
        assertNull(Translations(listOf(pack)).body(body, Lang.ID, "b:1", "ver.synonyms", TranslationPolicy.LOCKED))
        assertNotNull("unless the pack names its kind", Translations(listOf(pack.copy(tested = listOf("ver.passage")))).body(body, Lang.ID, "b:1", "ver.passage", TranslationPolicy.LOCKED))
        val codes = ItemBody(stem = words("Find the same code.", "KXBT 44"), response = Response.Choice(listOf(Option("A", words("KXBT 44")), Option("B", words("KXTB 44")))))
        val now = Translations(listOf(TextPack(1, TextPack.KIND, id = mapOf("Find the same code." to "Cari kode yang sama.")))).body(codes, Lang.ID, "b:2", "spd.codes", TranslationPolicy.STEM_ONLY)!!
        assertEquals(words("Cari kode yang sama.", "KXBT 44"), now.stem); assertEquals(codes.response, now.response)
    }

    @Test fun whatIsComparedWithTheKeyStaysAndWhatIsSeenChanges() {
        val grid = ItemBody(stem = words("Siapa main apa?"), response = Response.Fields(listOf(Field("Adi", "Adi", FieldKind.CHOICE, listOf("biola", "gong")))))
        val texts = Translations(listOf(TextPack(1, TextPack.KIND, en = mapOf("Siapa main apa?" to "Who plays what?", "biola" to "violin"), keep = listOf("Adi", "gong"))))
        val now = texts.body(grid, Lang.EN, "b:3", "log.grid", TranslationPolicy.FREE)!!; val field = (now.response as Response.Fields).fields.single()
        assertEquals(listOf("biola", "gong"), field.choices); assertEquals("violin", field.shownAs("biola")); assertEquals("gong", field.shownAs("gong"))
        assertEquals("violin", AnswerKey.Fields(mapOf("Adi" to listOf("biola"))).short(now)); assertEquals("biola", AnswerKey.Fields(mapOf("Adi" to listOf("biola"))).short(grid))
    }

    @Test fun oneQuestionMayNeedOtherWords() {
        val texts = Translations(listOf(pack.copy(only = mapOf("b:9" to mapOf("Pier" to "Tiang")))))
        assertEquals("Tiang", (texts.body(body, Lang.ID, "b:9", "num.table", TranslationPolicy.FREE)!!.stem[1] as Block.Table).header[0]); assertEquals("Dermaga", texts.text("Pier", Lang.ID))
    }

    @Test fun aFileTellsWhatItIs() {
        val text = """{"v":1,"kind":"texts","id":{"Pier":"Dermaga"}}"""
        assertTrue(TextPack.isKind(text)); assertFalse(TextPack.isKind("""{"v":1,"corrections":[]}""")); assertEquals("Dermaga", TextPack.read(text)!!.id["Pier"])
        assertNull("made for a newer app", TextPack.read("""{"v":9,"kind":"texts","id":{"Pier":"Dermaga"}}""")); assertNull(TextPack.read("""{"v":1,"kind":"texts"}"""))
    }
}
