package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemDraft
import kotlin.math.abs

enum class IssueCode {
    EMPTY_STEM, OPTION_COUNT, OPTION_EMPTY, OPTIONS_EQUAL, KEY_MISSING, KEY_NOT_AN_OPTION, KEY_MISMATCH, REPEATED_ID, LEVEL_MISMATCH,
    TABLE_GAP, BLANK_COUNT, FIGURE_MISSING, CROP_SHOWS_KEY, BAD_CHARACTER, STIMULUS_BROKEN, PERSONAL_DETAIL, SAME_TEXT_DIFFERENT_KEY,
    ORPHAN_LINE, EXPLANATION_MISSING, SECTION_COUNT, PAGE_FAILED, OCR_LOW, OCR_UNREADABLE,
}

/** A text, table or chart that several questions share. */
class StimulusDraft(val id: String, val lang: String, val blocks: List<Block>, val page: Int, val figures: Map<String, StoredFigure> = emptyMap())

/**
 * One question with the drawings it shows.
 * @property computed the answer that a rule in the app works out, where it differs from the printed one
 * @property retired why nobody can answer this question, such as a text to hear without its sound
 */
class Draft(val item: ItemDraft, val figures: Map<String, StoredFigure>, val issues: Set<IssueCode> = emptySet(), val computed: AnswerKey? = null, val retired: String? = null)

/**
 * @property repeated numbers that the file prints a second time. The second question is left out.
 * @property instructionLang the language of [instruction]
 */
class SectionDrafts(val code: String, val items: List<Draft>, val stimuli: List<StimulusDraft> = emptyList(), val hint: List<Block> = emptyList(), val instruction: List<Block> = emptyList(), val orphans: Int = 0, val repeated: List<String> = emptyList(), val instructionLang: String = "en")

/** A question cut into its parts, before anyone has looked at the answer. */
class Parts(val stem: List<Block>, val options: Map<Char, List<Block>>, val figures: Map<String, CapturedFigure>, val tables: List<ParsedTable>)

/** The lines above headings and around notes are as wide as a column. */
private const val COLUMN_RULE = 250f
/** Names of points stand beside a drawing in smaller type than the text. */
private const val SMALL = 7f
private val DIGITS = '0'.code..'9'.code

/** Puts characters back into lines by their place on the page. Only for text without raised or lowered letters. */
fun reline(lines: List<TextLine>, without: (PdfChar) -> Boolean = { false }): List<TextLine> {
    val out = ArrayList<TextLine>()
    val rows = ArrayList<MutableList<PdfChar>>()
    for (c in lines.flatMap { it.chars }.filter { it.visible && !without(it) }.sortedByDescending { it.oy }) {
        val row = rows.lastOrNull()
        if (row != null && abs(row[0].oy - c.oy) < 2f) row += c else rows += arrayListOf(c)
    }
    for (row in rows) {
        row.sortBy { it.x0 }
        val chars = ArrayList<PdfChar>()
        for (c in row) {
            val last = chars.lastOrNull()
            // Figures are narrow but stand half a letter size apart.
            val oneNumber = last != null && last.u in DIGITS && c.u in DIGITS && c.ox - last.ox < c.size * 0.6f
            if (last != null && !oneNumber && c.x0 - last.x1 > c.size * 0.15f) chars += PdfChar(' '.code, last.x1, c.y0, c.x0, c.y1, last.x1, c.oy, c.size, c.font, generated = true)
            chars += c
        }
        out += TextLine(lines[0].page, lines[0].col, row[0].oy, chars, chars.joinToString("") { String(Character.toChars(it.u)) })
    }
    return out
}

/** Reads the questions of one section. [page] gives a page of the file by its number, [pool] knows the drawings of the whole file. */
class QuestionReader(section: ParsedSection, hyphens: Hyphens, minY: Float, maxY: Float, private val columns: Int, val pool: FigurePool = FigurePool(), private val page: (Int) -> PdfPage) {
    val rich = RichReader(hyphens, section.lines)
    private val finder = SlotFinder(section.lines, minY, maxY)

    fun slots(q: RawQuestion) = finder.slots(q.lines)

    /** The drawings of a slot. Short lines under a word are blanks. */
    fun drawings(slot: Slot): List<PdfPath> {
        val page = page(slot.page)
        val blanks = slot.lines.flatMap { it.blanks }.toSet()
        return page.paths.filter { p ->
            val y = (p.y0 + p.y1) / 2
            y > slot.bottom && y < slot.top && (columns == 1 || ((p.x0 + p.x1) / 2 < page.width / 2) == (slot.col == 0)) && abs(p.x1 - p.x0 - COLUMN_RULE) > 1.5f && p !in blanks
        }
    }

    /**
     * @param skip letters of the printed number, left out of the text
     * @param everyLine each printed line is a paragraph
     * @param below how far under a drawing its labels may stand
     * @param within the part of the question to read, without a gap
     * @param lines leaves out lines of that part, but not the drawings beside them
     * @param drawn false where the page only draws a box to write in
     * @param relined builds the lines again from the places of the letters, without number and title
     */
    fun read(q: RawQuestion, skip: Int, everyLine: Boolean = false, below: Float = 2f, within: List<TextLine> = q.lines, lines: List<TextLine> = within, withOptions: Boolean = true, drawn: Boolean = true, relined: Boolean = false): Parts {
        val name = q.printedId
        val head = if (relined) q.lines[0].chars.filter { it.bold }.toSet() else emptySet()
        val slots = finder.slots(within).map { s -> if (relined) Slot(s.page, s.col, s.top, s.bottom, reline(s.lines) { it in head }) else s }
        return assemble(name, if (relined) 0 else skip, everyLine, below, if (relined) slots.flatMap { it.lines } else lines, withOptions, drawn, slots)
    }

    private fun assemble(name: String, skip: Int, everyLine: Boolean, below: Float, lines: List<TextLine>, withOptions: Boolean, drawn: Boolean, slots: List<Slot>): Parts {
        val split = if (withOptions) splitOptions(lines) else SplitQuestion(lines.map { Piece(it) }, LinkedHashMap())
        val gone = HashSet<TextLine>()
        val extra = ArrayList<Triple<Int, Float, Block>>()
        val figures = LinkedHashMap<String, CapturedFigure>()
        val optionFigures = HashMap<Char, MutableList<Block>>()
        val tables = ArrayList<ParsedTable>()
        val stemLines = split.stem.map { it.line }.toSet()
        for ((n, slot) in slots.withIndex()) {
            val all = if (drawn) drawings(slot) else emptyList()
            val here = slot.lines.filter { it in lines }
            val lined = findLinedTables(here, all)
            for (t in lined) { gone += t.lines; extra += Triple(n, t.y1, Block.Table(emptyList(), t.rows)) }
            for (t in findTables(here, all.filter { r -> r.isRule && lined.none { r.y1 > it.y0 - 1 && r.y0 < it.y1 + 1 } })) {
                if (t.lines.any { it in gone }) continue
                tables += t; gone += t.lines
                extra += Triple(n, t.top, table(t))
            }
            val own = tables.filter { t -> t.lines.any { it in slot.lines } }
            val rest = all.filter { p -> own.none { p.y0 > it.bottom - 9 && p.y1 < it.top + 16 && p.x0 > it.rule.x0 - 3 && p.x1 < it.rule.x1 + 3 } && lined.none { p.y0 > it.y0 - 2 && p.y1 < it.y1 + 2 && p.x0 > it.x0 - 2 && p.x1 < it.x1 + 2 } }
            for ((option, paths) in assignFigures(here, rest)) {
                if (option == null) {
                    val lo = paths.minOf { it.y0 } - below; val hi = paths.maxOf { it.y1 } + 1
                    val labels = here.filter { it in stemLines && it !in gone && it.y in lo..(if (it.size < SMALL) hi + 3 else hi) && splitOptions(listOf(it)).options.isEmpty() }
                    gone += labels
                    val figure = pool.same(capture(paths, labels.flatMap { l -> l.chars.filter { it.visible } }))
                    figures[figure.sha256] = figure
                    extra += Triple(n, hi, Block.Figure(figure.sha256, name))
                } else {
                    val figure = pool.same(capture(paths))
                    figures[figure.sha256] = figure
                    optionFigures.getOrPut(option) { ArrayList() } += Block.Figure(figure.sha256, "$name $option")
                }
            }
        }
        val slotOf = HashMap<TextLine, Int>().apply { slots.forEachIndexed { n, s -> s.lines.forEach { put(it, n) } } }
        val stem = ArrayList<Block>(); val waiting = ArrayList<Piece>()
        fun flush() { if (waiting.isNotEmpty()) stem += rich.paragraphs(waiting, everyLine = everyLine); waiting.clear() }
        val order = extra.sortedWith(compareBy({ it.first }, { -it.second })).toMutableList()
        for (piece in split.stem) {
            if (piece.line in gone) continue
            val n = slotOf.getValue(piece.line)
            while (order.isNotEmpty() && (order[0].first < n || (order[0].first == n && order[0].second > piece.line.y))) { flush(); stem += order.removeAt(0).third }
            waiting += if (piece.line === lines[0] && piece.from < skip) Piece(piece.line, skip, piece.to) else piece
        }
        flush()
        order.forEach { stem += it.third }
        val options = split.options.mapValues { (letter, pieces) -> rich.paragraphs(pieces, paragraphs = false) + optionFigures[letter].orEmpty() }
        return Parts(stem, options, figures, tables)
    }

    private fun table(t: ParsedTable): Block.Table {
        val numeric = t.header.indices.filter { c -> c > 0 && t.rows.all { it[c].isEmpty() || it[c].any(Char::isDigit) && it[c].none(Char::isLetter) } }
        return Block.Table(t.header.map(::tidy), t.rows.map { r -> r.map(::tidy) }, numeric)
    }
    private fun tidy(s: String) = s.map { c -> if (c == SOFT) "" else String(Character.toChars(plain(c.code))) }.joinToString("")
}
