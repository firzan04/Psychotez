package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** The whole spreadsheet cannot be used. */
class SheetRefused(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_A_SHEET, TOO_LARGE, TOO_MANY_SHEETS, TOO_MANY_ROWS, NO_HEADERS }
}

/** Reads the cells of an .xlsx file as text, row by row, so that a long list needs little memory. A formula counts with its last value. */
class XlsxFile(file: File) : AutoCloseable {
    private val zip = try { ZipFile(file) } catch (_: ZipException) { throw SheetRefused(SheetRefused.Reason.NOT_A_SHEET) }
    class Sheet(val name: String, internal val path: String)

    val sheets: List<Sheet>
    private val shared: List<String>

    init {
        if (file.length() > MOST_BYTES) throw SheetRefused(SheetRefused.Reason.TOO_LARGE)
        val targets = HashMap<String, String>(); val found = ArrayList<Sheet>()
        parse("xl/_rels/workbook.xml.rels", required = false) { name, a -> if (name == "Relationship") targets[a.value("Id")] = a.value("Target") }
        parse("xl/workbook.xml", required = true) { name, a ->
            if (name == "sheet") targets[a.value("id")]?.let { t -> found += Sheet(a.value("name"), if (t.startsWith("/")) t.drop(1) else "xl/$t") }
        }
        if (found.size > MOST_SHEETS) throw SheetRefused(SheetRefused.Reason.TOO_MANY_SHEETS)
        sheets = found
        val texts = ArrayList<String>(); val text = StringBuilder(); var inText = false; var sound = false; var size = 0L
        parse("xl/sharedStrings.xml", required = false, onText = { c, from, n -> if (inText && !sound) text.append(c, from, n) }, onEnd = { name ->
            when (name) { "t" -> inText = false; "rPh" -> sound = false; "si" -> { size += text.length; if (size > MOST_LETTERS) throw SheetRefused(SheetRefused.Reason.TOO_LARGE); texts += text.toString(); text.setLength(0) } }
        }) { name, _ -> when (name) { "t" -> inText = true; "rPh" -> sound = true } } // rPh: how to say Japanese words
        shared = texts
    }

    /** Calls [row] with the printed row number and the cells by column, counted from 0. */
    fun read(sheet: Sheet, row: (Int, Map<Int, String>) -> Unit) {
        var number = 0; var column = -1; var type = ""; var inValue = false
        val value = StringBuilder(); var cells = HashMap<Int, String>()
        parse(sheet.path, required = false, onText = { c, from, n -> if (inValue && value.length <= MOST_IN_CELL) value.append(c, from, n) }, onEnd = { name ->
            when (name) {
                "v", "t" -> inValue = false
                "c" -> if (value.isNotEmpty()) cells[column] = text(type, value.toString())
                "row" -> { if (cells.values.any { it.isNotBlank() }) row(number, cells); cells = HashMap() }
            }
        }) { name, a ->
            when (name) {
                "row" -> { number = a.value("r").toIntOrNull() ?: (number + 1); column = -1 }
                "c" -> { column = columnOf(a.value("r")) ?: (column + 1); type = a.value("t"); value.setLength(0) }
                "v", "t" -> inValue = true
            }
        }
    }

    private fun text(type: String, raw: String): String = when (type) {
        "s" -> raw.trim().toIntOrNull()?.let(shared::getOrNull).orEmpty()
        "b" -> if (raw.trim() == "1") "TRUE" else "FALSE"
        "str", "inlineStr", "e", "d" -> raw
        else -> raw.trim().toDoubleOrNull()?.let { java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString() } ?: raw
    }

    private fun columnOf(place: String): Int? = place.takeWhile { it in 'A'..'Z' }.takeIf { it.isNotEmpty() && it.length <= 3 }?.fold(0) { n, c -> n * 26 + (c - 'A' + 1) }?.minus(1)

    private fun Attributes.value(name: String): String { for (i in 0 until length) if (getQName(i).substringAfter(':') == name) return getValue(i); return "" }

    private fun parse(path: String, required: Boolean, onText: (CharArray, Int, Int) -> Unit = { _, _, _ -> }, onEnd: (String) -> Unit = {}, onStart: (String, Attributes) -> Unit) {
        val entry = zip.getEntry(path) ?: if (required) throw SheetRefused(SheetRefused.Reason.NOT_A_SHEET) else return
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, name: String, attributes: Attributes) = onStart(name.substringAfter(':'), attributes)
            override fun endElement(uri: String?, local: String?, name: String) = onEnd(name.substringAfter(':'))
            override fun characters(c: CharArray, from: Int, count: Int) = onText(c, from, count)
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource("".reader()) // nothing outside the file
        }
        try {
            zip.getInputStream(entry).use { PARSERS.newSAXParser().parse(Limited(it), handler) }
        } catch (e: SAXException) {
            // The parser wraps what is thrown while it reads.
            throw generateSequence<Throwable>(e) { it.cause ?: (it as? SAXException)?.exception }.take(5).firstOrNull { it is SheetRefused } ?: SheetRefused(SheetRefused.Reason.NOT_A_SHEET)
        }
    }

    /** A small file can unpack to an endless one. */
    private class Limited(input: InputStream) : FilterInputStream(input) {
        private var left = MOST_UNPACKED
        private fun count(n: Int): Int { left -= n; if (left < 0) throw SheetRefused(SheetRefused.Reason.TOO_LARGE); return n }
        override fun read(): Int = super.read().also { count(1) }
        override fun read(bytes: ByteArray, from: Int, count: Int): Int = super.read(bytes, from, count).also { if (it > 0) count(it) }
    }

    override fun close() = zip.close()

    companion object {
        const val MOST_BYTES = 50_000_000L
        const val MOST_UNPACKED = 400_000_000L
        const val MOST_LETTERS = 40_000_000L
        const val MOST_SHEETS = 1_000
        const val MOST_ROWS = 20_000
        const val MOST_IN_CELL = 32_767
        private val PARSERS = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
    }
}

/** A row that did not become a question. */
data class SheetProblem(val sheet: String, val row: Int, val kind: Kind) {
    enum class Kind { NO_QUESTION, FEW_OPTIONS, ANSWER, SKILL, LEVEL, SECONDS, LANGUAGE, TOO_LONG, SAME_QUESTION }
}

/**
 * Questions that the user wrote in a table, one a row. The first row of a sheet names the columns: question, option_a to
 * option_e, answer, and if wanted explanation, skill_id, level, seconds and language. An older table with the headers
 * Nomor, Soal, Pilihan A to D, Jawaban_Benar and Pembahasan A to D is understood as well.
 */
class QuestionSheet(private val skills: Set<String>) {
    val problems = ArrayList<SheetProblem>()

    /** Calls [use] with some questions at a time. Returns how many rows there were. */
    fun read(file: XlsxFile, use: (skill: String, drafts: List<Draft>) -> Unit): Int {
        var rows = 0; var headers = false
        val waiting = LinkedHashMap<String, ArrayList<Draft>>(); val seen = HashSet<String>()
        for (sheet in file.sheets) {
            var columns: Map<String, Int>? = null
            file.read(sheet) { number, cells ->
                val names = columns
                if (names == null) { columns = header(cells) ?: emptyMap(); if (columns!!.isNotEmpty()) headers = true; return@read }
                if (names.isEmpty()) return@read
                if (++rows > XlsxFile.MOST_ROWS) throw SheetRefused(SheetRefused.Reason.TOO_MANY_ROWS)
                val result = question(number, { name -> names[name]?.let { cells[it]?.trim() }.orEmpty() })
                val problem = result.exceptionOrNull() as? BadRow
                val draft = result.getOrNull()
                when {
                    draft == null -> problems += SheetProblem(sheet.name, number, problem!!.kind)
                    !seen.add(draft.item.printedId) -> problems += SheetProblem(sheet.name, number, SheetProblem.Kind.SAME_QUESTION)
                    else -> waiting.getOrPut(draft.item.sectionCode) { ArrayList() }.let { list -> list += draft; if (list.size >= PART) { use(draft.item.sectionCode, list.toList()); list.clear() } }
                }
            }
        }
        if (!headers) throw SheetRefused(SheetRefused.Reason.NO_HEADERS)
        for ((skill, drafts) in waiting) if (drafts.isNotEmpty()) use(skill, drafts)
        return rows
    }

    private class BadRow(val kind: SheetProblem.Kind) : Exception()

    private fun header(cells: Map<Int, String>): Map<String, Int>? {
        val names = cells.entries.associate { (column, text) -> text.trim().lowercase().replace(Regex("[ _-]+"), "_") to column }
        val known = names.entries.mapNotNull { (name, column) -> (OLD_NAMES[name] ?: name).takeIf { it in NAMES }?.let { it to column } }.toMap()
        return known.takeIf { it.keys.containsAll(NEEDED) }
    }

    private fun question(row: Int, cell: (String) -> String): Result<Draft> = runCatching {
        fun bad(kind: SheetProblem.Kind): Nothing = throw BadRow(kind)
        if (NAMES.any { cell(it).length > XlsxFile.MOST_IN_CELL }) bad(SheetProblem.Kind.TOO_LONG)
        val stem = cell("question").ifEmpty { bad(SheetProblem.Kind.NO_QUESTION) }
        val options = LETTERS.map { cell("option_$it") }
        val used = options.dropLastWhile { it.isEmpty() }
        if (used.size < 2 || used.any { it.isEmpty() }) bad(SheetProblem.Kind.FEW_OPTIONS)
        val printed = cell("answer").trim('(', ')', '.', ' ')
        val answer = printed.lowercase().singleOrNull()?.let { LETTERS.indexOf(it) }?.takeIf { it in used.indices } ?: used.indexOf(cell("answer")).takeIf { it >= 0 } ?: bad(SheetProblem.Kind.ANSWER)
        val skill = cell("skill_id").ifEmpty { MIXED }.also { if (it !in skills) bad(SheetProblem.Kind.SKILL) }
        val level = cell("level").ifEmpty { null }?.let { it.toIntOrNull()?.takeIf { n -> n in 1..5 } ?: bad(SheetProblem.Kind.LEVEL) }
        val seconds = cell("seconds").ifEmpty { null }?.let { it.toIntOrNull()?.takeIf { n -> n in 1..7200 } ?: bad(SheetProblem.Kind.SECONDS) }
        val language = cell("language").lowercase().ifEmpty { "id" }.also { if (it != "id" && it != "en") bad(SheetProblem.Kind.LANGUAGE) }
        val explanation = cell("explanation").ifEmpty { LETTERS.take(4).map { it to cell("explanation_$it") }.filter { it.second.isNotEmpty() }.joinToString("\n") { (letter, text) -> "${letter.uppercase()}. $text" } }
        val item = ItemDraft(
            // The question and its options name it, so that a corrected answer in a later table changes the same question.
            printedId = sha256((listOf(stem) + used).joinToString("\u001F")).take(16), sectionCode = skill, level = level, lang = language,
            body = ItemBody(stem = blocks(stem), response = Response.Choice(used.mapIndexed { i, text -> Option(('A' + i).toString(), blocks(text)) })),
            key = AnswerKey.Choice(listOf(('A' + answer).toString())), keyOrigin = "PRINTED", explanation = if (explanation.isEmpty()) emptyList() else blocks(explanation),
            tags = listOfNotNull(seconds?.let { "$SECONDS$it" }), page = row,
        )
        Draft(item, emptyMap())
    }.onFailure { if (it !is BadRow) throw it }

    private fun blocks(text: String): List<Block> = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.map(::textBlock)

    companion object {
        /** Questions of the user without a skill of their own. */
        const val MIXED = "own.mixed"
        /** A tag that carries the time for one question. */
        const val SECONDS = "seconds:"
        private const val PART = 500
        private val LETTERS = ('a'..'e').toList()
        private val NEEDED = setOf("question", "option_a", "option_b", "answer")
        val COLUMNS = listOf("question", "option_a", "option_b", "option_c", "option_d", "option_e", "answer", "explanation", "skill_id", "level", "seconds", "language")
        private val NAMES = COLUMNS + LETTERS.take(4).map { "explanation_$it" }
        private val OLD_NAMES = mapOf("soal" to "question", "jawaban_benar" to "answer") + LETTERS.take(4).flatMap { listOf("pilihan_$it" to "option_$it", "pembahasan_$it" to "explanation_$it") }
    }
}

/** Writes one sheet of text cells. */
class XlsxWriter(output: OutputStream) : AutoCloseable {
    private val zip = ZipOutputStream(output)
    private val out get() = zip
    private var row = 0

    init {
        entry("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        entry("_rels/.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        entry("xl/_rels/workbook.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        entry("xl/workbook.xml", """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Questions" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
        write("""$XML<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
    }

    private fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); write(XML + text); zip.closeEntry() }
    private fun write(text: String) = out.write(text.toByteArray())

    fun row(cells: List<String>) {
        row++
        val line = StringBuilder("<row r=\"$row\">")
        for ((i, text) in cells.withIndex()) if (text.isNotEmpty()) line.append("<c r=\"${'A' + i}$row\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(text)).append("</t></is></c>")
        write(line.append("</row>").toString())
    }

    private fun escape(text: String) = buildString(text.length) {
        for (c in text) when { c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c.isISOControl() && c != '\n' && c != '\t' -> Unit; else -> append(c) }
    }

    override fun close() { write("</sheetData></worksheet>"); zip.closeEntry(); zip.close() }

    private companion object { const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" }
}
