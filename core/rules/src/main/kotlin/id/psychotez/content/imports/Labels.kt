package id.psychotez.content.imports

import id.psychotez.content.model.Block
import id.psychotez.content.model.Run

/** The smaller files write the labels of their options in several ways. Each list runs in the order in which the labels must come. */
object Labels {
    /** "A. " */
    val CAPITAL = ('A'..'E').map { "$it." }
    /** "(i) " */
    val ROMAN = listOf("(i)", "(ii)", "(iii)", "(iv)", "(v)")
}

/** Cuts a question at its labels. A label stands at the start of a line or after a space, and the first one missing ends the search. */
fun splitAt(lines: List<TextLine>, labels: List<String>): Pair<List<Piece>, List<List<Piece>>> {
    val stem = ArrayList<Piece>(); val parts = ArrayList<List<Piece>>(); var cur: MutableList<Piece> = stem
    for (l in lines) {
        val cs = l.chars; var start = 0; var i = 0
        fun end(at: Int) { if (cs.subList(start, at).any { it.visible }) cur += Piece(l, start, at) }
        while (i < cs.size) {
            val label = labels.getOrNull(parts.size)
            val here = label != null && (i == 0 || !cs[i - 1].visible) && i + label.length <= cs.size && label.indices.all { cs[i + it].u == label[it].code } &&
                (i + label.length == cs.size || !cs[i + label.length].visible)
            if (here) { end(i); cur = ArrayList(); parts += cur; i += label!!.length; start = i } else i++
        }
        end(cs.size)
    }
    return stem to parts
}

/** From this distance on, two signs belong to different groups. */
private const val GROUP_GAP = 8f
/** Stands between groups of signs. No rule for texts takes it for an ordinary space. */
const val WIDE_SPACE = '\u2003'

private fun PdfChar.isSign() = visible && !Character.isLetterOrDigit(u) && u.toChar() !in ".,:;()\u201C\u201D"

/** The signs of a line in groups, by their distance on paper. Null when the line holds words. */
fun signGroups(chars: List<PdfChar>): List<String>? {
    val signs = chars.filter { it.visible }
    if (signs.isEmpty() || signs.any { !it.isSign() }) return null
    return groups(signs).map { g -> g.joinToString("") { String(Character.toChars(plain(it.u))) } }
}
private fun groups(signs: List<PdfChar>): List<List<PdfChar>> {
    val out = ArrayList<MutableList<PdfChar>>()
    for (c in signs) { val last = out.lastOrNull()?.last(); if (last != null && c.x0 - last.x1 < GROUP_GAP) out.last() += c else out += arrayListOf(c) }
    return out
}

/** A text in which rows of signs keep their groups. */
fun signText(pieces: List<Piece>): Block.Text {
    val sb = StringBuilder(); var last: PdfChar? = null; var space = false; var line: TextLine? = null
    for (piece in pieces) for (c in piece.chars) {
        if (!c.visible) { space = true; continue }
        val before = last
        if (before != null) {
            if (piece.line !== line) sb.append(' ')
            else if (before.isSign() && c.isSign()) { if (c.x0 - before.x1 >= GROUP_GAP) sb.append(WIDE_SPACE) }
            else if (space) sb.append(' ')
        }
        sb.appendCodePoint(plain(c.u)); last = c; space = false; line = piece.line
    }
    return Block.Text(listOf(Run(sb.toString())))
}
