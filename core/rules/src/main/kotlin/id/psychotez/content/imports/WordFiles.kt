package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Label
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import kotlin.math.abs
import kotlin.math.roundToInt

/** What stands on a page from top to bottom: a line of text or a picture. */
private sealed interface Element { val page: Int; val y: Float }
private class Text(val line: TextLine) : Element { override val page get() = line.page; override val y get() = line.y; val x0 get() = line.x0; val text = line.text.trim() }
private class Shown(override val page: Int, val image: PdfImage) : Element { override val y get() = (image.y0 + image.y1) / 2 }

/** Mock tests that people typed in Word, with yellow or red marks on the answers and pictures cut from a screen. */
abstract class WordBank : BankReader {
    override val version = 1
    override val passes = 1

    /** Everything from one question number to the next. */
    protected class Entry(val number: Int, val section: String) { internal val parts = ArrayList<Any>() }
    private val Entry.elements get() = parts.filterIsInstance<Element>()

    protected class Cut(val label: Char, val lines: List<TextLine>)
    protected class Split(val stem: List<Any>, val options: List<Cut>, val explanation: List<TextLine>, val after: List<Any>)

    private val pages = HashMap<Int, PdfPage>()
    protected lateinit var file: PageSource; private set
    protected val hyphens = Hyphens()
    protected fun open(file: PageSource) { this.file = file; pages.clear() }
    protected fun page(number: Int) = pages.getOrPut(number) { checkNotNull(file.page(number)) }

    /** Lines and pictures of a page in reading order. These files have one column. */
    private fun read(number: Int, minY: Float, maxY: Float): List<Element> {
        val page = page(number)
        val lines = buildLines(PdfPage(page.number, page.width, page.chars, emptyList(), page.height), minY, maxY, 1).sortedByDescending { it.y }
        lines.forEach(hyphens::learn)
        val images = page.images.filter { it.y1 > minY && it.y0 < maxY && it.x1 - it.x0 > SMALLEST && it.y1 - it.y0 > SMALLEST && !isWatermark(it) }
        return (withFractions(lines).map(::Text) + images.map { Shown(number, it) }).sortedWith(compareByDescending { it.y })
    }
    protected open fun isWatermark(image: PdfImage) = false

    /** "60" over "125" comes as two lines. Writes it as 60/125. */
    private fun withFractions(lines: List<TextLine>): List<TextLine> {
        val out = ArrayList<TextLine>()
        for (l in lines) {
            val above = out.lastOrNull()
            val number = l.chars.filter { it.visible }
            if (above == null || !number.all { Character.isDigit(it.u) } || above.y - l.y !in 3f..13f || l.x0 <= above.x0 || l.x1 >= above.x1) { out += l; continue }
            val at = above.chars.indexOfLast { it.visible && (it.x0 + it.x1) / 2 in l.x0 - 2..l.x1 + 2 }
            if (at < 0) { out += l; continue }
            val slash = number.first().run { PdfChar('/'.code, x0, y0, x0, y1, x0, above.y, size, font, true, color) }
            val chars = above.chars.take(at + 1) + slash + number + above.chars.drop(at + 1)
            out[out.lastIndex] = TextLine(above.page, above.col, above.y, chars, chars.joinToString("") { String(Character.toChars(it.u)) })
        }
        return out
    }

    /** @param start tells the number of the question that begins with a line, or null; [stop] ends the last one */
    protected fun entries(from: Int, to: Int, minY: Float, maxY: Float, section: (Int) -> String, stop: (TextLine) -> Boolean = { false }, start: (TextLine, Int) -> Int?): List<Entry> {
        val out = ArrayList<Entry>(); var open: Entry? = null; var last = 0
        for (n in from..to.coerceAtMost(file.pageCount)) for (e in read(n, minY, maxY)) {
            if (e is Text) {
                if (stop(e.line)) { open = null; continue }
                val number = start(e.line, last)
                if (number != null) { last = number; open = Entry(number, section(number)); out += open }
            }
            open?.parts?.add(e)
        }
        return out
    }

    private fun TextLine.isRed() = chars.filter { it.visible }.let { own -> own.count { Marks.isRed(it.color) } > own.size / 2 }
    /** Little sums such as "x2 x2 x2" that somebody wrote between the numbers of a row. */
    private fun TextLine.isNote() = '=' !in text && !WORD.containsMatchIn(text)

    /** Red notes stand beside the pictures. One that begins at the height of the next question belongs to that. */
    protected fun Entry.passRedNotes(next: Entry) {
        val head = next.elements.first()
        val late = elements.takeLastWhile { it is Text && it.line.isRed() && it.page == head.page && it.y - head.y < 14 }
        parts.removeAll(late.toSet()); next.parts.addAll(1, late)
    }

    /** Finds the options by their letters, and the explanation after them. [pictured] questions have their options in a picture. */
    protected fun split(entry: Entry, pictured: Boolean = false): Split {
        val all = entry.elements
        val red = all.filterIsInstance<Text>().filter { it.line.isRed() }
        val rest = all.filter { it !in red }
        val texts = rest.filterIsInstance<Text>()
        val run = if (pictured) emptyList() else optionRun(texts)
        val notes = red.map { it.line }.filterNot { it.isNote() }
        val endOfStem = run.firstOrNull() ?: texts.firstOrNull { STARTS_EXPLANATION.containsMatchIn(it.text) }
        val stem = if (endOfStem == null) rest else rest.take(rest.indexOf(endOfStem))
        val options = ArrayList<Cut>()
        var next = if (run.isEmpty()) texts.indexOf(endOfStem).let { if (it < 0) texts.size else it } else texts.indexOf(run.last())
        for ((i, from) in run.withIndex()) {
            val start = texts.indexOf(from)
            if (i < run.lastIndex) { options += Cut('A' + i, texts.subList(start, texts.indexOf(run[i + 1])).map { it.line }); continue }
            var end = start + 1
            while (end < texts.size && texts[end].let { t -> !STARTS_EXPLANATION.containsMatchIn(t.text) && (t.page != texts[end - 1].page || texts[end - 1].y - t.y < from.line.size * LINE_GAP) }) end++
            options += Cut('A' + i, texts.subList(start, end).map { it.line }); next = end
        }
        val later = texts.drop(next)
        return Split(stem, options, notes + later.map { it.line }, rest.dropWhile { it !== later.firstOrNull() })
    }

    /** The first four lines (or three) in a row that begin with A, B, C and D. */
    private fun optionRun(texts: List<Text>): List<Text> {
        fun find(from: Int, letter: Char): Int = (from until texts.size).firstOrNull { i -> LABEL.find(texts[i].text)?.groupValues?.get(1)?.uppercase() == letter.toString() } ?: -1
        var a = find(0, 'A')
        while (a >= 0) {
            val run = arrayListOf(a)
            for (letter in 'B'..'D') { val n = find(run.last() + 1, letter); if (n < 0 || n - run.last() > FAR) break; run += n }
            if (run.size >= 3) return run.map { texts[it] }
            a = find(a + 1, 'A')
        }
        return emptyList()
    }

    /** The option that a yellow stripe covers most, if there is one. */
    protected fun marked(options: List<Cut>): Char? = options.map { cut ->
        cut.label to cut.lines.sumOf { l ->
            page(l.page).paths.filter { p -> p.fill == Marks.YELLOW && minOf(p.y1, l.y + l.size * 0.75f) - maxOf(p.y0, l.y - l.size * 0.2f) > l.size * 0.45f }.sumOf { p -> (minOf(p.x1, l.x1) - maxOf(p.x0, l.x0)).coerceAtLeast(0f).toDouble() }
        }
    }.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first

    protected class Built(val blocks: List<Block>, val figures: Map<String, StoredFigure>, val missing: Boolean)

    /** Paragraphs, tables and pictures in the order of the page. [skip] letters at the start belong to the number. */
    protected fun build(parts: List<Any>, rich: RichReader, skip: Int): Built {
        val blocks = ArrayList<Block>(); val figures = LinkedHashMap<String, StoredFigure>(); val waiting = ArrayList<Piece>(); var missing = false
        val elements = parts.filterIsInstance<Element>()
        val first = elements.firstOrNull { it is Text }
        fun flush() { if (waiting.isNotEmpty()) blocks += rich.paragraphs(waiting).map(::tidy); waiting.clear() }
        val lines = elements.filterIsInstance<Text>().map { it.line }
        val tables = lines.map { it.page }.distinct().flatMap { n -> findLinedTables(lines.filter { it.page == n }, joined(page(n).paths)) }
        val done = HashSet<LinedTable>()
        for (e in elements) when (e) {
            is Text -> {
                val table = tables.find { e.line in it.lines }
                if (table != null) { if (done.add(table)) { flush(); blocks += Block.Table(table.rows.first(), table.rows.drop(1)) } }
                else waiting += if (e === first) Piece(e.line, skip.coerceAtMost(e.line.chars.size)) else Piece(e.line)
            }
            is Shown -> {
                flush()
                val figure = file.picture(page(e.page), e.image.run { Area(x0, y0, x1, y1) })
                if (figure == null) missing = true else { figures[figure.sha256] = figure; blocks += Block.Figure(figure.sha256, "") }
            }
        }
        flush()
        return Built(blocks, figures, missing)
    }

    /** Word draws every side of a table cell on its own. Joins what lies on one line. */
    private fun joined(paths: List<PdfPath>): List<PdfPath> {
        val (flat, other) = paths.partition { it.isRule }
        val out = ArrayList<PdfPath>()
        for (p in flat.sortedWith(compareBy({ -(it.y0 * 2).roundToInt() }, { it.x0 }))) {
            val last = out.lastOrNull()
            if (last != null && abs(last.y0 - p.y0) < 0.6f && p.x0 <= last.x1 + 0.6f) out[out.lastIndex] = PdfPath(last.x0, last.y0, maxOf(last.x1, p.x1), last.y1, last.fill) else out += p
        }
        return out + other.filter { it.x1 - it.x0 <= 1.2f }
    }

    /** Long rows of dots or dashes stand for a missing word. */
    protected fun tidy(text: Block.Text) = Block.Text(text.runs.map { it.copy(t = GAP.replace(it.t.replace("\\", ""), " ____ ").replace(SPACES, " ")) }.filter { it.t.isNotEmpty() })

    protected fun optionText(cut: Cut, rich: RichReader): List<Block> {
        val head = cut.lines[0]; val from = head.text.length - head.text.trimStart().length
        val label = LABEL.find(head.text.trim())!!.groups[2]!!.range.first
        return rich.paragraphs(cut.lines.mapIndexed { i, l -> if (i == 0) Piece(l, from + label) else Piece(l) }, paragraphs = false, skipBold = true).map(::tidy)
    }

    /** Text of an explanation without its heading, and the letter that it calls right. */
    protected fun explanation(lines: List<TextLine>, rich: RichReader): Pair<List<Block>, Char?> {
        // A plan of rooms drawn with boxes cannot be read as text.
        if (lines.any { it.x0 > 300 && !it.isRed() }) return emptyList<Block>() to null
        // Every step of a calculation keeps its own line.
        val steps = ArrayList<ArrayList<Piece>>()
        for ((i, l) in lines.withIndex()) if (i == 0 || ('=' in l.text && '=' in lines[i - 1].text)) steps += arrayListOf(Piece(l)) else steps.last() += Piece(l)
        val text = steps.flatMap { rich.paragraphs(it, skipBold = true) }.map(::tidy).toMutableList()
        while (text.isNotEmpty() && HEADING.matches(text[0].plain)) text.removeAt(0)
        val first = text.firstOrNull()?.plain ?: return emptyList<Block>() to null
        val right = RIGHT.find(first)?.groupValues?.get(1)?.single()
        if (text.size > 1 && first.startsWith("Jawaban yang")) text.removeAt(0)
        val at = OPENING.find(text[0].plain)?.value?.length ?: 0
        if (at > 0) text[0].drop(at).let { if (it.runs.isEmpty()) text.removeAt(0) else text[0] = it }
        return text.toList() to right
    }

    protected companion object {
        const val SMALLEST = 30f
        /** Lines of one option stand less than this many letter sizes apart. */
        const val LINE_GAP = 1.8f
        const val FAR = 4
        val WORD = Regex("\\p{L}{3}")
        val SPACES = Regex(" {2,}")
        val LABEL = Regex("^([A-Da-d])(?:[.,]\\s*|\\s+)(\\S)")
        val STARTS_EXPLANATION = Regex("^(PEMBAHASAN|Pembahasan|Penjelas|Jawaban yang (tepat|benar)|\\\\?The (correct|right|false) (answer|statement) is|The sentence \")")
        val HEADING = Regex("^(PEMBAHASAN|Pembahasan|Penjelasan) ?:?$")
        val RIGHT = Regex("^(?:Jawaban yang (?:tepat|benar)(?: adalah)?|The (?:correct|right) answer is) ?:? ?([A-D])\\b")
        val OPENING = Regex("^(?:\\d{1,2}\\. |Jawaban yang tepat.{0,120}?Penjelas\\S*:?|(?:Pembahasan|Penjelas\\S*) ?[:•]?)\\s*")
        val GAP = Regex("[.…\\u2014-]*(?:\\.{4,}|-{3,}|…[.…]+|…(?= ?\\S))[.…\\u2014-]*")
    }
}

/** A recruitment test in nine parts, each on its own pages. The statements of one part also exist [alone] in a file. */
class RecruitmentBank(private val alone: Boolean = false) : WordBank() {
    override val partial get() = alone
    override val profileId = "word-highlight"
    override val bankId = "tal"
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 2..5)
    override fun isWatermark(image: PdfImage) = image.x1 - image.x0 > 400 && image.y1 - image.y0 > 400

    /** @property shared the first and the last question that go with the text before the first one */
    private class Part(val code: String, val pages: IntRange, val lang: String, val shared: List<IntRange> = emptyList(), val count: Int)

    override fun sections(file: PageSource) = sequence {
        open(file)
        if (alone) { yield(statements("TPT", 1..file.pageCount, FULL)); return@sequence }
        requireEnough(file.pageCount, PAGES)
        for (part in PARTS) yield(questions(part))
        yield(statements("GCT", 101..104, 76)); yield(statements("TPT", 105..109, FULL))
    }

    private fun questions(part: Part): SectionDrafts {
        var set = if (part.code == "VOCAB") "a" else ""
        val names = HashMap<Entry, String>()
        val entries = entries(part.pages.first, part.pages.last, 0f, TOP, { part.code }) { l, last ->
            val n = if (l.x0 < NUMBER_EDGE) NUMBER.find(l.text.trim())?.groupValues?.get(1)?.toInt() else null
            when {
                n == last + 1 || (last == 0 && n == FIRST_WORD && part.code == "VOCAB") -> n
                n == 1 && set == "a" && last == LAST_WORD -> { set = "b"; n }
                else -> null
            }
        }
        set = if (part.code == "VOCAB") "a" else ""; var before = 0
        for (e in entries) { if (e.number < before) set = "b"; before = e.number; names[e] = "${part.code}.$set${e.number.toString().padStart(2, '0')}" }
        requireEnough(entries.size, part.count)
        if (part.code == "CAT3") for ((entry, next) in entries.zipWithNext()) entry.passRedNotes(next)
        val splits = entries.map { split(it, pictured = part.code == "CAT3") }
        val rich = RichReader(hyphens, splits.flatMap { s -> s.lines() }, indented = true)
        val stimuli = LinkedHashMap<Int, StimulusDraft>()
        for (range in part.shared.distinctBy { it.first }) {
            val passage = passage(if (range.first == 1) emptyList() else splits[range.first - 2].after) ?: continue
            val built = build(passage, rich, 0)
            stimuli[range.first] = StimulusDraft("${part.code}.P${range.first}", part.lang, built.blocks, (passage[0] as Element).page, built.figures)
        }
        val items = entries.mapIndexed { i, entry -> val split = splits[i]
            val name = names.getValue(entry)
            val shared = part.shared.find { entry.number in it }?.let { stimuli[part.shared.first { r -> r.contains(entry.number) }.let { r -> SAME_TEXT[part.code to r.first] ?: r.first }] }
            val follows = (entries.getOrNull(i + 1)?.number)?.let { n -> part.shared.any { it.first == n } } == true
            val own = if (follows) split.explanation - passage(split.after).orEmpty().filterIsInstance<Text>().map { it.line }.toSet() else split.explanation
            if (part.code == "CAT3") pictured(name, entry, split, own, rich) else draft(part, name, split, own, rich, shared)
        }
        return SectionDrafts(part.code, items, stimuli.values.toList())
    }

    private fun Split.lines() = stem.filterIsInstance<Text>().map { it.line } + options.flatMap { it.lines } + explanation

    /** A text for several questions begins after a wide gap, or with an indented line. */
    private fun passage(after: List<Any>): List<Any>? {
        val elements = after.filterIsInstance<Element>()
        val at = elements.indices.firstOrNull { i ->
            val e = elements[i]; val before = elements.getOrNull(i - 1)
            e is Text && !STARTS_EXPLANATION.containsMatchIn(e.text) && ((e.x0 > INDENT && e.line.x1 > WIDE) || (before != null && before.page == e.page && before.y - e.y > PASSAGE_GAP))
        } ?: return null
        return elements.drop(at)
    }

    private fun draft(part: Part, name: String, split: Split, own: List<TextLine>, rich: RichReader, shared: StimulusDraft?): Draft {
        val head = split.stem.filterIsInstance<Text>().first().line
        val skip = head.text.length - head.text.trimStart().length + NUMBER.find(head.text.trim())!!.value.length
        val built = build(split.stem, rich, skip)
        var stem = built.blocks; val options = split.options
        var texts = options.map { it.label to optionText(it, rich) }
        // One question has its first option at the end of its last line.
        val inline = stem.lastOrNull() as? Block.Text
        if (texts.isNotEmpty() && inline != null && STRAY.containsMatchIn(inline.plain)) stem = stem.dropLast(1) + inline.runs.let { r -> Block.Text(r.dropLast(1) + r.last().copy(t = STRAY.replace(r.last().t, ""))) }
        val (text, right) = explanation(own, rich)
        val marked = marked(options)
        val key = right ?: marked
        if (texts.isEmpty() && inline != null) {
            val found = inlineOptions(split, rich)
            if (found != null) { stem = stem.filter { it !is Block.Text } + found.first; texts = found.second }
        }
        val retired = if (part.code == "LISTEN") "NO_AUDIO" else if (name in NO_TEXT) "PASSAGE_MISSING" else null
        return Draft(
            ItemDraft(
                printedId = name, sectionCode = part.code, lang = part.lang, body = ItemBody(stem = stem, response = Response.Choice(texts.map { (l, b) -> Option(l.toString(), b) })),
                key = key?.let { AnswerKey.Choice(listOf(it.toString())) }, keyOrigin = if (key == null) null else if (right != null) "PRINTED" else "HIGHLIGHT",
                explanation = text, stimulusId = shared?.id, stimulusOrdinal = if (shared == null) null else name.takeLast(2).toInt(), page = head.page,
            ),
            built.figures, if (built.missing) setOf(IssueCode.FIGURE_MISSING) else emptySet(), retired = retired,
        )
    }

    /** "… because it— A. is" and "built still" below, then B, C and D on lines of their own. */
    private fun inlineOptions(split: Split, rich: RichReader): Pair<Block.Text, List<Pair<Char, List<Block>>>>? {
        val lines = split.stem.filterIsInstance<Text>().map { it.line }
        val pieces = ArrayList<Pair<Char, MutableList<Piece>>>(); val before = ArrayList<Piece>()
        for (l in lines) {
            val label = 'A' + pieces.size; val at = Regex("(?:^|\\s)($label)[.,]\\s").find(l.text)?.groups?.get(1)?.range?.first
            if (at != null) { val head = Piece(l, 0, at); if (pieces.isEmpty()) before += head else if (head.chars.any { it.visible }) pieces.last().second += head; pieces += label to arrayListOf(Piece(l, at + 2)) }
            else if (pieces.isEmpty()) before += Piece(l) else pieces.last().second += Piece(l)
        }
        if (pieces.size < 3) return null
        val skip = NUMBER.find(lines[0].text)!!.value.length
        return rich.paragraphs(before.mapIndexed { i, p -> if (i == 0) Piece(p.line, skip, p.to) else p }, paragraphs = false).map(::tidy).single() to pieces.map { (l, p) -> l to rich.paragraphs(p, paragraphs = false).map(::tidy) }
    }

    /** A question in pictures: the row to go on with, then the four choices side by side or in two rows. */
    private fun pictured(name: String, entry: Entry, split: Split, own: List<TextLine>, rich: RichReader): Draft {
        val shown = split.stem.filterIsInstance<Shown>()
        val first = shown.maxByOrNull { it.image.y1 }
        val letters = split.stem.filterIsInstance<Text>().map { it.line }.find { LETTERS.matches(it.text.trim()) }
        val below = shown.filter { it !== first && it.image.x1 - it.image.x0 > CHOICE_WIDTH }
        // Without a line of letters there is one picture with all four choices. A second one shows a written explanation.
        val choices = if (letters != null) below else listOfNotNull(below.minByOrNull { it.image.x0 })
        val figures = LinkedHashMap<String, StoredFigure>(); val blocks = ArrayList<Block>()
        fun cut(images: List<Shown>, to: MutableList<Block> = blocks) {
            if (images.isEmpty()) return
            val area = Area(images.minOf { it.image.x0 }, images.minOf { it.image.y0 }, images.maxOf { it.image.x1 }, images.maxOf { it.image.y1 })
            file.picture(page(images[0].page), area)?.let { figures[it.sha256] = it; to += Block.Figure(it.sha256, "") }
        }
        cut(listOfNotNull(first)); cut(choices)
        val marked = if (letters != null) page(letters.page).paths.find { it.fill == Marks.YELLOW && it.y0 < letters.y + 6 && it.y1 > letters.y + 2 }?.let { p -> letters.chars.filter { it.visible }.minBy { abs((it.x0 + it.x1) - (p.x0 + p.x1)) }.u.toChar() }
        else choices.singleOrNull()?.let { ticked(it) }
        val text = own.filter { l -> l.chars.count { it.visible } > 4 && !TASK.containsMatchIn(l.text) }
        val explained = explanation(text, rich).first.toMutableList()
        cut(below - choices.toSet(), explained)
        return Draft(
            ItemDraft(
                printedId = name, sectionCode = entry.section, lang = "id",
                body = ItemBody(stem = listOf(textBlock(PICTURE_TASK)) + blocks, response = Response.Choice(('A'..'D').map { Option(it.toString(), listOf(textBlock(it.toString()))) })),
                key = marked?.let { AnswerKey.Choice(listOf(it.toString())) }, keyOrigin = marked?.let { "HIGHLIGHT" }, explanation = explained, page = entry.parts.first().let { (it as Element).page },
            ),
            figures, if (blocks.size < 2) setOf(IssueCode.FIGURE_MISSING) else emptySet(),
        )
    }

    /** The four choices stand in two rows. The tick lies on the corner of one of them. */
    private fun ticked(shown: Shown): Char? {
        val image = shown.image
        val tick = Marks.ticks(page(shown.page)).filter { it.y1 > image.y0 - 10 && it.y0 < image.y1 + 10 && it.x1 > image.x0 - 25 && it.x0 < image.x1 + 25 }.ifEmpty { return null }
        val x = tick.map { (it.x0 + it.x1) / 2 }.average(); val y = tick.map { (it.y0 + it.y1) / 2 }.average()
        val right = x > image.x0 + (image.x1 - image.x0) * 0.3; val below = y < image.y0 + (image.y1 - image.y0) * 0.52
        return "ABCD"[(if (below) 2 else 0) + (if (right) 1 else 0)]
    }

    private fun statements(code: String, pages: IntRange, count: Int): SectionDrafts {
        val entries = entries(pages.first, pages.last, 0f, TOP, { code }) { l, last -> if (l.x0 < NUMBER_EDGE) NUMBER.find(l.text.trim())?.groupValues?.get(1)?.toInt()?.takeIf { it == last + 1 } else null }
        requireEnough(entries.size, count)
        val lines = entries.map { e -> e.parts.filterIsInstance<Text>().map { it.line } }
        val rich = RichReader(hyphens, lines.flatten())
        return SectionDrafts(code, entries.zip(lines).map { (e, own) ->
            val text = rich.paragraphs(own.mapIndexed { i, l -> if (i == 0) Piece(l, l.text.length - l.text.trimStart().length + NUMBER.find(l.text.trim())!!.value.length) else Piece(l) }, paragraphs = false, skipBold = true)
            Draft(ItemDraft(printedId = "$code.${e.number.toString().padStart(3, '0')}", sectionCode = code, lang = "id", body = ItemBody(stem = text, response = Response.Matrix(listOf(Option("1", emptyList())), (1..STEPS).map { Label(it.toString(), it.toString()) })), page = own[0].page), emptyMap())
        }, hint = listOf(textBlock(SCALE)))
    }

    private companion object {
        const val PAGES = 109
        const val FULL = 104
        /** The running title stands above. */
        const val TOP = 725f
        const val NUMBER_EDGE = 66f
        const val FIRST_WORD = 34
        const val LAST_WORD = 46
        const val INDENT = 85f
        const val WIDE = 420f
        const val PASSAGE_GAP = 38f
        const val CHOICE_WIDTH = 60f
        const val STEPS = 6
        val NUMBER = Regex("^(\\d{1,3})\\.\\s*")
        /** The letter of the first option, printed once more at the end of the question. */
        val STRAY = Regex(" A\\.$")
        val LETTERS = Regex("A\\s+B\\s+C\\s+D")
        /** The words above the outer two of six circles. */
        const val SCALE = "1 = sangat tidak menggambarkan diri saya, 6 = sangat menggambarkan diri saya"
        val TASK = Regex("salah satu gambar|untuk mengisi bagian")
        const val PICTURE_TASK = "Pilih gambar yang paling tepat untuk bagian “?”."
        /** These three ask about a text that the file does not hold. */
        val NO_TEXT = setOf("READ.16", "READ.17", "READ.18")
        /** One text comes back for a second group of questions. */
        val SAME_TEXT = mapOf(("READ" to 28) to 13)
        val PARTS = listOf(
            Part("CAT1", 1..17, "id", listOf(2..3, 4..4, 5..5), 31), Part("CAT2", 18..31, "id", count = 29), Part("CAT3", 32..45, "id", count = 33),
            Part("LISTEN", 56..63, "en", count = 33), Part("STRUCT", 64..72, "en", count = 31), Part("VOCAB", 73..85, "en", count = 44),
            Part("READ", 86..100, "en", listOf(2..6, 7..9, 10..12, 13..15, 19..21, 22..24, 25..27, 28..30), 30),
        )
    }
}

/** Three sets of 15 questions. Whoever typed them marked their own answers in yellow. */
class CognitiveBank : WordBank() {
    override val profileId = "word-highlight"
    override val bankId = "cog"
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 4..4)

    override fun sections(file: PageSource) = sequence {
        open(file)
        var set = 0
        val entries = entries(1, TEXT_PAGES, 0f, page(1).height, { set.toString() }, stop = { STOP.matches(it.text.trim()) }) { l, _ ->
            HEAD.find(l.text.trim())?.groupValues?.get(1)?.toInt()?.also { if (it == 1) set++ }
        }
        requireEnough(entries.size, 2 * SIZE)
        val splits = entries.map { split(it) }
        val rich = RichReader(hyphens, splits.flatMap { s -> s.stem.filterIsInstance<Text>().map { it.line } + s.options.flatMap { it.lines } + s.explanation })
        for ((code, own) in entries.indices.groupBy { entries[it].section }) yield(SectionDrafts(code, own.map { i ->
            val split = splits[i]; val built = build(split.stem.drop(1), rich, 0); val marked = marked(split.options); val (text, _) = explanation(split.explanation, rich)
            Draft(
                ItemDraft(
                    printedId = "$code.${entries[i].number.toString().padStart(2, '0')}", sectionCode = code, lang = "id",
                    body = ItemBody(stem = built.blocks, response = Response.Choice(split.options.map { Option(it.label.toString(), optionText(it, rich)) })),
                    key = marked?.let { AnswerKey.Choice(listOf(it.toString())) }, keyOrigin = marked?.let { "HIGHLIGHT" }, explanation = text, page = (split.stem[0] as Element).page,
                ),
                built.figures, if (built.missing) setOf(IssueCode.FIGURE_MISSING) else emptySet(),
            )
        }))
        val pictures = (TEXT_PAGES + 1..file.pageCount).flatMap { n -> page(n).images.sortedByDescending { it.y1 }.map { n to it } }
        requireEnough(pictures.size, SIZE)
        yield(SectionDrafts(PICTURES, pictures.mapIndexed { i, (n, image) ->
            val figure = file.picture(page(n), image.run { Area(x0, y0, x1, y1) })
            Draft(
                ItemDraft(
                    printedId = "$PICTURES.${(i + 1).toString().padStart(2, '0')}", sectionCode = PICTURES, lang = "id",
                    body = ItemBody(stem = listOfNotNull(figure?.let { Block.Figure(it.sha256, "") }), response = Response.Choice(('A'..'D').map { Option(it.toString(), listOf(textBlock(it.toString()))) })), page = n,
                ),
                listOfNotNull(figure).associateBy { it.sha256 }, if (figure == null) setOf(IssueCode.FIGURE_MISSING) else emptySet(),
            )
        }))
    }

    private companion object {
        const val SIZE = 15
        const val TEXT_PAGES = 15
        const val PICTURES = "3"
        val HEAD = Regex("^[Ss]oal (\\d+) dari 15$")
        val STOP = Regex("^(Cognitive Abilities Test|CONTOH SOAL)$")
    }
}
