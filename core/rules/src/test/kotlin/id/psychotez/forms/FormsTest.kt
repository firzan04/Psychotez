package id.psychotez.forms

import id.psychotez.pack.Both
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormsTest {
    private val b = Both("x", "x")
    private fun system(vararg f: FormField, need: Int? = null) = FormSystem("s", style = "S", teaches = b, job = FormJob(b, "c", b, emptyList()), pages = listOf(FormPage("p", b, fields = f.toList())), need = need, check = b, cv = b)

    @Test fun oneWrongAnswerStops() {
        val s = system(FormField("a", b, FieldType.YES_NO, stops = listOf(1)), FormField("n", b, fill = "Rina", truth = "Rini"))
        assertFalse(s.outcome(mapOf("a" to "1")).passed); assertEquals("a", s.outcome(mapOf("a" to "1")).stoppedBy.single().id); assertTrue(s.outcome(mapOf("a" to "0")).passed)
        assertEquals(1, s.outcome(emptyMap()).wrong.size); assertEquals(0, s.outcome(mapOf("n" to "Rini")).wrong.size)
    }

    @Test fun pointsBelowTheNumberThatIsAskedFor() {
        fun f(id: String, p: Int) = FormField(id, b, FieldType.CHOICE, options = listOf(b, b), points = listOf(p, 0))
        val s = system(f("a", 25), f("b", 25), f("c", 50), need = 75)
        assertTrue(s.outcome(mapOf("a" to "0", "b" to "1", "c" to "0")).passed); val low = s.outcome(mapOf("a" to "0", "b" to "0", "c" to "1")); assertFalse(low.passed); assertEquals(50, low.points)
    }

    @Test fun fieldErrors() {
        val must = FormField("a", b, required = true, max = 3); assertEquals(FieldError.MISSING, must.error(" ")); assertEquals(FieldError.TOO_LONG, must.error("abcd")); assertEquals(null, must.error("abc"))
        val date = FormField("d", b, FieldType.DATE); assertEquals(null, date.error("")); assertEquals(FieldError.DATE, date.error("2026-01-02")); assertEquals(null, date.error("31/12/2026"))
        assertEquals(FieldError.MISSING, FormField("c", b, FieldType.CONSENT, required = true).error("false"))
    }

    @Test fun theSixChecksOfACv() {
        val good = "Rina Contoh\nrina@example.com | 0812 0000 0000\n\nPengalaman Kerja\nStaf Gudang, PT Contoh, Jan 2021 \u2013 Mar 2024\nMagang, 06/2019 - 08/2019\n\nPendidikan\nS1 Teknik, 2015 - 2019\n\nKeahlian\nExcel, SQL"
        val c = CvChecker.check(good, listOf("Excel", "forklift")); assertTrue(c.contact); assertEquals(emptyList<String>(), c.datesWithoutMonth); assertEquals(3, c.headings.size); assertTrue(c.tableSigns); assertEquals(listOf("forklift"), c.missing); assertFalse(c.rightLength)
        val bad = CvChecker.check("Rina\n2015 - 2019 2020\n\nPengalaman\nStaf, 2021 - Mar 2024\nMagang, 2019", emptyList()); assertFalse(bad.contact); assertEquals(2, bad.datesWithoutMonth.size); assertEquals(listOf("experience"), bad.headings)
    }
}
