package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response

enum class RenderMode { ANSWER, REVIEW }

/** How one option, cell or row looks. A colour never stands alone: a sign goes with it, and TalkBack says the word. No word ever stands on the answer itself. */
enum class Mark(internal val icon: Int?, internal val word: Int?) {
    NONE(null, null), CHOSEN(null, null),
    RIGHT(R.drawable.ic_tick, R.string.mark_right), WRONG(R.drawable.ic_close, R.string.mark_wrong), MISSED(R.drawable.ic_tick, R.string.mark_missed);

    companion object {
        fun of(chosen: Boolean, right: Boolean?): Mark = when {
            right == null -> if (chosen) CHOSEN else NONE
            chosen -> if (right) RIGHT else WRONG
            else -> if (right) MISSED else NONE
        }
    }
}

@Composable
fun Mark.color(): Color = when (this) { Mark.NONE -> App.colors.outline; Mark.CHOSEN -> App.colors.accent; Mark.RIGHT, Mark.MISSED -> App.colors.good; Mark.WRONG -> App.colors.bad }

/** The sign of a [mark]: a full circle on what was chosen, and an open one on a right answer that nobody chose. */
@Composable
fun SignBadge(mark: Mark, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val icon = mark.icon ?: return; val color = mark.color(); val full = mark != Mark.MISSED
    Box(modifier.size(size).clip(CircleShape).background(if (full) color else App.colors.surface).border(BorderStroke(size / 14, if (full) App.colors.surface else color), CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(size * 0.68f), tint = if (full) App.colors.surface else color)
    }
}
/** The sign on the edge of a small card, half outside it, so that it covers nothing of the picture or number. */
@Composable
internal fun BoxScope.CornerSign(mark: Mark) = Box(Modifier.matchParentSize()) { SignBadge(mark, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp), 20.dp) }
/** What lies behind a marked card: a light shade of its colour. */
@Composable
internal fun Mark.ground(): Color = when (this) { Mark.NONE, Mark.MISSED -> App.colors.surface; Mark.CHOSEN -> App.colors.accent.copy(alpha = 0.14f); else -> color().copy(alpha = 0.12f).compositeOver(App.colors.surface) }

/**
 * The part of a question that takes the answer. One renderer per kind of response.
 * @param key the right answer, only while the question is looked at again. Never pass it during a test.
 */
@Composable
fun AnswerArea(body: ItemBody, type: ItemType, answer: Answer, modifier: Modifier = Modifier, mode: RenderMode = RenderMode.ANSWER, key: AnswerKey? = null, onAnswer: (Answer) -> Unit = {}) {
    val open = mode == RenderMode.ANSWER; val right = key.takeIf { mode == RenderMode.REVIEW }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val r = body.response) {
            is Response.Choice -> ChoiceArea(r, type, answer as? Answer.Choice ?: Answer.Choice(), open, right as? AnswerKey.Choice, onAnswer)
            is Response.Fields -> FieldsArea(r, answer as? Answer.Fields ?: Answer.Fields(), open, right, body, onAnswer)
            is Response.Solutions -> SolutionsArea(r, answer as? Answer.Solutions ?: Answer.Solutions(), open, right as? AnswerKey.Equations, onAnswer)
            is Response.Cells -> CellsArea(r, answer as? Answer.Cells ?: Answer.Cells(), open, right as? AnswerKey.Cells, onAnswer)
            is Response.Pairs -> PairsArea(r, answer as? Answer.Pairs ?: Answer.Pairs(), open, right as? AnswerKey.Pairs, onAnswer)
            is Response.Order -> OrderArea(r, answer as? Answer.Order ?: Answer.Order(), open, right as? AnswerKey.Order, onAnswer)
            is Response.Matrix -> MatrixArea(r, type, answer as? Answer.Matrix ?: Answer.Matrix(), open, right, onAnswer)
            is Response.Cloze -> ClozeArea(r, answer as? Answer.Cloze ?: Answer.Cloze(), open, right as? AnswerKey.Cloze, onAnswer)
            is Response.Free -> FreeArea(answer as? Answer.Free ?: Answer.Free(), open, onAnswer)
            is Response.QSort -> SortArea(r, answer as? Answer.Board ?: Answer.Board(), open, onAnswer)
            is Response.Play -> PlayArea(r, answer as? Answer.Play ?: Answer.Play(), open, right != null, onAnswer)
        }
    }
}

// ---- one or several options ----

/** One sign. Five of them fit into a row. */
private fun Option.isSmall() = blocks.size == 1 && (blocks[0] as? Block.Drawn)?.recipe == "sign"
private fun Option.isPicture() = blocks.isNotEmpty() && blocks.all { it is Block.Figure || it is Block.Drawn }

/** How the pictures of all options are shown: one to a row when they are [wide], and [grow] dp to a point. */
private class PictureFit(val wide: Boolean, val grow: Float)
/** The printed pictures are small. They become as large as the card allows, and all by the same factor, because their size can be the difference. */
@Composable
private fun pictureFit(options: List<Option>): PictureFit {
    val source = LocalFigures.current
    val fit by produceState(PictureFit(false, 1.3f), options, source) {
        val figures = options.filter { it.isPicture() }.flatMap { it.blocks }.mapNotNull { (it as? Block.Figure)?.let { f -> source.figure(f.asset) } }
        if (figures.isEmpty()) return@produceState
        val width = figures.maxOf { it.width }; val height = figures.maxOf { it.height }; val wide = width > 40 && width > height * 1.5f
        value = PictureFit(wide, if (wide) (200 / width).coerceIn(1.3f, 3f) else (74 / maxOf(width, height)).coerceIn(1.3f, 3f))
    }
    return fit
}

@Composable
private fun ChoiceArea(r: Response.Choice, type: ItemType, answer: Answer.Choice, open: Boolean, key: AnswerKey.Choice?, onAnswer: (Answer) -> Unit) {
    val several = r.max > 1
    var tooMany by remember(r) { mutableStateOf(false) }
    fun tap(id: String) {
        val ids = answer.ids
        tooMany = several && id !in ids && ids.size >= r.max
        if (!tooMany) onAnswer(Answer.Choice(if (!several) listOf(id) else if (id in ids) ids - id else r.options.map { it.id }.filter { it in ids || it == id }))
    }
    if (several && type != ItemType.FORCED_CHOICE) {
        val count = if (r.min == r.max) tr(R.string.choose_exactly, answer.ids.size, r.max) else tr(R.string.choose_any, answer.ids.size)
        if (tooMany) StatusLine(R.drawable.ic_warning, count, App.colors.warn) else Muted(count)
    }
    val letters = r.options.all { it.id.length <= 2 }
    // Where several answers count, a right one is told apart from the others that would have been right too.
    val counted = key?.accepts(answer.ids) == true; val good = key?.let { k -> if (several) k.all.firstOrNull { it.toSet() == answer.ids.toSet() } ?: k.ids else k.all.flatten() }
    // Mixed options are named by their place. What is saved is still the letter of the book.
    val moved = letters && r.options.map { it.id } != r.options.map { it.id }.sorted()
    val pictures = pictureFit(r.options)
    val rows = when {
        r.options.all { it.isSmall() } -> r.options.chunked(if (r.options.size == 4) 2 else 5)
        r.options.all { it.isPicture() } && !pictures.wide -> r.options.chunked(2)
        else -> r.options.map(::listOf)
    }
    for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (option in row) {
            val chosen = option.id in answer.ids; val mark = Mark.of(chosen, good?.let { option.id in it })
            Pick(chosen, mark, several, open, Modifier.weight(1f), word = if (counted && mark == Mark.MISSED) R.string.right_too else mark.word, corner = row.size > 1, onClick = { tap(option.id) }) {
                if (letters && !option.isSmall()) Letter(if (moved) "${'A' + r.options.indexOf(option)}" else option.id, mark)
                if (option.isSmall()) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { BlockView(option.blocks) } else BlockView(option.blocks, Modifier.weight(1f), grow = if (option.isPicture()) pictures.grow else 1.3f)
            }
        }
        if (rows.size > 1 && rows[0].size > row.size) Spacer(Modifier.weight(1f))
    }
    if (!several && good.orEmpty().distinct().size > 1) Muted(tr(R.string.right_several))
}

/** A card that can be chosen, at least 56 dp high. Its sign stands at the end of the row, or with [corner] on the edge, where the card is too small to give up room. */
@Composable
fun Pick(chosen: Boolean, mark: Mark, several: Boolean, open: Boolean, modifier: Modifier = Modifier, word: Int? = mark.word, corner: Boolean = false, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp); val said = word?.let { tr(it).toString() }
    val action = if (several) Modifier.toggleable(chosen, open, Role.Checkbox) { onClick() } else Modifier.selectable(chosen, open, Role.RadioButton, onClick = onClick)
    @Composable fun Card(outer: Modifier) {
        Row(
            outer.clip(shape).background(mark.ground()).border(BorderStroke(if (mark == Mark.NONE) 1.dp else 2.dp, mark.color()), shape)
                .then(action).semantics { if (said != null) stateDescription = said }.defaultMinSize(minHeight = 56.dp).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) { content(); if (!corner) SignBadge(mark) }
    }
    if (corner) Box(modifier, propagateMinConstraints = true) { Card(Modifier); CornerSign(mark) } else Card(modifier)
}

@Composable
fun Letter(text: String, mark: Mark) = Box(
    Modifier.size(32.dp).clip(CircleShape).background(if (mark == Mark.CHOSEN) App.colors.accent else Color.Transparent).border(1.dp, mark.color(), CircleShape),
    contentAlignment = Alignment.Center,
) { Words(text, color = if (mark == Mark.CHOSEN) App.colors.onAccent else App.colors.ink, weight = if (mark == Mark.NONE) FontWeight.Medium else FontWeight.Bold, style = MaterialTheme.typography.bodyMedium.tabular()) }

@Composable
fun Chip(text: CharSequence, chosen: Boolean, mark: Mark = Mark.of(chosen, null), open: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val word = mark.word?.let { tr(it).toString() }
    Surface(
        color = if (mark == Mark.CHOSEN) App.colors.accent else mark.ground(), contentColor = if (mark == Mark.CHOSEN) App.colors.onAccent else App.colors.ink,
        shape = RoundedCornerShape(24.dp), border = BorderStroke(if (mark == Mark.NONE) 1.dp else 2.dp, mark.color()),
        modifier = modifier.selectable(chosen, open, Role.RadioButton, onClick = onClick).semantics { if (word != null) stateDescription = word },
    ) {
        Row(Modifier.defaultMinSize(48.dp, 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Words(text, weight = if (chosen) FontWeight.Bold else null)
            SignBadge(mark, size = 20.dp)
        }
    }
}
