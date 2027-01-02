package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run

/**
 * Ten personality instruments of 50 items. Every instrument has its own form and its own way to print the scale of an answer.
 * The advice of the book on what to answer for which job is not read: people answer for themselves.
 *
 * @param known keys that somebody has checked, by "package.item". Where the book differs, they decide.
 */
class InstrumentBook(private val known: Map<String, AnswerKey> = emptyMap()) : BankReader {
    override val profileId = "instrument-book"
    override val version = 1
    override val bankId = "ppm"
    override val passes = 1
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 2..4)

    private enum class Content { ITEMS, KEYS, EXPLANATIONS }
    private class Entry(val number: Int) { val lines = ArrayList<TextLine>() }

    override fun sections(file: PageSource) = sequence {
        val hyphens = Hyphens(); val parts = HashMap<Pair<Int, Content>, ArrayList<TextLine>>(); var open: ArrayList<TextLine>? = null
        for (n in 1..file.pageCount) {
            val page = file.page(n) ?: continue
            for (l in buildLines(PdfPage(page.number, page.width, page.chars, emptyList(), page.height), FOOT, HEAD, 1)) {
                hyphens.learn(l)
                val title = if (l.bold && l.size > TITLE) SECTION.find(l.text.trim()) else null
                if (title != null) {
                    val (number, name) = title.destructured
                    val what = when { name.startsWith("Soal") || name.startsWith("Kartu") -> Content.ITEMS; name.startsWith("Kunci") -> Content.KEYS; name.startsWith("Pembahasan Lengkap") -> Content.EXPLANATIONS; else -> null }
                    open = what?.let { parts.getOrPut(number.toInt() to it) { ArrayList() } }
                } else if (l.bold && l.size > TITLE) open = null
                else open?.add(l)
            }
        }
        for (book in 1..BOOKS) {
            val items = entries(parts[book to Content.ITEMS].orEmpty(), if (book in SPOKEN) SPOKEN.getValue(book) else NUMBER)
            val keys = entries(parts[book to Content.KEYS].orEmpty(), NUMBER).associate { it.number to plain(it.lines, hyphens) }
            val notes = entries(parts[book to Content.EXPLANATIONS].orEmpty(), BEST).associateBy { it.number }
            requireEnough(items.size, ITEMS); requireEnough(keys.size, ITEMS)
            val rich = RichReader(hyphens, notes.values.flatMap { it.lines })
            yield(SectionDrafts(book.toString(), items.map { e -> draft(book, e, keys[e.number], hyphens, notes[e.number]?.let { explanation(it, rich) }.orEmpty()) }))
        }
    }

    /** Cuts the lines at 1., 2., 3. and so on. */
    private fun entries(lines: List<TextLine>, head: Regex): List<Entry> {
        val out = ArrayList<Entry>()
        for (l in lines) {
            val text = l.text.trim()
            if (FURNITURE.any(text::startsWith)) continue
            val n = head.find(text)?.groupValues?.get(1)?.toInt()
            if (n == (out.lastOrNull()?.number ?: 0) + 1) out += Entry(n)
            out.lastOrNull()?.lines?.add(l)
        }
        return out
    }

    private fun plain(lines: List<TextLine>, hyphens: Hyphens) = hyphens.join(lines.map { it.text }).replace(SPACES, " ").trim()

    /** Everything after "Kompetensi: ". The order of the answers and the jobs around it belong to the scoring. */
    private fun explanation(entry: Entry, rich: RichReader): List<Block> {
        val text = rich.paragraphs(entry.lines.takeWhile { !it.text.trim().startsWith("Relevan") }.map { Piece(it) }, paragraphs = false, skipBold = true).single()
        val from = text.plain.indexOf("Kompetensi")
        return if (from < 0) emptyList() else listOf(text.drop(from))
    }

    private fun draft(book: Int, entry: Entry, printed: String?, hyphens: Hyphens, explanation: List<Block>): Draft {
        val id = "$book.${entry.number.toString().padStart(2, '0')}"
        val lines = entry.lines
        fun text(own: List<TextLine>) = plain(own, hyphens).replaceFirst(LEAD, "")
        val body = when (book) {
            2, 5 -> text(lines).let { t -> val statement = listOf(textBlock((if (book == 2) SCALE else TRUTH).replace(t, "")))
                ItemBody(stem = statement, response = if (book == 2) Response.Matrix(listOf(Option("1", emptyList())), (1..5).map { Label(it.toString(), it.toString()) }) else choice(listOf("T" to "True", "F" to "False"))) }
            3 -> ItemBody(stem = emptyList(), response = Response.Order(WORDS.find(text(lines))!!.groupValues.drop(1).mapIndexed { i, w -> Label(('A' + i).toString(), w) }))
            4 -> ItemBody(stem = emptyList(), response = Response.Choice(columns(lines[0]).mapIndexed { i, w -> Option(('A' + i).toString(), listOf(textBlock(w))) }, min = 0, max = 4))
            6, 9 -> lines.indexOfFirst { l -> isSmall(l.chars.first { it.visible }) }.let { from -> ItemBody(stem = listOf(textBlock(text(lines.take(from)))), response = choice(inRow(lines.drop(from), hyphens))) }
            10 -> ItemBody(stem = listOf(textBlock(text(lines))), response = Response.QSort(listOf(Label("1", text(lines))), COLUMNS))
            else -> {
                val from = lines.indexOfFirst { it.isOption('A') && it !== lines[0] }
                val own = ArrayList<ArrayList<TextLine>>()
                for (l in lines.drop(from)) if (l.isOption('A' + own.size)) own += arrayListOf(l) else own.last() += l
                val options = own.mapIndexed { i, o -> ('A' + i).toString() to plain(o, hyphens).substring(2) }
                when (book) {
                    8 -> ItemBody(stem = listOf(textBlock(text(lines.take(from)))), response = choice(options))
                    else -> ItemBody(
                        stem = if (book == 1) emptyList() else listOf(Block.Text(listOf(Run(text(lines.take(1)), BOLD))), textBlock(plain(lines.subList(1, from), hyphens))),
                        response = Response.Matrix((if (book == 1) listOf("M" to "Most", "L" to "Least") else listOf("B" to "Best", "W" to "Worst")).map { (k, t) -> Option(k, listOf(textBlock(t))) }, options.map { (k, t) -> Label(k, t) }, columnsUnique = true),
                    )
                }
            }
        }
        val key = printed?.let { key(book, it.replaceFirst(LEAD, "")) }; val checked = known[id]
        val item = ItemDraft(printedId = id, sectionCode = book.toString(), lang = "en", body = body, key = key, keyOrigin = key?.let { "PRINTED" }, explanation = explanation, page = lines[0].page)
        return Draft(item, emptyMap(), if (checked != null && key != checked) setOf(IssueCode.KEY_MISMATCH) else emptySet(), computed = checked.takeIf { it != key })
    }

    /** A bold letter begins an option. "A client asks …" does not. */
    private fun TextLine.isOption(letter: Char) = bold && x0 < LABEL_EDGE && text.trim().startsWith("$letter ")

    private fun choice(options: List<Pair<String, String>>) = Response.Choice(options.map { (k, t) -> Option(k, listOf(textBlock(t))) })

    /** The letters a, b and c in little boxes stand between the answers. */
    private fun isSmall(c: PdfChar) = c.size < SMALL
    private fun inRow(lines: List<TextLine>, hyphens: Hyphens): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, ArrayList<StringBuilder>>>()
        for (l in lines) {
            out.lastOrNull()?.second?.add(StringBuilder())
            for (c in l.chars) if (c.visible && isSmall(c)) out += c.u.toChar().toString() to arrayListOf(StringBuilder()) else out.lastOrNull()?.second?.last()?.append(Character.toChars(c.u))
        }
        return out.map { (k, t) -> k to hyphens.join(t.map { it.toString() }) }
    }

    /** Four words with wide gaps between them. */
    private fun columns(line: TextLine): List<String> {
        val out = ArrayList<StringBuilder>(); var end = Float.NEGATIVE_INFINITY
        for (c in line.chars.dropWhile { it.u != '.'.code }.drop(1).filter { it.visible }) {
            if (c.x0 - end > GAP) out += StringBuilder() else if (c.x0 - end > c.size * 0.18f) out.last().append(' ')
            out.last().append(Character.toChars(c.u)); end = c.x1
        }
        return out.map { it.toString() }
    }

    private fun key(book: Int, text: String): AnswerKey? {
        val points: Map<String, Map<String, Int>> = when (book) {
            1, 3, 8 -> Regex("([A-D])=(\\w+)").findAll(text).associate { it.groupValues[1] to mapOf(it.groupValues[2] to 1) }
            2 -> Regex("([A-Z])\\(([+−-])\\)").findAll(text).associate { "1" to mapOf(it.groupValues[1] to sign(it.groupValues[2])) }
            4 -> Regex(" ([A-D])([+−-])(?=;|\\s|$)").findAll(text).take(4).withIndex().associate { (i, m) -> ('A' + i).toString() to mapOf(m.groupValues[1] to sign(m.groupValues[2])) }
            5 -> Regex("([A-Z]{3}): ([TF])").findAll(text).associate { it.groupValues[2] to mapOf(it.groupValues[1] to 1) }
            6 -> Regex("([ab])=([A-Z])").findAll(text).associate { it.groupValues[1] to mapOf(it.groupValues[2] to 1) }
            7 -> Regex("([BW])=([A-D])").findAll(text).associate { it.groupValues[2] to mapOf(it.groupValues[1] to 1) }
            9 -> Regex("([A-Z]\\d?): (?:tinggi|benar) = ([abc])").findAll(text).associate { it.groupValues[2] to mapOf(it.groupValues[1] to 1) }
            else -> Regex("^(.+?) \\([A-Z]+\\)").findAll(text).associate { "1" to mapOf(it.groupValues[1] to 1) }
        }
        return points.takeIf { it.isNotEmpty() }?.let(AnswerKey::Scales)
    }
    private fun sign(s: String) = if (s == "+") 1 else -1

    private companion object {
        const val BOOKS = 10
        const val ITEMS = 50
        const val HEAD = 790f
        const val FOOT = 45f
        const val TITLE = 9.5f
        const val SMALL = 6.5f
        const val GAP = 9f
        const val LABEL_EDGE = 70f
        val SECTION = Regex("^(\\d{1,2})\\.\\d{1,2} (.+)$")
        val NUMBER = Regex("^(\\d{1,2})\\. ")
        val BEST = Regex("^(\\d{1,2})\\. Best = ")
        val SPOKEN = mapOf(1 to Regex("^Block (\\d+)\\b"), 7 to Regex("^Scenario (\\d+)\\. "), 8 to Regex("^Set (\\d+)\\. "))
        val LEAD = Regex("^(?:(?:Scenario|Set) )?\\d{1,2}\\. ")
        val SCALE = Regex(" 1 2 3 4 5$")
        val TRUTH = Regex(" T F$")
        val WORDS = Regex("^A (.+?) B (.+?) C (.+?) D (.+)$")
        val SPACES = Regex("\\s+")
        val FURNITURE = listOf("SD D N A SA", "T F", "Best Worst", "No Tulis", "No Kotak", "No Statement")
        /** Column by column: how many of the 50 cards it takes. */
        val COLUMNS = mapOf(-3 to 3, -2 to 6, -1 to 9, 0 to 14, 1 to 9, 2 to 6, 3 to 3)
    }
}
