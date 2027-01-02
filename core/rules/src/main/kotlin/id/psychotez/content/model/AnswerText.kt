package id.psychotez.content.model

import id.psychotez.content.imports.plainText

/** A key in one short line, for people. Letters and numbers only, so that it needs no translation. */
fun AnswerKey.short(body: ItemBody): String {
    val r = body.response
    return when (this) {
        is AnswerKey.Choice -> all.joinToString(" / ") { it.joinToString(", ") }
        is AnswerKey.Fields -> { val fields = (r as? Response.Fields)?.fields.orEmpty(); values.entries.joinToString("; ") { (id, v) -> val f = fields.find { it.id == id }; f?.takeIf { fields.size > 1 }?.let { "${it.label.ifBlank { it.id }} = " }.orEmpty() + (f?.shownAs(v.first()) ?: v.first()) } }
        is AnswerKey.Equations -> printed.joinToString("; ") { p -> p.entries.joinToString(", ") { "${it.key} = ${it.value}" } }
        is AnswerKey.Cells -> { val c = r as? Response.Cells; ids.joinToString(", ") { cellName(it, c) } + if (also.isEmpty()) "" else also.joinToString(" / ", " (", ")") { cellName(it, c) } }
        is AnswerKey.Pairs -> { val names = (r as? Response.Pairs)?.members.orEmpty().associate { it.id to it.text }; pairs.joinToString(", ") { p -> p.joinToString("–") { names[it] ?: it } } }
        is AnswerKey.Order -> { val names = (r as? Response.Order)?.members.orEmpty().associate { it.id to it.text }; ids.joinToString(" → ") { names[it] ?: it } }
        is AnswerKey.Matrix -> { val m = r as? Response.Matrix; columnByRow.entries.joinToString("; ") { (row, col) -> "${m?.rows?.find { it.id == row }?.blocks?.plainText() ?: row}: ${m?.columns?.find { it.id == col }?.text ?: col}" } }
        is AnswerKey.Cloze -> ids.withIndex().joinToString("; ") { (i, id) -> "${i + 1}: ${(r as? Response.Cloze)?.blanks?.getOrNull(i)?.find { it.id == id }?.text ?: id}" }
        is AnswerKey.Ratings -> byRow.entries.joinToString(", ") { "${it.key} ${it.value}" }
        is AnswerKey.Rules, is AnswerKey.Scales -> ""
    }
}

/** Tiles are printed with a number or a letter and number. Without either, the place says it: row, then column. */
fun cellName(id: String, cells: Response.Cells?): String {
    val (row, col) = Regex("^r(\\d+)c(\\d+)$").find(id)?.destructured ?: return id
    return cells?.labels?.getOrNull((row.toInt() - 1) * cells.cols + col.toInt() - 1)?.takeIf { it.isNotBlank() } ?: "$row/$col"
}

/** Only letters, numbers and what was typed, without one word of the question. For files that leave the app. */
fun AnswerKey.bare(): String = if (this is AnswerKey.Fields && values.values.any { v -> v.first().any(Char::isLetter) && v.first().length > 2 }) "" else short(ItemBody(stem = emptyList(), response = Response.Free(0)))
/** An answer in the same form. A text or a drawing has none. */
fun Answer.bare(): String = when (this) {
    is Answer.Choice -> ids.joinToString(", ")
    is Answer.Fields -> values.values.filter { it.isNotBlank() }.joinToString("; ")
    is Answer.Solutions -> rows.filter { r -> r.values.any { it.isNotBlank() } }.joinToString("; ") { r -> r.entries.joinToString(", ") { "${it.key} = ${it.value}" } }
    is Answer.Cells -> ids.joinToString(", ") { cellName(it, null) }
    is Answer.Pairs -> pairs.joinToString(", ") { it.joinToString("–") }
    is Answer.Order -> ids.joinToString(" → ")
    is Answer.Matrix -> columnByRow.entries.joinToString("; ") { "${it.key}: ${it.value}" }
    is Answer.Cloze -> ids.entries.sortedBy { it.key }.joinToString("; ") { "${it.key + 1}: ${it.value}" }
    is Answer.Board -> columns.entries.joinToString(", ") { "${it.key} ${it.value}" }
    is Answer.Free, is Answer.Play -> ""
}
