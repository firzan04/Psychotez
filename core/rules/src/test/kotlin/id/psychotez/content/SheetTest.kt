package id.psychotez.content

import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.QuestionSheet
import id.psychotez.content.imports.SheetProblem.Kind
import id.psychotez.content.imports.SheetRefused
import id.psychotez.content.imports.XlsxFile
import id.psychotez.content.imports.XlsxWriter
import id.psychotez.content.imports.plainText
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Response
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SheetTest {
    @get:Rule val folder = TemporaryFolder()
    private val skills = setOf(QuestionSheet.MIXED, "num.series")

    private fun sheet(vararg rows: List<String>): File = folder.newFile().also { f -> XlsxWriter(f.outputStream()).use { w -> rows.forEach(w::row) } }
    private fun read(file: File): Triple<List<Draft>, List<Pair<Int, Kind>>, Int> {
        val found = ArrayList<Draft>(); val sheet = QuestionSheet(skills)
        val rows = XlsxFile(file).use { sheet.read(it) { _, drafts -> found += drafts } }
        return Triple(found, sheet.problems.map { it.row to it.kind }, rows)
    }
    private val head = listOf("Question", "Option A", "option_b", "option_c", "answer", "explanation", "skill_id", "level", "seconds", "language")

    @Test fun whatTheAppWritesItCanRead() {
        val (drafts, problems) = read(sheet(head, listOf("Is 3 < 5 & \"true\"?\nThink.", "yes", "no", "", "a", "It is.", "num.series", "2", "40", "en"), listOf("Berapa 2 + 2?", "3", "4", "5", "4")))
        assertTrue("$problems", problems.isEmpty())
        val (first, second) = drafts.map { it.item }
        assertEquals("Is 3 < 5 & \"true\"?\nThink.", first.body.stem.plainText()); assertEquals("num.series", first.sectionCode); assertEquals(2, first.level); assertEquals("en", first.lang); assertEquals(listOf("seconds:40"), first.tags)
        assertEquals(2, (first.body.response as Response.Choice).options.size); assertEquals(AnswerKey.Choice(listOf("A")), first.key)
        assertEquals("the answer may be the text of an option", AnswerKey.Choice(listOf("B")), second.key); assertEquals("id", second.lang); assertEquals(QuestionSheet.MIXED, second.sectionCode)
    }

    @Test fun everyBadRowSaysWhy() {
        val good = listOf("q", "1", "2", "", "A")
        val (drafts, problems, rows) = read(sheet(head, good, listOf("", "1", "2", "", "A"), listOf("one option", "1", "", "", "A"), listOf("a gap", "1", "", "3", "A"), listOf("answer", "1", "2", "", "C"),
            listOf("skill", "1", "2", "", "A", "", "no.such"), listOf("level", "1", "2", "", "A", "", "", "6"), listOf("seconds", "1", "2", "", "A", "", "", "", "0"), listOf("language", "1", "2", "", "A", "", "", "", "", "fr"), good))
        assertEquals(1, drafts.size); assertEquals(10, rows)
        assertEquals(listOf(3 to Kind.NO_QUESTION, 4 to Kind.FEW_OPTIONS, 5 to Kind.FEW_OPTIONS, 6 to Kind.ANSWER, 7 to Kind.SKILL, 8 to Kind.LEVEL, 9 to Kind.SECONDS, 10 to Kind.LANGUAGE, 11 to Kind.SAME_QUESTION), problems)
    }

    @Test fun theOlderTableIsUnderstood() {
        val (drafts, problems) = read(sheet(listOf("Nomor", "Soal", "Pilihan A", "Pilihan B", "Pilihan C", "Pilihan D", "Jawaban_Benar", "Pembahasan A", "Pembahasan B"), listOf("1", "2 x 3?", "5", "6", "7", "8", "(B)", "Bukan.", "Betul.")))
        assertTrue("$problems", problems.isEmpty()); assertEquals("A. Bukan.\nB. Betul.", drafts.single().item.explanation.plainText())
    }

    @Test fun aLongListIsReadToItsEndAndNoFurther() {
        fun long(n: Int) = folder.newFile().also { f -> XlsxWriter(f.outputStream()).use { w -> w.row(head); repeat(n) { w.row(listOf("What is $it + 1?", "${it + 1}", "$it", "", "A")) } } }
        val start = System.nanoTime()
        assertEquals(XlsxFile.MOST_ROWS, read(long(XlsxFile.MOST_ROWS)).first.size)
        assertTrue("20,000 rows need less than ten seconds", System.nanoTime() - start < 10_000_000_000)
        assertEquals(SheetRefused.Reason.TOO_MANY_ROWS, assertThrows(SheetRefused::class.java) { read(long(XlsxFile.MOST_ROWS + 1)) }.reason)
    }

    @Test fun otherFilesAreRefused() {
        fun reason(file: File) = assertThrows(SheetRefused::class.java) { read(file) }.reason
        assertEquals(SheetRefused.Reason.NOT_A_SHEET, reason(folder.newFile().apply { writeText("question,answer") }))
        assertEquals(SheetRefused.Reason.NOT_A_SHEET, reason(folder.newFile().apply { ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry("word/document.xml")); it.closeEntry() } }))
        assertEquals(SheetRefused.Reason.NO_HEADERS, reason(sheet(listOf("a", "b"), listOf("1", "2"))))
    }

    @Test fun aFileThatUnpacksWithoutEndIsStopped() {
        val bomb = folder.newFile().apply {
            ZipOutputStream(outputStream()).use { zip ->
                fun entry(name: String, write: () -> Unit) { zip.putNextEntry(ZipEntry(name)); write(); zip.closeEntry() }
                entry("xl/_rels/workbook.xml.rels") { zip.write("""<Relationships><Relationship Id="r" Target="s.xml"/></Relationships>""".toByteArray()) }
                entry("xl/workbook.xml") { zip.write("""<workbook xmlns:r="r"><sheets><sheet name="s" r:id="r"/></sheets></workbook>""".toByteArray()) }
                entry("xl/s.xml") { zip.write("<worksheet>".toByteArray()); val spaces = ByteArray(1_000_000) { ' '.code.toByte() }; repeat(401) { zip.write(spaces) } }
            }
        }
        assertEquals(SheetRefused.Reason.TOO_LARGE, assertThrows(SheetRefused::class.java) { read(bomb) }.reason)
    }
}
