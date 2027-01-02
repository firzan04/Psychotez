package id.psychotez.content.imports

import id.psychotez.content.model.Block
import id.psychotez.content.model.Run
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

const val BOLD = 1
const val ITALIC = 2
const val SUPERSCRIPT = 4
const val SUBSCRIPT = 8
const val MONOSPACE = 16
const val BLANK = 32
private const val INDENT = 12f

/** The fonts of the books name a circle with a mark that needs a letter before it. A phone shows nothing for it. */
internal fun plain(u: Int): Int = when (u) {
    0x20DD -> 0x25CB; 0x02C6 -> '^'.code; 0x00A0 -> ' '.code
    in 0x1D400..0x1D7FF -> Normalizer.normalize(String(Character.toChars(u)), Normalizer.Form.NFKC).codePointAt(0)   // the letters of Word's formulas
    else -> u
}

private val PdfChar.isMono get() = "Mono" in font || "TT" in font.takeLastWhile { it != '+' }.take(6)

/**
 * Turns lines of a page into paragraphs with bold, italic, raised and lowered text, and repairs words that were cut at a line end.
 *
 * @param indented paragraphs of this file begin with an indented line
 */
class RichReader(private val hyphens: Hyphens, lines: List<TextLine>, private val indented: Boolean = false) {
    private val left = HashMap<Long, Float>()
    private val width = HashMap<Pair<Int, Int>, Float>()
    init {
        // A wide table may stand out over both edges of a column and says nothing about the text.
        fun common(edge: (TextLine) -> Float) = lines.groupBy { it.col }.mapValues { (_, own) ->
            val widest = own.maxOf { it.x1 - it.x0 }
            own.filter { it.x1 - it.x0 > widest * 0.7f }.groupingBy { edge(it).roundToInt() }.eachCount().maxBy { it.value }.key
        }
        val starts = common { it.from }; val ends = common { it.x1 }
        val text = lines.filterNot { it.from < starts.getValue(it.col) - 5 && it.x1 > ends.getValue(it.col) + 5 }
        for (l in text) left.merge(l.page * 4L + l.col, l.from, ::minOf)
        for (l in text) width.merge(shape(l), l.x1 - left(l), ::maxOf)
    }
    private fun left(l: TextLine) = left[l.page * 4L + l.col] ?: l.from
    /** Lines of one size with one indent belong to the same kind of block and are filled to the same edge. */
    private fun shape(l: TextLine) = (l.size * 2).roundToInt() to ((l.from - left(l)) / 8).toInt()

    private class Styled { val text = StringBuilder(); val style = ArrayList<Int>()
        fun add(t: String, s: Int) { text.append(t); repeat(t.length) { style += s } } }

    private fun style(piece: Piece, skipBold: Boolean): Styled {
        val out = Styled(); val visible = piece.line.chars.filter { it.visible }
        val size = visible.maxOf { it.size }
        val base = visible.filter { it.size > size * 0.8f }.map { it.oy }.sorted().let { it[it.size / 2] }
        val blanks = piece.line.blanks; var next = 0
        for ((i, c) in piece.line.chars.withIndex()) {
            while (next < blanks.size && blanks[next].before(c)) { if (i >= piece.from) out.add(" ____ ", BLANK); next++ }
            if (i < piece.from || i >= piece.to) continue
            var s = 0
            if (c.visible) {
                if (c.bold && !skipBold) s = s or BOLD
                // Formulas take their commas and strokes from the font of the slanted letters.
                if ("TI" in c.font || "Italic" in c.font || "Oblique" in c.font || ("MI" in c.font.takeLastWhile { it != '+' }.take(4) && Character.isLetter(c.u))) s = s or ITALIC
                if (c.isMono) s = s or MONOSPACE
                if (c.size <= size * 0.8f && c.oy >= base + 1.5f) s = s or SUPERSCRIPT
                if (c.size <= size * 0.8f && c.oy <= base - 1f) s = s or SUBSCRIPT
            }
            out.add(String(Character.toChars(plain(c.u))), s)
        }
        if (piece.to == piece.line.chars.size) repeat(blanks.size - next) { out.add(" ____ ", BLANK) }
        return out
    }

    /** Rows of letters or digits to search in. They stay rows. */
    private val TextLine.isMono get() = chars.all { !it.visible || it.isMono }

    private val TextLine.isBold get() = chars.all { !it.visible || it.bold }

    /** The next word would still have fitted on the line, so the author ended the line on purpose. */
    private fun endsOnPurpose(before: Piece, next: TextLine): Boolean {
        val previous = before.line
        if (previous.chars.last { it.u > 32 || it.u == SOFT.code }.u == SOFT.code) return false
        // After "12. " the text goes on below its first word or below the number.
        val start = before.chars.firstOrNull { it.visible }?.x0 ?: previous.from
        if (indented && previous.isBold && !next.isBold) return true
        val back = indented && next.from < previous.from - INDENT
        // A line can begin with a blank.
        val blank = next.blanks.firstOrNull()?.takeIf { it.x0 == next.from }
        if ((!back && minOf(abs(next.from - previous.from), abs(next.from - start)) > INDENT) || (previous.isMono && next.isMono)) return true
        val word = next.chars.dropWhile { !it.visible }.takeWhile { it.visible }
        val last = previous.chars.last { it.visible }
        val wide = if (blank != null) blank.x1 - blank.x0 else word.maxOf { it.x1 } - word.minOf { it.x0 }
        return maxOf(last.x1, previous.blanks.lastOrNull { !it.before(last) }?.x1 ?: 0f) + 4 + wide < left(previous) + (width[shape(previous)] ?: Float.MAX_VALUE) - 1
    }

    /** @param paragraphs false joins everything into one paragraph, as in an answer option */
    fun paragraphs(pieces: List<Piece>, paragraphs: Boolean = true, everyLine: Boolean = false, skipBold: Boolean = false): List<Block.Text> {
        val done = ArrayList<Styled>()
        var previous: Piece? = null
        for (piece in pieces) {
            if (piece.chars.none { it.visible } && piece.line.blanks.isEmpty()) continue
            val next = style(piece, skipBold)
            val now = done.lastOrNull()
            val before = previous
            previous = piece
            if (now == null || before == null || (paragraphs && (everyLine || endsOnPurpose(before, piece.line)))) { done += next; continue }
            while (now.text.isNotEmpty() && now.text.last().isWhitespace()) { now.text.setLength(now.text.length - 1); now.style.removeAt(now.style.size - 1) }
            if (now.text.isEmpty() || now.text.last() != SOFT) now.add(" ", 0)
            for (i in next.text.indices) if (now.text.last() != SOFT || !next.text[i].isWhitespace()) now.add(next.text[i].toString(), next.style[i])
        }
        return done.mapNotNull { runs(it) }
    }

    private fun runs(styled: Styled): Block.Text? {
        val out = ArrayList<Run>(); val sb = StringBuilder(); var style = 0; var space = true
        // A space at the end of a marked word stands outside the mark, so that no background or underline runs on.
        fun flush() {
            val spaced = style != 0 && sb.endsWith(" ")
            if (spaced) sb.setLength(sb.length - 1)
            if (sb.isNotEmpty()) out += Run(sb.toString(), style)
            sb.clear()
            if (spaced) sb.append(' ')
        }
        for ((i, c) in styled.text.withIndex()) {
            if (c == SOFT) {
                val a = styled.text.substring(0, i).takeLastWhile { it.isLetter() || it == '-' }.lowercase()
                val b = styled.text.substring(i + 1).takeWhile { it.isLetter() || it == '-' }.lowercase()
                if (a.isEmpty() || b.isEmpty() || hyphens.needsHyphen(a, b)) { sb.append('-'); space = false }
                continue
            }
            if (c.isWhitespace()) { if (!space) sb.append(' '); space = true; continue }
            val s = styled.style[i]
            if (s != style) {
                flush()
                if (s != 0 && sb.isNotEmpty()) { out += Run(" "); sb.clear() }
                style = s
            }
            sb.append(c); space = false
        }
        flush()
        if (out.isEmpty()) return null
        out[out.size - 1] = out.last().let { it.copy(t = it.t.trimEnd()) }
        return Block.Text(out.filter { it.t.isNotEmpty() }).takeIf { it.runs.isNotEmpty() }
    }
}

val Block.Text.plain get() = runs.joinToString("") { it.t }

/** The words of a question, for searching and for comparing. */
fun List<Block>.plainText(): String = joinToString("\n") { block ->
    when (block) {
        is Block.Text -> block.plain
        is Block.Table -> (listOf(block.header) + block.rows).filter { it.isNotEmpty() }.joinToString("\n") { it.joinToString(" ") }
        is Block.Hold -> block.blocks.plainText()
        is Block.Tabs -> block.pages.joinToString("\n") { it.title + "\n" + it.blocks.plainText() }
        is Block.Speech -> block.lines.joinToString("\n") { it.text }
        is Block.Code -> block.text
        is Block.Figure, is Block.Drawn -> ""
    }
}.trim()

fun textBlock(text: String) = Block.Text(listOf(Run(text)))

/** Cuts [count] letters off the start. */
fun Block.Text.drop(count: Int): Block.Text {
    var left = count
    return Block.Text(runs.mapNotNull { run -> if (left >= run.t.length) { left -= run.t.length; null } else run.copy(t = run.t.substring(left)).also { left = 0 } })
        .let { t -> if (t.runs.isEmpty()) t else Block.Text(listOf(t.runs[0].copy(t = t.runs[0].t.trimStart())) + t.runs.drop(1)) }
}
fun Block.Text.take(count: Int): Block.Text {
    var left = count
    return Block.Text(runs.mapNotNull { run -> if (left <= 0) null else run.copy(t = run.t.take(left)).also { left -= run.t.length } })
        .let { t -> if (t.runs.isEmpty()) t else Block.Text(t.runs.dropLast(1) + t.runs.last().let { it.copy(t = it.t.trimEnd()) }) }
}
