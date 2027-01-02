package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.DragLayer
import com.assessforge.proedge.ui.Dragging
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.draggedTo
import com.assessforge.proedge.ui.dropPlace
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Response

internal fun signed(column: Int) = if (column > 0) "+$column" else if (column < 0) "\u2212${-column}" else "0"

/** Every card gets a column, and every column takes a fixed number of cards. First three piles, then the board. */
@Composable
internal fun SortArea(r: Response.QSort, answer: Answer.Board, open: Boolean, onAnswer: (Answer) -> Unit) {
    val before = remember(r) { mutableStateListOf<Answer.Board>() }
    fun change(next: Answer.Board) { before += answer; if (before.size > UNDO) before.removeAt(0); onAnswer(next) }
    val unsorted = r.cards.filter { it.id !in answer.piles && it.id !in answer.columns }
    if (open && unsorted.isNotEmpty()) {
        Muted(tr(R.string.sort_first, r.cards.size - unsorted.size + 1, r.cards.size))
        InfoCard { Words(unsorted.first().text, style = MaterialTheme.typography.titleMedium) }
        for ((pile, name) in listOf(-1 to R.string.sort_no, 0 to R.string.sort_neutral, 1 to R.string.sort_yes)) Pick(false, Mark.NONE, several = false, open = true, onClick = { change(answer.copy(piles = answer.piles + (unsorted.first().id to pile))) }) { Words(tr(name), Modifier.weight(1f)) }
    } else SortBoard(r, answer, open, ::change)
    if (open && before.isNotEmpty()) SideButton(tr(R.string.undo)) { onAnswer(before.removeAt(before.lastIndex)) }
}

@Composable
private fun SortBoard(r: Response.QSort, answer: Answer.Board, open: Boolean, change: (Answer.Board) -> Unit) {
    val columns = remember(r) { r.capacity.keys.sorted() }; var shown by rememberSaveable { mutableIntStateOf(columns.size - 2) }
    var held by rememberSaveable { mutableStateOf<String?>(null) }; var full by remember { mutableStateOf<Int?>(null) }
    val drag = remember { Dragging() }; val haptics = LocalHapticFeedback.current; val names = remember(r) { r.cards.associate { it.id to it.text } }
    fun put(card: String, column: Int) {
        val room = r.capacity.getValue(column); val there = answer.columns.count { it.value == column && it.key != card }
        if (there >= room) { full = column; haptics.performHapticFeedback(HapticFeedbackType.Reject) } else { full = null; held = null; change(answer.copy(columns = answer.columns + (card to column))) }
    }
    fun drop(card: String, place: Any) { if (place is Int) put(card, place) else if (place == PILE) change(answer.copy(columns = answer.columns - card)) }
    DragLayer(drag) { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (open) full?.let { StatusLine(R.drawable.ic_warning, tr(R.string.sort_full, signed(it), r.capacity.getValue(it)), App.colors.warn) } ?: Muted(tr(R.string.sort_board))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            columns.forEachIndexed { i, c ->
                val n = answer.columns.count { it.value == c }; val room = r.capacity.getValue(c); val now = i == shown || i == shown + 1; val spoken = tr(R.string.sort_column, signed(c), n, room).toString(); val shape = RoundedCornerShape(8.dp)
                Column(
                    Modifier.weight(1f).clip(shape).background(if (now) App.colors.accent.copy(alpha = 0.16f) else App.colors.surface).border(BorderStroke(if (now || drag.over == c) 2.dp else 1.dp, if (now || drag.over == c) App.colors.accent else App.colors.outline), shape)
                        .dropPlace(drag, c).clickable(role = Role.Tab) { shown = i.coerceAtMost(columns.size - 2) }.semantics(mergeDescendants = true) { contentDescription = spoken; selected = now }.defaultMinSize(minHeight = 48.dp).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Words(signed(c), weight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium.tabular()); Words("$n/$room", color = if (n == room) App.colors.good else App.colors.inkSoft, style = MaterialTheme.typography.labelSmall.tabular())
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in columns.drop(shown).take(2)) Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).border(1.dp, App.colors.outline, RoundedCornerShape(10.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Words(signed(c), weight = FontWeight.Bold)
                for (id in answer.columns.filterValues { it == c }.keys) SortCard(names.getValue(id), id == held, open, drag, id, { held = if (held == id) null else id }, { drop(id, it) })
                held?.takeIf { open && answer.columns[it] != c }?.let { card -> SideButton(tr(R.string.sort_here), Modifier.fillMaxWidth()) { put(card, c) } }
            }
        }
        held?.takeIf { it in answer.columns }?.let { card -> SideButton(tr(R.string.sort_back)) { held = null; change(answer.copy(columns = answer.columns - card)) } }
        val left = r.cards.filter { it.id !in answer.columns }
        if (left.isNotEmpty()) Column(Modifier.fillMaxWidth().dropPlace(drag, PILE), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Words(tr(R.string.sort_left, left.size), weight = FontWeight.SemiBold)
            for ((pile, name) in listOf(1 to R.string.sort_yes, 0 to R.string.sort_neutral, -1 to R.string.sort_no)) {
                val cards = left.filter { (answer.piles[it.id] ?: 0) == pile }; if (cards.isEmpty()) continue
                Muted(tr(name)); for (card in cards) SortCard(card.text, card.id == held, open, drag, card.id, { held = if (held == card.id) null else card.id }, { drop(card.id, it) })
            }
        }
    } }
}

private const val PILE = "pile"; private const val UNDO = 50

@Composable
private fun SortCard(text: String, held: Boolean, open: Boolean, drag: Dragging, id: String, onTap: () -> Unit, onDrop: (Any) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Words(
        text, Modifier.fillMaxWidth().clip(shape).background(if (held) App.colors.accent.copy(alpha = 0.16f) else App.colors.surface).border(if (held) 2.dp else 1.dp, if (held) App.colors.accent else App.colors.outline, shape)
            .clickable(open, role = Role.Button, onClick = onTap).draggedTo(drag, id, text, open, onDrop).semantics { selected = held }.defaultMinSize(minHeight = 48.dp).padding(10.dp),
        style = MaterialTheme.typography.bodyMedium, weight = if (held) FontWeight.Bold else null,
    )
}
