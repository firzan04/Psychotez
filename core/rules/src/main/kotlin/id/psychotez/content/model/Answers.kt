package id.psychotez.content.model

import id.psychotez.board.Boards
import id.psychotez.content.imports.Equation
import java.math.BigDecimal
import java.text.Normalizer
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** What the user has chosen, typed or placed so far. Every change is saved, so it can be incomplete. */
@Serializable sealed interface Answer {
    @Serializable @SerialName("choice") data class Choice(val ids: List<String> = emptyList()) : Answer
    /** field id -> typed text. Numbers have a dot for the decimals, whatever the keypad shows. */
    @Serializable @SerialName("fields") data class Fields(val values: Map<String, String> = emptyMap()) : Answer
    @Serializable @SerialName("solutions") data class Solutions(val rows: List<Map<String, String>> = listOf(emptyMap())) : Answer
    @Serializable @SerialName("cells") data class Cells(val ids: List<String> = emptyList()) : Answer
    /** [open] is a member that waits for its partner. */
    @Serializable @SerialName("pairs") data class Pairs(val pairs: List<List<String>> = emptyList(), val open: String? = null) : Answer
    @Serializable @SerialName("order") data class Order(val ids: List<String> = emptyList()) : Answer
    /** MATRIX, RATING and LIKERT: row id -> column id */
    @Serializable @SerialName("matrix") data class Matrix(val columnByRow: Map<String, String> = emptyMap()) : Answer
    /** blank number from 0 -> option id */
    @Serializable @SerialName("cloze") data class Cloze(val ids: Map<Int, String> = emptyMap()) : Answer
    /** card id -> column. [piles] is the first rough sorting: -1 not like me, 0 neutral, 1 like me */
    @Serializable @SerialName("board") data class Board(val columns: Map<String, Int> = emptyMap(), val piles: Map<String, Int> = emptyMap()) : Answer
    @Serializable @SerialName("free") data class Free(val text: String = "", val done: Boolean = false) : Answer
    /** What stands on the board of a [Response.Play]. Null as long as nobody has touched it. */
    @Serializable @SerialName("play") data class Play(val state: JsonElement? = null) : Answer
}

fun Response.emptyAnswer(): Answer = when (this) {
    is Response.Choice -> Answer.Choice()
    is Response.Fields -> Answer.Fields()
    is Response.Solutions -> Answer.Solutions()
    is Response.Cells -> Answer.Cells()
    is Response.Pairs -> Answer.Pairs()
    is Response.Order -> Answer.Order()
    is Response.Matrix -> Answer.Matrix()
    is Response.Cloze -> Answer.Cloze()
    is Response.QSort -> Answer.Board()
    is Response.Free -> Answer.Free()
    is Response.Play -> Answer.Play()
}

/** Whether the main button works. */
fun Response.isComplete(answer: Answer): Boolean = when (this) {
    is Response.Choice -> answer is Answer.Choice && answer.ids.size in min..max
    is Response.Fields -> answer is Answer.Fields && fields.all { it.accepts(answer.values[it.id]) }
    is Response.Solutions -> answer is Answer.Solutions && answer.rows.filter { row -> names.all { row[it]?.toIntOrNull() != null } }.toSet().size >= need
    is Response.Cells -> answer is Answer.Cells && if (exactly == null) orNone || answer.ids.isNotEmpty() else answer.ids.size == exactly
    is Response.Pairs -> answer is Answer.Pairs && answer.pairs.size == pairCount
    is Response.Order -> answer is Answer.Order && answer.ids.size == members.size
    is Response.Matrix -> answer is Answer.Matrix && answer.columnByRow.keys.containsAll(rows.map { it.id }) && (!columnsUnique || answer.columnByRow.values.toSet().size == answer.columnByRow.size)
    is Response.Cloze -> answer is Answer.Cloze && answer.ids.size == blanks.size
    is Response.QSort -> answer is Answer.Board && answer.columns.size == cards.size
    is Response.Free -> answer is Answer.Free && answer.done
    is Response.Play -> answer is Answer.Play && answer.state != null && Boards.of(kind).isComplete(task, answer.state)
}

private fun Field.accepts(text: String?): Boolean = when (kind) {
    FieldKind.INTEGER -> text?.trim()?.replace('\u2212', '-')?.toBigIntegerOrNull() != null
    FieldKind.DECIMAL -> numberOf(text) != null
    FieldKind.WORDS -> !text.isNullOrBlank()
    FieldKind.CHOICE -> text in choices
}

/** Nothing has been chosen or typed. An empty answer never costs points. */
fun Answer.isEmpty(): Boolean = when (this) {
    is Answer.Choice -> ids.isEmpty()
    is Answer.Fields -> values.values.all { it.isBlank() }
    is Answer.Solutions -> rows.all { row -> row.values.all { it.isBlank() } }
    is Answer.Cells -> ids.isEmpty()
    is Answer.Pairs -> pairs.isEmpty()
    is Answer.Order -> ids.isEmpty()
    is Answer.Matrix -> columnByRow.isEmpty()
    is Answer.Cloze -> ids.isEmpty()
    is Answer.Board -> columns.isEmpty() && piles.isEmpty()
    is Answer.Free -> text.isBlank() && !done
    is Answer.Play -> state == null
}

/** RATING counts as right from three quarters on, because the key is only an agreement of experts. */
private const val RATING_IS_RIGHT = 0.75

fun isRight(fraction: Double, key: AnswerKey) = if (key is AnswerKey.Ratings) fraction >= RATING_IS_RIGHT else fraction == 1.0

/** @return how much of the answer is right, from 0 to 1. Always computed again from the saved answer. */
fun score(body: ItemBody, key: AnswerKey, answer: Answer): Double {
    fun part(right: Int, all: Int) = if (all == 0) 0.0 else right.toDouble() / all
    if (answer.isEmpty() && !(key is AnswerKey.Cells && key.ids.isEmpty())) return 0.0
    return when (key) {
        is AnswerKey.Choice -> if (answer is Answer.Choice && key.accepts(answer.ids)) 1.0 else 0.0
        is AnswerKey.Fields -> {
            val typed = (answer as? Answer.Fields)?.values.orEmpty(); val fields = (body.response as? Response.Fields)?.fields.orEmpty().associateBy { it.id }
            part(key.values.count { (id, accepted) -> matches(typed[id], accepted, fields[id]?.kind ?: FieldKind.WORDS, key.tolerance) }, key.values.size)
        }
        is AnswerKey.Equations -> {
            val equations = key.equations.mapNotNull(Equation::parse)
            fun valid(values: Map<String, Int>) = values.values.all { it in key.min..key.max } && equations.all { it.holds(values) }
            when (answer) {
                is Answer.Solutions -> {
                    val need = (body.response as? Response.Solutions)?.need ?: 1
                    part(answer.rows.map(::numbers).toSet().count(::valid).coerceAtMost(need), need)
                }
                is Answer.Fields -> {
                    val values = numbers(answer.values)
                    if (valid(values)) 1.0 else key.printed.maxOf { p -> part(p.count { (name, v) -> values[name] == v }, p.size) }.coerceAtMost(NOT_ALL)
                }
                else -> 0.0
            }
        }
        is AnswerKey.Cells -> {
            val taps = (answer as? Answer.Cells)?.ids.orEmpty().toSet(); val hits = taps.count { it in key.ids || it in key.also }; val all = key.ids.toSet().size
            if (key.ids.isEmpty()) (if (taps.isEmpty()) 1.0 else 0.0) else part((hits.coerceAtMost(all) - (taps.size - hits)).coerceAtLeast(0), all)
        }
        is AnswerKey.Pairs -> { val right = key.pairs.map { it.toSet() }.toSet(); part((answer as? Answer.Pairs)?.pairs.orEmpty().map { it.toSet() }.toSet().count { it in right }, right.size) }
        is AnswerKey.Order -> { val ids = (answer as? Answer.Order)?.ids.orEmpty(); (listOf(key.ids) + key.also).maxOf { right -> part(right.withIndex().count { (i, id) -> ids.getOrNull(i) == id }, right.size) } }
        is AnswerKey.Matrix -> { val chosen = (answer as? Answer.Matrix)?.columnByRow.orEmpty(); part(key.columnByRow.count { (row, column) -> chosen[row] == column }, key.columnByRow.size) }
        is AnswerKey.Cloze -> { val ids = (answer as? Answer.Cloze)?.ids.orEmpty(); part(key.ids.withIndex().count { (i, id) -> ids[i] == id }, key.ids.size) }
        is AnswerKey.Ratings -> {
            val chosen = (answer as? Answer.Matrix)?.columnByRow.orEmpty(); val columns = (body.response as? Response.Matrix)?.columns.orEmpty().map { it.id }
            val distance = key.byRow.entries.sumOf { (row, wanted) -> chosen[row]?.let { abs(columns.indexOf(it) + 1 - wanted) }?.coerceAtMost(key.span) ?: key.span }
            1 - part(distance, key.byRow.size * key.span)
        }
        is AnswerKey.Rules -> { val play = body.response as? Response.Play; val state = (answer as? Answer.Play)?.state; if (play == null || state == null) 0.0 else Boards.of(play.kind).score(play.task, state) }
        is AnswerKey.Scales -> 0.0
    }
}

/** A wrong solution whose numbers happen to look right in all fields is still wrong. */
private const val NOT_ALL = 0.99

private fun numbers(row: Map<String, String>): Map<String, Int> = row.mapNotNull { (name, text) -> text.trim().toIntOrNull()?.let { name to it } }.toMap()

private fun matches(typed: String?, accepted: List<String>, kind: FieldKind, tolerance: String): Boolean {
    if (typed.isNullOrBlank()) return false
    if (kind == FieldKind.INTEGER || kind == FieldKind.DECIMAL) {
        val number = numberOf(typed) ?: return false; val room = if (kind == FieldKind.DECIMAL) tolerance.toBigDecimalOrNull() ?: BigDecimal.ZERO else BigDecimal.ZERO
        return accepted.any { a -> numberOf(a)?.let { (it - number).abs() <= room } == true }
    }
    return accepted.any { simple(it) == simple(typed) }
}

/** Reads "1234.5", "1234,5" and "−3". Never groups of thousands, because nobody types them on the keypad of the app. */
fun numberOf(text: String?): BigDecimal? = text?.trim()?.replace('\u2212', '-')?.replace(',', '.')?.toBigDecimalOrNull()

private fun simple(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().trim().replace(Regex("\\s+"), " ")

/** Whether the answer that [other] asks for is right by this key too. */
fun AnswerKey.allows(other: AnswerKey): Boolean = when {
    this is AnswerKey.Choice && other is AnswerKey.Choice -> accepts(other.ids)
    this is AnswerKey.Cells && other is AnswerKey.Cells -> ids.toSet() == other.ids.toSet()
    else -> this == other
}

/** The answer that the user names as the right one. Null for answers that no key can hold, or that are not finished. */
fun Answer.asKey(response: Response): AnswerKey? = if (!response.isComplete(this)) null else when (this) {
    is Answer.Choice -> AnswerKey.Choice(ids)
    is Answer.Fields -> AnswerKey.Fields(values.mapValues { (_, text) -> listOf(text.trim()) })
    is Answer.Cells -> AnswerKey.Cells(ids.sorted())
    is Answer.Pairs -> AnswerKey.Pairs(pairs)
    is Answer.Order -> AnswerKey.Order(ids)
    is Answer.Matrix -> AnswerKey.Matrix(columnByRow)
    is Answer.Cloze -> AnswerKey.Cloze(ids.toSortedMap().values.toList())
    is Answer.Solutions, is Answer.Board, is Answer.Free, is Answer.Play -> null
}

/** The key as an answer, to show it chosen. */
fun AnswerKey.asAnswer(): Answer? = when (this) {
    is AnswerKey.Choice -> Answer.Choice(ids)
    is AnswerKey.Fields -> Answer.Fields(values.mapValues { it.value.first() })
    is AnswerKey.Cells -> Answer.Cells(ids)
    is AnswerKey.Pairs -> Answer.Pairs(pairs)
    is AnswerKey.Order -> Answer.Order(ids)
    is AnswerKey.Matrix -> Answer.Matrix(columnByRow)
    is AnswerKey.Cloze -> Answer.Cloze(ids.withIndex().associate { (i, id) -> i to id })
    is AnswerKey.Equations -> Answer.Solutions(printed.map { p -> p.mapValues { it.value.toString() } })
    is AnswerKey.Ratings, is AnswerKey.Scales, is AnswerKey.Rules -> null
}
