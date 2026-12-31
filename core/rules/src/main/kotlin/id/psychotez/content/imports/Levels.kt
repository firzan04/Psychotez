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

private val HEAD = Regex("^(\\d{1,2})\\.(\\d)\\.\\d{3}\\s+(?:[A-Z]+ ?)+\\.\\s*")
private val ANSWER = Regex("^\\d{1,2}\\.\\d\\.\\d{3}\\s+Jawaban:\\s*")
private val VALUE = Regex("(\\S+) = (-?\\d+)")
private const val HONEST = "jujur"
private const val LYING = "berdusta"

/** The bank with 18 kinds of puzzles at five levels. Every kind has its own way to answer. */
class LevelDrafts {
    private class Built(val stem: List<Block>, val response: Response, val key: AnswerKey?, val figures: Map<String, CapturedFigure> = emptyMap())

    fun draft(reader: QuestionReader, section: ParsedSection, q: RawQuestion): Draft {
        val head = HEAD.find(q.lines[0].text)
        val skip = head?.value?.length ?: 0
        val printed = section.keys[q.printedId]
        val found = printed?.let { ANSWER.find(it.lines[0].text) }
        // The answer is printed larger than the explanation after it.
        val answerLines = if (printed == null || found == null) emptyList() else printed.lines.takeWhile { it.size >= 8.5f }.mapIndexed { i, l -> if (i == 0) Piece(l, found.value.length) else Piece(l) }
        val answer = reader.rich.paragraphs(answerLines, paragraphs = false).firstOrNull()?.plain.orEmpty()
        val explanation = reader.rich.paragraphs(printed?.lines.orEmpty().dropWhile { it.size >= 8.5f }.map { Piece(it) })
        val built = when (section.code) {
            "1", "4", "5" -> values(reader, section.code, q, skip, answer)
            "2" -> solutions(reader, q, skip, answer)
            "3" -> series(reader, q, skip, answer, explanation.plainText())
            "6" -> one(reader, q, skip, answer, FieldKind.WORDS)
            "7" -> one(reader, q, skip, answer, FieldKind.INTEGER)
            "8" -> dictionary(reader, q, answer)
            "9" -> password(reader, q, skip, answer)
            "10" -> scales(reader, q, answer)
            "11" -> logicGrid(reader, q, skip, answer)
            "12" -> liars(reader, q, skip, answer)
            "13", "14", "15" -> tiles(reader, q, skip, answer)
            "16" -> dice(reader, q, skip, answer)
            "17" -> folds(reader, q, skip, answer)
            else -> net(reader, q, skip, answer)
        }
        val issues = HashSet<IssueCode>()
        if (head != null && q.level != null && head.groupValues[2].toInt() != q.level) issues += IssueCode.LEVEL_MISMATCH
        return Draft(
            ItemDraft(
                printedId = q.printedId, sectionCode = section.code, level = q.level, lang = "id",
                body = ItemBody(stem = built.stem, response = built.response), key = built.key, keyOrigin = built.key?.let { "PRINTED" },
                explanation = explanation, page = q.lines[0].page, keyPage = printed?.lines?.get(0)?.page,
            ),
            built.figures, issues,
        )
    }

    private fun values(reader: QuestionReader, section: String, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, everyLine = true, withOptions = false, relined = section == "5")
        return Built(parts.stem, integers(answer), integerKey(answer), parts.figures)
    }
    private fun integers(answer: String) = Response.Fields(VALUE.findAll(answer).map { Field(it.groupValues[1], it.groupValues[1], FieldKind.INTEGER) }.toList())
    private fun integerKey(answer: String) = VALUE.findAll(answer).associate { it.groupValues[1] to listOf(it.groupValues[2]) }.takeIf { it.isNotEmpty() }?.let { AnswerKey.Fields(it) }

    private fun solutions(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, everyLine = true, withOptions = false)
        val texts = parts.stem.filterIsInstance<Block.Text>().map { it.plain }
        val ask = Regex("Sebutkan (\\d+) nilai ([A-Z]+)").find(texts.last())
        val names = ask?.groupValues?.get(2).orEmpty().map { it.toString() }
        val printed = answer.split(", ").filter { it.length == names.size }.map { digits -> names.zip(digits.map { it.digitToInt() }).toMap() }
        return Built(parts.stem, Response.Solutions(names, ask?.groupValues?.get(1)?.toInt() ?: 1),
            AnswerKey.Equations(texts.filter { '=' in it }, 0, 9, printed).takeIf { printed.isNotEmpty() })
    }

    private fun one(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String, kind: FieldKind): Built {
        val parts = reader.read(q, skip, everyLine = true, withOptions = false, relined = kind == FieldKind.INTEGER)
        return Built(parts.stem, Response.Fields(listOf(Field("1", "", kind))), AnswerKey.Fields(mapOf("1" to listOf(answer))).takeIf { answer.isNotEmpty() })
    }

    /** Four straight sides. A drawn line can have five points too. */
    private val PdfPath.isBox get() = types.size == 5 && (0 until 5).all { i ->
        val x = points[i * 2]; val y = points[i * 2 + 1]
        minOf(x - x0, x1 - x) < 1f && minOf(y - y0, y1 - y) < 1f
    }
    /** Boxes in reading order. */
    private fun boxes(paths: List<PdfPath>): List<List<PdfPath>> {
        val rows = ArrayList<MutableList<PdfPath>>()
        for (b in paths.filter { it.isBox && it.x1 - it.x0 > 14 && it.y1 - it.y0 > 9 }.sortedByDescending { it.y1 }) {
            val row = rows.lastOrNull()
            if (row != null && row[0].y1 - b.y1 < 3) row += b else rows += arrayListOf(b)
        }
        return rows.map { row -> row.sortedBy { it.x0 } }
    }
    private fun PdfPath.holds(x: Float, y: Float) = x in x0..x1 && y in y0..y1
    private fun texts(rows: List<List<PdfPath>>, lines: List<TextLine>): List<String> {
        val chars = lines.flatMap { it.chars }.filter { it.visible }
        return rows.flatten().map { box -> chars.filter { box.holds((it.x0 + it.x1) / 2, (it.y0 + it.y1) / 2) }.sortedBy { it.x0 }.joinToString("") { String(Character.toChars(plain(it.u))) } }
    }
    /** A slot can be cut by the end of a column, but a grid never is. */
    private fun gridSlot(reader: QuestionReader, q: RawQuestion) = reader.slots(q).maxBy { boxes(reader.drawings(it)).size }

    private fun series(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String, why: String): Built {
        val slot = gridSlot(reader, q); val paths = reader.drawings(slot)
        val rows = boxes(paths); val cols = rows.firstOrNull()?.size ?: 0
        val labels = texts(rows, slot.lines)
        // Arrows between the boxes lead to and fro, so the sixth number stands at the end of the second row.
        fun id(position: Int): String { val r = (position - 1) / cols; val c = (position - 1) % cols; return "r${r + 1}c${if (r % 2 == 0) c + 1 else cols - c}" }
        fun label(id: String) = id.drop(1).split('c').map { it.toInt() }.let { (r, c) -> labels[(r - 1) * cols + c - 1] }
        val places = Regex("ke-([\\d, ]+?), dan nilai").find(why)?.groupValues?.get(1)?.split(", ")?.map { id(it.toInt()) }.orEmpty()
        val wanted = answer.split(", ")
        val key = places.takeIf { it.map(::label).sorted() == wanted.sorted() } ?: wanted.map { w -> labels.indices.filter { labels[it] == w } }.takeIf { l -> l.all { it.size == 1 } }?.map { "r${it[0] / cols + 1}c${it[0] % cols + 1}" }
        val inside = slot.lines.filter { l -> rows.flatten().any { it.holds(l.x0 + 1, l.y + 2) } }.toSet()
        val stem = reader.rich.paragraphs(q.lines.filter { it !in inside }.mapIndexedNotNull { i, l -> if (i == 0 && skip >= l.chars.size) null else Piece(l, if (i == 0) skip else 0) })
        return Built(stem, Response.Cells(rows.size, cols, labels, exactly = wanted.size, snake = true), key?.let { AnswerKey.Cells(it) })
    }

    private fun dictionary(reader: QuestionReader, q: RawQuestion, answer: String): Built {
        // Every sentence has its "=". Long ones go on in the next line, left or right of the second column's edge.
        val lines = reline(q.lines)
        val header = lines.indexOfFirst { it.text.trim().startsWith("Susunan") }
        val edge = lines[header].chars.last { it.u == 'A'.code }.x0
        val rows = ArrayList<Array<StringBuilder>>()
        val last = lines.indexOfLast { it.text.trim().startsWith("Sebutkan") }
        for (line in lines.subList(header + 1, last)) {
            val at = line.chars.indexOfFirst { it.u == '='.code }
            if (at >= 0) rows += arrayOf(StringBuilder(), StringBuilder())
            if (rows.isEmpty()) continue
            for ((i, c) in line.chars.withIndex()) {
                if (i == at || c.u < 32) continue
                rows.last()[if (at >= 0 && i > at || at < 0 && c.x0 > edge - 4) 1 else 0].append(String(Character.toChars(plain(c.u))))
            }
            for (cell in rows.last()) cell.append(' ')
        }
        val table = rows.map { r -> r.map { it.toString().trim().replace(Regex("\\s+"), " ").replace(". . .", "?") } }
        val tokens = table.last()[0].split(' ')
        val words = table.dropLast(1).flatMap { it[1].split(' ') }.distinct().sorted()
        val meanings = answer.split(", ")
        val stem = listOf(Block.Table(listOf("Susunan", "Arti"), table)) + reader.rich.paragraphs(lines.drop(last).map { Piece(it) })
        return Built(stem, Response.Fields(tokens.mapIndexed { i, t -> Field("${i + 1}", t, FieldKind.CHOICE, words) }),
            AnswerKey.Fields(meanings.mapIndexed { i, m -> "${i + 1}" to listOf(m) }.toMap()).takeIf { meanings.size == tokens.size })
    }

    private fun password(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, withOptions = false)
        val signs = Regex("Tanda yang dipakai: (.+)\\.$").find((parts.stem.firstOrNull() as? Block.Text)?.plain.orEmpty())?.groupValues?.get(1).orEmpty().split(", ")
        val order = answer.split(' ')
        return Built(parts.stem, Response.Order(signs.map { Label(it, it) }), AnswerKey.Order(order).takeIf { order.sorted() == signs.sorted() })
    }

    private fun scales(reader: QuestionReader, q: RawQuestion, answer: String): Built {
        // Number and title are the only bold letters. Some equations are broken into single signs, so all lines are built again.
        val stem = reader.rich.paragraphs(reline(q.lines, without = { it.bold }).map { Piece(it) }, everyLine = true)
        val equations = stem.map { it.plain }.filter { '=' in it }
        val printed = VALUE.findAll(answer).associate { it.groupValues[1] to it.groupValues[2].toInt() }
        return Built(stem, integers(answer), AnswerKey.Equations(equations, 1, 999, listOf(printed)).takeIf { printed.isNotEmpty() })
    }

    private fun logicGrid(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, withOptions = false)
        val traits = Regex("masing-masing satu (.+?) dan satu (.+?)(?: dan satu (.+?))?, semuanya").find(parts.stem.plainText())?.groupValues?.drop(1)?.filter { it.isNotEmpty() }.orEmpty()
        val people = answer.split("; ").map { it.substringBefore(": ") to it.substringAfter(": ").split(", ") }.sortedBy { it.first }
        val fields = people.flatMap { (name, _) -> traits.mapIndexed { i, t -> Field("$name.$t", "$name · $t", FieldKind.CHOICE, people.map { it.second[i] }.sorted()) } }
        val key = people.flatMap { (name, has) -> traits.mapIndexed { i, t -> "$name.$t" to listOf(has[i]) } }.toMap()
        return Built(parts.stem, Response.Fields(fields), AnswerKey.Fields(key).takeIf { key.isNotEmpty() })
    }

    private fun liars(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, withOptions = false)
        val text = parts.stem.plainText()
        fun names(kind: String) = Regex("$kind: ([^;]+)").find(answer)?.groupValues?.get(1)?.split(", ")?.filter { it != "tidak ada" }.orEmpty()
        val honest = names(HONEST); val lying = names(LYING)
        val people = (honest + lying).sortedBy { text.indexOf("$it berkata") }
        return Built(parts.stem, Response.Matrix(people.map { Option(it, listOf(textBlock(it))) }, listOf(Label(HONEST, HONEST), Label(LYING, LYING))),
            AnswerKey.Matrix(people.associateWith { if (it in honest) HONEST else LYING }).takeIf { people.isNotEmpty() })
    }

    private fun tiles(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val slot = gridSlot(reader, q); val paths = reader.drawings(slot)
        val rows = boxes(paths); val all = rows.flatten(); val cols = rows.firstOrNull()?.size ?: 1
        val labels = texts(rows, slot.lines)
        val figures = LinkedHashMap<String, CapturedFigure>()
        fun keep(f: CapturedFigure): String { figures[f.sha256] = f; return f.sha256 }
        val rest = paths.filter { it !in all }
        val assets = all.map { box -> keep(reader.pool.same(capture(rest.filter { box.holds((it.x0 + it.x1) / 2, (it.y0 + it.y1) / 2) }, frame = box))) }
        val top = all.maxOf { it.y1 }
        val reference = rest.filter { it.y0 >= top - 1 }
        val inside = slot.lines.filter { l -> l.size < 6 && all.any { it.holds(l.x0 + 1, l.y + 1) } }.toSet()
        val text = reader.rich.paragraphs(q.lines.filter { it !in inside }.mapIndexedNotNull { i, l -> if (i == 0 && skip >= l.chars.size) null else Piece(l, if (i == 0) skip else 0) })
        val stem = if (reference.isEmpty()) text else listOf(Block.Figure(keep(reader.pool.same(capture(reference))), q.printedId)) + text
        val numbers = answer.split(", ").mapNotNull { n -> labels.indexOf(n).takeIf { it >= 0 } }
        return Built(stem, Response.Cells(rows.size, cols, labels, assets, exactly = numbers.size), AnswerKey.Cells(numbers.map { "r${it / cols + 1}c${it % cols + 1}" }).takeIf { numbers.isNotEmpty() }, figures)
    }

    private fun dice(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, below = 12f, withOptions = false)
        return Built(parts.stem, integers(answer), integerKey(answer), parts.figures)
    }

    private fun folds(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, withOptions = false)
        val labels = ('A'..'F').flatMap { r -> (1..6).map { "$r$it" } }
        val ids = answer.split(", ").mapNotNull { a -> labels.indexOf(a).takeIf { it >= 0 } }.map { "r${it / 6 + 1}c${it % 6 + 1}" }
        return Built(parts.stem, Response.Cells(6, 6, labels), AnswerKey.Cells(ids).takeIf { ids.isNotEmpty() }, parts.figures)
    }

    private fun net(reader: QuestionReader, q: RawQuestion, skip: Int, answer: String): Built {
        val parts = reader.read(q, skip, withOptions = false)
        val signs = q.lines.drop(1).filter { it.size < 8.5f }.sortedByDescending { it.y }.flatMap { l -> l.chars.filter { it.visible } }.map { String(Character.toChars(plain(it.u))) }
        val asked = Regex("berhadapan dengan (\\S+)\\.").find(parts.stem.plainText())?.groupValues?.get(1)
        if (asked == null) {
            val pairs = answer.split(", ").map { it.split(" dengan ") }
            return Built(parts.stem, Response.Pairs(signs.map { Label(it, it) }, signs.size / 2), AnswerKey.Pairs(pairs).takeIf { pairs.flatten().sorted() == signs.sorted() }, parts.figures)
        }
        val options = signs.filter { it != asked }.mapIndexed { i, s -> Option(('A' + i).toString(), listOf(textBlock(s))) }
        return Built(parts.stem, Response.Choice(options), options.firstOrNull { it.blocks.plainText() == answer }?.let { AnswerKey.Choice(listOf(it.id)) }, parts.figures)
    }
}
