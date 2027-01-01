package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.FigureView
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Label
import id.psychotez.content.model.Response
import kotlin.math.roundToInt

// ---- cells of a grid ----

@Composable
internal fun CellsArea(r: Response.Cells, answer: Answer.Cells, open: Boolean, key: AnswerKey.Cells?, onAnswer: (Answer) -> Unit) {
    // With tiles that nobody can tell apart, an answer can be right without all the cells that the key names first.
    val counted = key != null && answer.ids.size == key.ids.size && answer.ids.all { it in key.ids || it in key.also }
    var tooMany by remember(r) { mutableStateOf(false) }
    val count = r.exactly?.let { tr(R.string.choose_exactly, answer.ids.size, it) } ?: trCount(R.plurals.cells_marked, answer.ids.size)
    if (tooMany) StatusLine(R.drawable.ic_warning, count, App.colors.warn) else Muted(count)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp; // Cells with words or codes are wide and low. Cells with a number or a picture are square.
        val wide = r.assets.isEmpty() && r.labels.any { it.length > 4 }; val room = (maxWidth - gap * (r.cols - 1)) / r.cols; val side = if (wide) room else min(room, 84.dp)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 1..r.rows) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (col in 1..r.cols) {
                    val at = (row - 1) * r.cols + col - 1; val id = "r${row}c$col"; val label = r.labels.getOrNull(at).orEmpty(); val asset = r.assets.getOrNull(at)
                    val chosen = id in answer.ids; val mark = Mark.of(chosen, key?.let { if (chosen) id in it.ids || id in it.also else id in it.ids && !counted }); val word = mark.word?.let { tr(it).toString() }
                    val name = label.ifBlank { tr(R.string.cell_place, row, col).toString() }; val shape = RoundedCornerShape(8.dp)
                    Box(Modifier.size(side, if (wide) 52.dp else side)) { Box(
                        Modifier.fillMaxSize().clip(shape).background(if (mark == Mark.CHOSEN) App.colors.accent.copy(alpha = if (asset == null) 1f else 0.2f) else mark.ground())
                            .border(BorderStroke(if (mark == Mark.NONE) 1.dp else 3.dp, mark.color()), shape)
                            .toggleable(chosen, open, Role.Checkbox) {
                                tooMany = !chosen && r.exactly != null && answer.ids.size >= r.exactly!!
                                if (!tooMany) onAnswer(Answer.Cells(if (chosen) answer.ids - id else answer.ids + id))
                            }.semantics { contentDescription = name; if (word != null) stateDescription = word },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (asset != null) FigureView(asset, "", Modifier.padding(4.dp), largest = side - 12.dp, grow = 4f)
                        if (label.isNotBlank()) Words(
                            label, if (asset != null) Modifier.align(Alignment.TopStart).padding(3.dp) else Modifier, maxLines = 1,
                            color = if (mark == Mark.CHOSEN && asset == null) App.colors.onAccent else if (asset != null) App.colors.inkSoft else App.colors.ink, weight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                            style = (if (asset != null) MaterialTheme.typography.labelSmall else if (wide) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge).tabular(),
                        )
                    }; CornerSign(mark) }
                }
            }
        }
    }
    if (r.snake) Muted(tr(R.string.cells_snake))
}

// ---- pairs ----

@Composable
internal fun PairsArea(r: Response.Pairs, answer: Answer.Pairs, open: Boolean, key: AnswerKey.Pairs?, onAnswer: (Answer) -> Unit) {
    if (open) Muted(if (answer.open == null) tr(R.string.pairs_hint, answer.pairs.size, r.pairCount) else tr(R.string.pairs_partner, r.members.first { it.id == answer.open }.text))
    val right = key?.pairs?.map { it.toSet() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (member in r.members) {
            val number = answer.pairs.indexOfFirst { member.id in it }; val chosen = number >= 0 || member.id == answer.open
            val mark = if (right == null) Mark.of(chosen, null) else if (number < 0) Mark.NONE else Mark.of(true, answer.pairs[number].toSet() in right)
            Pick(chosen, mark, several = true, open, Modifier.width(100.dp), corner = true, onClick = {
                onAnswer(when {
                    number >= 0 -> answer.copy(pairs = answer.pairs - listOf(answer.pairs[number]))
                    answer.open == null -> answer.copy(open = member.id)
                    answer.open == member.id -> answer.copy(open = null)
                    else -> Answer.Pairs(answer.pairs + listOf(listOf(answer.open!!, member.id)))
                })
            }) {
                Words(member.text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (number >= 0) Letter(('A' + number).toString(), mark) else if (member.id == answer.open) Letter("?", mark)
            }
        }
    }
    if (key != null && (answer.pairs.size < key.pairs.size || answer.pairs.any { it.toSet() !in right.orEmpty() })) { val names = r.members.associate { it.id to it.text }; RightAnswer(key.pairs.joinToString(", ") { p -> p.joinToString("–") { names[it] ?: it } }) }
}

// ---- order ----

@Composable
internal fun OrderArea(r: Response.Order, answer: Answer.Order, open: Boolean, key: AnswerKey.Order?, onAnswer: (Answer) -> Unit) {
    val names = r.members.associateBy { it.id }; val left = r.members.filter { it.id !in answer.ids }
    if (open) Muted(tr(if (left.isEmpty()) R.string.order_done else R.string.order_hint, answer.ids.size + 1))
    answer.ids.forEachIndexed { i, id -> key(id) { OrderRow(names.getValue(id), i, answer.ids, open, key, onAnswer) } }
    if (left.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (member in left) Chip(member.text, chosen = false, open = open) { onAnswer(Answer.Order(answer.ids + member.id)) }
    }
    if (key != null && key.ids != answer.ids) RightAnswer(key.ids.joinToString(" → ") { names[it]?.text ?: it })
}

/** Moves by dragging the handle, with the arrows, or by taking it out again. */
@Composable
private fun OrderRow(member: Label, at: Int, ids: List<String>, open: Boolean, key: AnswerKey.Order?, onAnswer: (Answer) -> Unit) {
    val mark = Mark.of(true, key?.let { it.ids.getOrNull(at) == member.id }); val shape = RoundedCornerShape(12.dp)
    var shift by remember { mutableFloatStateOf(0f) }; var height by remember { mutableStateOf(1) }
    val order by rememberUpdatedState(ids); val change by rememberUpdatedState(onAnswer)
    fun move(by: Int) {
        val from = order.indexOf(member.id); val to = (from + by).coerceIn(order.indices)
        if (from != to) change(Answer.Order(order.toMutableList().apply { add(to, removeAt(from)) }))
    }
    Row(
        Modifier.zIndex(if (shift != 0f) 1f else 0f).graphicsLayer { translationY = shift }.onSizeChanged { height = it.height }.fillMaxWidth().clip(shape).background(if (mark == Mark.CHOSEN) App.colors.surface else mark.ground())
            .border(BorderStroke(if (mark == Mark.CHOSEN) 1.dp else 2.dp, mark.color()), shape).defaultMinSize(minHeight = 56.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val left = App.access.leftHanded
        @Composable fun Handle() = Icon(
            painterResource(R.drawable.ic_handle), null,
            Modifier.size(32.dp).pointerInput(member.id) {
                detectDragGestures(onDragEnd = { move((shift / (height + GAP.toPx())).roundToInt()); shift = 0f }, onDragCancel = { shift = 0f }) { change, amount -> change.consume(); shift += amount.y }
            },
            tint = App.colors.inkSoft,
        )
        if (open && left) Handle()
        Letter("${at + 1}", mark)
        Words(member.text, Modifier.weight(1f))
        if (open) {
            IconAction(R.drawable.ic_up, tr(R.string.move_up, member.text), enabled = at > 0) { move(-1) }
            IconAction(R.drawable.ic_down, tr(R.string.move_down, member.text), enabled = at < ids.lastIndex) { move(1) }
            IconAction(R.drawable.ic_close, tr(R.string.take_out, member.text)) { onAnswer(Answer.Order(ids - member.id)) }
            if (!left) Handle()
        } else SignBadge(mark)
    }
}

private val GAP = 10.dp

// ---- a table of statements ----

@Composable
internal fun MatrixArea(r: Response.Matrix, type: ItemType, answer: Answer.Matrix, open: Boolean, key: AnswerKey?, onAnswer: (Answer) -> Unit) {
    val rating = type == ItemType.RATING || type == ItemType.LIKERT
    val long = r.columns.any { it.text.length > LONG_LABEL }
    val ratings = (key as? AnswerKey.Ratings)?.byRow
    val right = (key as? AnswerKey.Matrix)?.columnByRow ?: ratings?.mapValues { (_, value) -> r.columns.getOrNull(value - 1)?.id.orEmpty() }
    fun choose(row: String, column: String) = onAnswer(Answer.Matrix(answer.columnByRow.filter { !r.columnsUnique || it.value != column } + (row to column)))
    for (row in r.rows) InfoCard {
        if (row.blocks.isNotEmpty()) BlockView(row.blocks)
        val columns: @Composable () -> Unit = {
            for (column in r.columns) {
                val chosen = answer.columnByRow[row.id] == column.id; val mark = Mark.of(chosen, right?.let { it[row.id] == column.id })
                if (long) Pick(chosen, mark, several = false, open, Modifier.fillMaxWidth(), onClick = { choose(row.id, column.id) }) { Words(column.text, Modifier.weight(1f)) }
                else Chip(column.text, chosen, mark, open) { choose(row.id, column.id) }
            }
        }
        if (long) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { columns() }
        else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { columns() }
        if (rating && !long) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Muted(tr(if (type == ItemType.RATING) R.string.rating_low else R.string.likert_low)); Muted(tr(if (type == ItemType.RATING) R.string.rating_high else R.string.likert_high))
        }
    }
}

private const val LONG_LABEL = 14
