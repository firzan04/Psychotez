package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response

private val NUMBER = Regex("^[ABCDGM]\\d{1,2}\\s+")
private val ANSWER_KEY = Regex("^[ABCD]\\d{1,2} \\(([A-E])\\)\\s*|^[GM]\\d{1,2} (?:\\(([A-E])\\)\\s*|Jawaban:\\s*)")
private val PATTERN = Regex("\\s*\\(Pola ([A-D]\\d{1,2})\\)\\.?$")
private val KIND = Regex("^\\(([A-Z][a-z]+(?:[ -][a-z]+)*(?:: [a-z]+)?)\\)\\s*")
private val SHARED = Regex("^Questions ([GM])(\\d+)\\D+(\\d+) ")
private val STATEMENT = Regex("^\\((\\d)\\)\\s*")
/** Names of the bars stand this far under a chart. */
private const val BELOW = 9f
private const val BOX = 0x25A1

/** The mock-up tests: 15 packages of 80 questions, and 64 questions in the style of GRE and GMAT with many ways to answer. */
class PackageDrafts {
    fun draft(reader: QuestionReader, section: ParsedSection): SectionDrafts {
        val stimuli = ArrayList<StimulusDraft>(); val shared = HashMap<String, Pair<String, Int>>()
        val questions = section.items.values.map { q ->
            val cut = q.lines.indexOfFirst { SHARED.containsMatchIn(it.text) }
            if (cut < 0) return@map q to q.lines
            // The shared text is printed before its first question, so it hangs on the question above it.
            val (letter, from, to) = SHARED.find(q.lines[cut].text)!!.destructured
            val id = "${section.code}.$letter$from-$letter$to"
            val parts = reader.read(q, 0, within = q.lines.drop(cut), below = BELOW, withOptions = false)
            stimuli += StimulusDraft(id, "en", parts.stem, q.lines[cut].page, parts.figures)
            for ((i, n) in (from.toInt()..to.toInt()).withIndex()) shared["${section.code}.$letter${n.toString().padStart(2, '0')}"] = id to i + 1
            q to q.lines.take(cut)
        }
        val grid = letters(section.grid)
        val items = questions.map { (q, lines) -> draft(reader, section, q, lines, grid, shared[q.printedId]) }
        return SectionDrafts(section.code, items, stimuli, orphans = section.orphans.size)
    }

    /** The grid prints ten letters for each part: "A A D B A B D A B A D". */
    private fun letters(grid: List<String>): Map<String, String> {
        val out = HashMap<String, String>(); var first = 1
        for (line in grid) {
            val cells = line.trim().split(' ')
            if (cells[0].startsWith("No")) { first = cells.firstNotNullOf { it.toIntOrNull() }; continue }
            if (cells.size == 11 && cells.all { it.length == 1 }) for (i in 1..10) out[cells[0] + (first + i - 1).toString().padStart(2, '0')] = cells[i]
        }
        return out
    }

    private fun draft(reader: QuestionReader, section: ParsedSection, q: RawQuestion, lines: List<TextLine>, grid: Map<String, String>, shared: Pair<String, Int>?): Draft {
        val issues = HashSet<IssueCode>(); val tags = ArrayList<String>()
        val number = q.printedId.substringAfterLast('.')
        val printed = section.keys[q.printedId]
        val found = printed?.let { ANSWER_KEY.find(it.lines[0].text) }
        val long = found != null && "Jawaban" in found.value
        val answer = if (printed == null || found == null) "" else if (long) Regex(".*").find(printed.lines.takeWhile { it.size >= 8.5f }.joinToString(" ") { it.text }.drop(found.value.length))!!.value.trim() else found.groupValues[1] + found.groupValues[2]
        if (section.code != "X" && grid[number] != answer) issues += IssueCode.KEY_MISMATCH
        val why = when {
            printed == null || found == null -> emptyList()
            long -> printed.lines.dropWhile { it.size >= 8.5f }.map { Piece(it) }
            else -> printed.lines.mapIndexed { i, l -> if (i == 0) Piece(l, found.value.length) else Piece(l) }
        }
        val explanation = tip(reader.rich.paragraphs(why)).let { blocks ->
            val last = blocks.lastOrNull() ?: return@let blocks
            val pattern = PATTERN.find(last.plain) ?: return@let blocks
            tags += "pattern:${pattern.groupValues[1]}"
            blocks.dropLast(1) + listOfNotNull(last.take(pattern.range.first).takeIf { it.runs.isNotEmpty() })
        }
        val built = if (section.code == "X") special(reader, q, lines, answer, tags) else choice(reader, q, lines, answer)
        return Draft(
            ItemDraft(
                printedId = q.printedId, sectionCode = if (section.code == "X") "X.${number[0]}" else "${section.code}.${number[0]}", level = section.code[0].digitToIntOrNull(), lang = "en",
                body = ItemBody(stem = built.stem, response = built.response), key = built.key, keyOrigin = built.key?.let { "PRINTED" },
                explanation = explanation, stimulusId = shared?.first, stimulusOrdinal = shared?.second, tags = tags, page = q.lines[0].page, keyPage = printed?.lines?.get(0)?.page,
            ),
            built.figures, issues,
        )
    }

    /** "Trik: …" is printed bold. It becomes a paragraph of its own, so that the screen can set it apart. */
    private fun tip(blocks: List<Block.Text>): List<Block.Text> {
        val first = blocks.firstOrNull() ?: return blocks
        if (!first.plain.startsWith("Trik:")) return blocks
        val bold = first.runs.takeWhile { it.s and BOLD != 0 || it.t.isBlank() }.sumOf { it.t.length }
        return listOf(first.take(bold), first.drop(bold)).filter { it.runs.isNotEmpty() } + blocks.drop(1)
    }

    private class Built(val stem: List<Block>, val response: Response, val key: AnswerKey?, val figures: Map<String, CapturedFigure>)
    private fun options(parts: Parts) = parts.options.map { (letter, blocks) -> Option(letter.toString(), blocks) }

    private fun choice(reader: QuestionReader, q: RawQuestion, lines: List<TextLine>, answer: String): Built {
        val parts = reader.read(q, NUMBER.find(q.lines[0].text)!!.value.length, within = lines, below = BELOW)
        return Built(parts.stem.map(::quantities), Response.Choice(options(parts)), AnswerKey.Choice(listOf(answer)).takeIf { answer.isNotEmpty() }, parts.figures)
    }

    private fun special(reader: QuestionReader, q: RawQuestion, lines: List<TextLine>, answer: String, tags: MutableList<String>): Built {
        val text = lines[0].text
        val number = NUMBER.find(text)!!.value.length
        val kind = KIND.find(text.substring(number))
        val skip = number + (kind?.value?.length ?: 0)
        if (kind != null) tags += "format:" + kind.groupValues[1].lowercase().replace(": ", ":").replace(' ', '-')
        val chosen = Regex("\\b[A-I]\\b").findAll(answer.substringBefore('(')).map { it.value }.toList()
        return when (kind?.groupValues?.get(1)?.substringBefore(':')) {
            "Numeric entry" -> {
                val parts = reader.read(q, skip, within = lines, lines = lines.filter { !it.text.trim().startsWith("Answer:") }, below = BELOW, withOptions = false)
                val unit = if ('%' in answer) "%" else ""
                val value = Regex("-?[\\d,]*\\.?\\d+").find(answer.replace('\u2212', '-'))?.value?.replace(",", "")
                Built(parts.stem.filter { it !is Block.Figure }, Response.Fields(listOf(Field("1", unit, FieldKind.DECIMAL))), value?.let { AnswerKey.Fields(mapOf("1" to listOf(it))) }, emptyMap())
            }
            "Select all that apply" -> {
                val at = lines.indexOfFirst { it.chars.any { c -> c.u == BOX } }
                val parts = reader.read(q, skip, within = lines, lines = lines.take(at), below = BELOW, withOptions = false)
                val options = ArrayList<Pair<String, ArrayList<Piece>>>()
                for (line in lines.drop(at)) {
                    val starts = line.chars.indices.filter { i -> line.chars[i].u == BOX }
                    if (starts.isEmpty()) { options.last().second += Piece(line); continue }
                    for ((n, i) in starts.withIndex()) {
                        val letter = (i + 1 until line.chars.size).first { line.chars[it].visible }
                        options += line.chars[letter].u.toChar().toString() to arrayListOf(Piece(line, letter + 1, starts.getOrNull(n + 1) ?: line.chars.size))
                    }
                }
                Built(parts.stem, Response.Choice(options.map { (id, pieces) -> Option(id, reader.rich.paragraphs(pieces, paragraphs = false)) }, 1, options.size), AnswerKey.Choice(chosen).takeIf { chosen.isNotEmpty() }, parts.figures)
            }
            "Sentence equivalence" -> {
                val parts = reader.read(q, skip, within = lines, below = BELOW)
                Built(parts.stem, Response.Choice(options(parts), 2, 2), AnswerKey.Choice(chosen).takeIf { chosen.size == 2 }, parts.figures)
            }
            "Text completion" -> {
                val at = lines.indexOfFirst { it.text.startsWith("Blank (i)") }
                if (at < 0) return choiceOf(reader.read(q, skip, within = lines, below = BELOW), chosen)
                val parts = reader.read(q, skip, within = lines, lines = lines.take(at), below = BELOW, withOptions = false)
                Built(parts.stem, Response.Cloze(lines.drop(at).map { labels(it.text) }), AnswerKey.Cloze(chosen).takeIf { it.ids.size == lines.size - at }, parts.figures)
            }
            "Graphics interpretation" -> {
                val rows = lines.indices.filter { splitOptions(listOf(lines[it])).options.size >= 2 }
                val parts = reader.read(q, skip, within = lines, lines = lines.filterIndexed { i, _ -> i !in rows }, below = BELOW, withOptions = false)
                val blanks = rows.mapIndexed { n, i -> labels(lines[i].text).map { Label("${n + 1}${it.id}", it.text) } }
                val wanted = Regex("\\(\\d\\) ([^;]+)").findAll(answer).map { it.groupValues[1].trim() }.toList()
                val ids = blanks.zip(wanted).mapNotNull { (labels, w) -> labels.firstOrNull { it.text == w }?.id }
                Built(parts.stem, Response.Cloze(blanks), AnswerKey.Cloze(ids).takeIf { ids.size == blanks.size }, parts.figures)
            }
            "Table analysis" -> {
                val at = lines.indexOfFirst { STATEMENT.containsMatchIn(it.text) }
                val parts = reader.read(q, skip, within = lines, lines = lines.take(at), below = BELOW, withOptions = false)
                val rows = ArrayList<Pair<String, ArrayList<Piece>>>()
                for (line in lines.drop(at)) {
                    val number = STATEMENT.find(line.text)
                    if (number == null) rows.last().second += Piece(line) else rows += number.groupValues[1] to arrayListOf(Piece(line, number.value.length))
                }
                val key = Regex("\\((\\d)\\) (Yes|No)").findAll(answer).associate { it.groupValues[1] to it.groupValues[2].lowercase() }
                Built(parts.stem, Response.Matrix(rows.map { (id, pieces) -> Option(id, reader.rich.paragraphs(pieces, paragraphs = false)) }, listOf(Label("yes", "Yes"), Label("no", "No"))), AnswerKey.Matrix(key).takeIf { key.size == rows.size }, parts.figures)
            }
            "Two-part analysis" -> {
                val parts = reader.read(q, skip, within = lines, below = BELOW, withOptions = false)
                val table = parts.stem.filterIsInstance<Block.Table>().first()
                val names = table.header.dropLast(1); val values = table.rows.map { it.last() }
                val key = names.zip(answer.split(";").map { it.trim().substringAfterLast(' ') }).toMap()
                Built(parts.stem - table, Response.Matrix(names.map { Option(it, listOf(textBlock(it))) }, values.map { Label(it, it) }), AnswerKey.Matrix(key).takeIf { key.size == names.size }, parts.figures)
            }
            else -> choiceOf(reader.read(q, skip, within = lines, below = BELOW), chosen)
        }
    }
    /** The table with the two quantities has one row, however many lines it takes. */
    private fun quantities(block: Block): Block =
        if (block is Block.Table && block.rows.size > 1 && block.header == listOf("Quantity A", "Quantity B")) block.copy(rows = listOf(block.header.indices.map { c -> block.rows.joinToString(" ") { it[c] }.trim() })) else block
    private fun choiceOf(parts: Parts, chosen: List<String>) = Built(parts.stem.map(::quantities), Response.Choice(options(parts)), AnswerKey.Choice(chosen).takeIf { chosen.size == 1 }, parts.figures)
    private fun labels(line: String): List<Label> = Regex("\\(([A-I])\\)\\s*(.+?)(?=\\s*\\([A-I]\\)|\\s*$)").findAll(line).map { Label(it.groupValues[1], it.groupValues[2]) }.toList()
}
