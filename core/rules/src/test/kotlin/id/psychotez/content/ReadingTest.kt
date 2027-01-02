package id.psychotez.content

import id.psychotez.content.imports.BankProfile
import id.psychotez.content.imports.FAMILY_51
import id.psychotez.content.imports.Hyphens
import id.psychotez.content.imports.LatexBank
import id.psychotez.content.imports.LayoutChanged
import id.psychotez.content.imports.ADU_JUARA
import id.psychotez.content.imports.PdfChar
import id.psychotez.content.imports.PdfPage
import id.psychotez.content.imports.PdfPath
import id.psychotez.content.imports.SUPERSCRIPT
import id.psychotez.content.imports.buildLines
import id.psychotez.content.imports.findTables
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.splitOptions
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** From letters on a page to questions, with made-up pages. */
class ReadingTest {
    private fun PdfPage.copyWithout(vararg letters: Int) = PdfPage(number, width, chars.filter { it.u !in letters }, paths)
    private fun lines(maker: PageMaker, columns: Int = 1) = buildLines(maker.page(), 0f, 800f, columns)

    @Test fun raisedLettersStayOnTheirLineAndColumnsStayApart() {
        val found = lines(PageMaker().line("5^2 cm", 50f, 700f).line("on the right", 350f, 700f).line("below", 50f, 686f), columns = 2)
        assertEquals(listOf("52 cm" to 0, "on the right" to 1, "below" to 0), found.map { it.text to it.col })
        assertEquals("the raised letter does not lift the line", 700f, found[0].y)
    }

    @Test fun aLineToWriteOnBecomesABlank() {
        val found = lines(PageMaker().line("Two and          make five.", 50f, 700f).rule(92f, 132f, 699f)).single()
        assertEquals("Two and ____ make five.", found.text.replace(Regex(" +"), " "))
        assertEquals(1, found.blanks.size)
    }

    @Test fun blanksAtALineStartAndInAWordCutAtTheLineEnd() {
        // PDFium ends no line where a word is cut: "har-" and "bour" are one line of text over two printed ones.
        val cut = PageMaker().line("Ships of          all kinds wait in the har\u0002", 50f, 700f).page().let { it.copyWithout(10, 13) }; val rest = PageMaker().line("bour until          comes.", 50f, 686f).page()
        val page = PdfPage(1, 600f, cut.chars + rest.chars, listOf(PdfPath(97f, 699f, 137f, 699.4f, stroke = 0, width = 0.4f), PdfPath(107f, 685f, 147f, 685.4f, stroke = 0, width = 0.4f)))
        assertEquals("Ships of ____ all kinds wait in the har\u0002bour until ____ comes.", buildLines(page, 0f, 800f, 1).single().text.replace(Regex(" +"), " "))

        val begins = lines(PageMaker().line("          ships wait.", 50f, 700f).rule(52f, 92f, 699f)).single()
        assertEquals("____ ships wait.", begins.text.trim().replace(Regex(" +"), " ")); assertEquals(52f, begins.from); assertEquals(100f, begins.x0)
    }

    @Test fun anAccentThatStandsAloneJoinsItsLetter() {
        val page = PageMaker().line("Caf\u00B4e", 50f, 700f).page(); val letter = page.chars.first { it.u == 'e'.code }
        val over = PdfPage(1, 600f, page.chars.map { if (it.u == 0xB4) PdfChar(it.u, letter.x0, it.y0, letter.x1, it.y1, letter.ox, it.oy, it.size, it.font, false) else it }, emptyList())
        assertEquals("Caf\u00E9", buildLines(over, 0f, 800f, 1).single().text)
    }

    @Test fun boxesBesideOptionsAreNoBlanks() {
        val found = lines(PageMaker().line("*(A)*      *(B)*", 50f, 700f).rule(66f, 90f, 699f)).single()
        assertTrue(found.blanks.isEmpty())
        val box = PdfPath(92f, 699f, 92.5f, 712f)
        assertTrue("a box is no blank", lines(PageMaker().line("Two and          make five.", 50f, 700f).rule(92f, 132f, 699f).path(box)).single().blanks.isEmpty())
    }

    @Test fun hyphensAtTheEndOfALine() {
        val hyphens = Hyphens()
        lines(PageMaker().line("sekurang-kurangnya jumlahkan semua", 50f, 700f)).forEach(hyphens::learn)
        assertEquals("sekurang-kurangnya", hyphens.join(listOf("sekurang\u0002", "kurangnya")))
        assertEquals("jumlahkan", hyphens.join(listOf("jum\u0002", "lahkan")))
        assertEquals("a word said twice keeps it", "benar-benar", hyphens.join(listOf("benar\u0002", "benar")))
        assertEquals("one two", hyphens.join(listOf("one", "two")))
    }

    @Test fun optionsMustRunInOrder() {
        val good = splitOptions(lines(PageMaker().line("Which one? *(A)* red *(B)* blue", 50f, 700f).line("*(C)* green", 50f, 686f)))
        assertEquals(listOf('A', 'B', 'C'), good.options.keys.toList())
        val broken = splitOptions(lines(PageMaker().line("Which one? *(A)* red *(C)* blue *(B)* green", 50f, 700f)))
        assertEquals("C belongs to the text of A", listOf('A', 'B'), broken.options.keys.toList())
        val word = splitOptions(lines(PageMaker().line("Point (A) lies on the line. *(A)* yes *(B)* no", 50f, 700f)))
        assertEquals("only bold letters count when there are any", "Point (A) lies on the line. ", word.stem.single().chars.joinToString("") { it.u.toChar().toString() })
    }

    @Test fun tablesWithWrappedCellsAndNarrowGaps() {
        for (gap in listOf(6f, 7f)) {
            val maker = PageMaker().rule(50f, 300f, 696f)
                .cells(700f, 50f to "City", 70f + gap to "Buses").cells(684f, 50f to "Oran", 70f + gap to "12").cells(672f, 50f to "Lund", 70f + gap to "7 and").cells(660f, 70f + gap to "more")
            val page = maker.page()
            val table = findTables(buildLines(page, 0f, 800f, 1), page.paths).single()
            assertEquals(listOf("City", "Buses"), table.header)
            assertEquals("a wrapped cell joins the row above", listOf(listOf("Oran", "12"), listOf("Lund", "7 and more")), table.rows)
        }
        val tight = PageMaker().rule(50f, 300f, 696f).cells(700f, 50f to "City", 75f to "Buses").cells(684f, 50f to "Oran", 75f to "12").page()
        assertEquals("a gap of 5 points is a space", 1, findTables(buildLines(tight, 0f, 800f, 1), tight.paths).single().header.size)
    }

    private fun BankProfile.expecting(n: Int) = BankProfile(id, version, bankId, columns, minY, maxY, markers, itemId, idHasSection, n, fixedSection, firstPage, joinBroken)

    private val book = MadeUpFile(
        PageMaker(1).line("*1.1 Keluarga 1 — Sums*", 50f, 780f, 12f)
            .line("*Petunjuk.* Hitung dulu se\u0002", 50f, 760f).line("luruh angkanya.", 50f, 748f)
            .line("*Instruction (as it may appear).* Work out the sum.", 50f, 730f, 5f)
            .line("*Soal*", 50f, 710f)
            .line("*1.001* What is 2^2 + 3?", 50f, 690f).line("*(A)* 5 *(B)* 7 *(C)* 9", 50f, 678f)
            .line("*1.002* What is 4 + 4?", 50f, 660f).line("*(A)* 8 *(B)* 6 *(C)* 4", 50f, 648f)
            .line("*Kunci dan pembahasan*", 350f, 780f)
            .line("*1.001 (B)* Four and three make seven.", 350f, 760f).line("*1.002 (A)* Twice four.", 350f, 745f).page(),
    )

    @Test fun aSmallBookBecomesQuestions() {
        val section = LatexBank(FAMILY_51.expecting(2)).sections(book).single()
        assertEquals("1", section.code)
        assertEquals("Hitung dulu seluruh angkanya.", section.hint.plainText())
        assertEquals("Work out the sum.", section.instruction.plainText())
        val (first, second) = section.items.map { it.item }
        assertEquals("1.001", first.printedId)
        assertEquals("What is 22 + 3?", first.body.stem.plainText())
        assertTrue("the square is raised", (first.body.stem[0] as Block.Text).runs.any { it.t == "2" && it.s and SUPERSCRIPT != 0 })
        assertEquals(listOf("5", "7", "9"), (first.body.response as Response.Choice).options.map { it.blocks.plainText() })
        assertEquals(AnswerKey.Choice(listOf("B")), first.key)
        assertEquals("Four and three make seven.", first.explanation.plainText())
        assertEquals(AnswerKey.Choice(listOf("A")), second.key)
    }

    @Test fun aChangedLayoutIsRefused() {
        assertThrows(LayoutChanged::class.java) { LatexBank(FAMILY_51.expecting(3)).sections(book).toList() }
    }

    @Test fun puzzlesWithTheirTaskAndLevel() {
        val file = MadeUpFile(PageMaker(1).line("*1.2 Jenis 2 — WHOLE NUMBERS*", 50f, 780f, 12f)
            .line("*Perintah baku.* Cari dua jawaban.", 50f, 765f).line("*Petunjuk.* Coba dari angka kecil.", 50f, 750f).line("*Taraf kesukaran.* 1 mudah.", 50f, 735f)
            .line("*Taraf 1 — mudah*", 50f, 720f)
            .line("*2.1.001 WHOLE NUMBERS.*", 50f, 700f).line("X + Y = 5", 50f, 688f).line("Sebutkan 2 nilai XY yang mungkin.", 50f, 676f)
            .line("*Kunci dan pembahasan*", 350f, 780f).line("*2.1.001* *Jawaban:* 14, 23", 350f, 760f).line("Coba satu per satu.", 350f, 745f, 8f).page())
        val section = LatexBank(ADU_JUARA.expecting(1)).sections(file).single(); val item = section.items.single().item
        assertEquals("Cari dua jawaban.", section.instruction.plainText()); assertEquals("id", section.instructionLang); assertEquals("Coba dari angka kecil.", section.hint.plainText())
        assertEquals(1, item.level); assertEquals(Response.Solutions(listOf("X", "Y"), 2), item.body.response)
        assertEquals(AnswerKey.Equations(listOf("X + Y = 5"), 0, 9, listOf(mapOf("X" to 1, "Y" to 4), mapOf("X" to 2, "Y" to 3))), item.key)
    }
}
