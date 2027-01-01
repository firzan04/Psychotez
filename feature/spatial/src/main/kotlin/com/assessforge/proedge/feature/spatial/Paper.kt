package com.assessforge.proedge.feature.spatial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AppColors
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.TextAtMost
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.BoardCell
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.fixed
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.board.Holes
import id.psychotez.board.HolesBoard
import id.psychotez.board.Picked
import id.psychotez.board.SheetsBoard
import id.psychotez.board.SheetsTask
import id.psychotez.spatial.Cell
import id.psychotez.spatial.Fold
import id.psychotez.spatial.PaperItem
import id.psychotez.spatial.packet
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

private val Fold.label get() = when (this) { Fold.RIGHT_OVER_LEFT -> R.string.spa_fold_right_over_left; Fold.LEFT_OVER_RIGHT -> R.string.spa_fold_left_over_right; Fold.TOP_OVER_BOTTOM -> R.string.spa_fold_top_over_bottom; Fold.BOTTOM_OVER_TOP -> R.string.spa_fold_bottom_over_top }
private const val SIDE = 6

/** The part of the sheet that is left after these folds, in cells. */
private fun rest(folds: List<Fold>): Rect = packet(folds).let { (rows, cols) -> Rect(cols.first.toFloat(), rows.first.toFloat(), cols.last + 1f, rows.last + 1f) }

private fun DrawScope.frame(cell: Float, color: Color) = drawRect(color, Offset.Zero, Size(SIDE * cell, SIDE * cell), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
private fun DrawScope.paper(r: Rect, cell: Float, c: AppColors, fill: Color = c.surface) {
    val at = Offset(r.left * cell, r.top * cell); val size = Size(r.width * cell, r.height * cell)
    drawRect(fill, at, size)
    for (i in 1 until r.width.toInt()) drawLine(c.outline.copy(alpha = 0.35f), Offset(at.x + i * cell, at.y), Offset(at.x + i * cell, at.y + size.height), 1f)
    for (i in 1 until r.height.toInt()) drawLine(c.outline.copy(alpha = 0.35f), Offset(at.x, at.y + i * cell), Offset(at.x + size.width, at.y + i * cell), 1f)
    drawRect(c.ink, at, size, style = Stroke(1.5.dp.toPx()))
}
private fun DrawScope.hole(c: Cell, cell: Float, color: Color) = drawCircle(color, 0.28f * cell, Offset((c.col + 0.5f) * cell, (c.row + 0.5f) * cell))

/** @param progress from 0, the sheet as it was before, to 1, folded */
private fun DrawScope.fold(before: List<Fold>, fold: Fold, progress: Float, cell: Float, c: AppColors) {
    val all = rest(before); val stays = rest(before + fold); val across = fold == Fold.RIGHT_OVER_LEFT || fold == Fold.LEFT_OVER_RIGHT
    frame(cell, c.outline); paper(stays, cell, c)
    val wide = cos(PI * progress).toFloat(); val over = progress > 0.5f          // the moving half gets narrow, then lies on the other one
    val crease = when (fold) { Fold.RIGHT_OVER_LEFT -> stays.right; Fold.LEFT_OVER_RIGHT -> stays.left; Fold.TOP_OVER_BOTTOM -> stays.top; Fold.BOTTOM_OVER_TOP -> stays.bottom }
    val out = when (fold) { Fold.RIGHT_OVER_LEFT, Fold.BOTTOM_OVER_TOP -> 1; else -> -1 } * (if (across) stays.width else stays.height) * abs(wide) * (if (over) -1 else 1)
    val flap = if (across) Rect(minOf(crease, crease + out), all.top, maxOf(crease, crease + out), all.bottom) else Rect(all.left, minOf(crease, crease + out), all.right, maxOf(crease, crease + out))
    if (progress < 1f) drawRect(c.accent.copy(alpha = 0.25f), Offset(flap.left * cell, flap.top * cell), Size(flap.width * cell, flap.height * cell))
    // The arrow goes from the half that moves to the half that stays.
    val middle = stays.center; val from = if (across) Offset(2 * crease - middle.x, middle.y) else Offset(middle.x, 2 * crease - middle.y)
    val a = Offset(from.x * cell, from.y * cell); val b = Offset(middle.x * cell, middle.y * cell); val w = 2.5.dp.toPx(); val head = 8.dp.toPx(); val d = (b - a) / (b - a).getDistance()
    drawLine(c.accent, a, b, w, StrokeCap.Round); for (s in listOf(-1, 1)) drawLine(c.accent, b, b - d * head + Offset(-d.y, d.x) * (s * head * 0.6f), w, StrokeCap.Round)
}

/** One drawing for each fold and one for the punch. Each fold moves once when the question opens. */
@Composable
private fun Steps(item: PaperItem, replay: Boolean) {
    val c = App.colors; var round by rememberSaveable(item) { mutableIntStateOf(0) }; val moves = remember(item, round) { item.folds.map { Animatable(0f) } }
    LaunchedEffect(item, round) { for (m in moves) m.animateTo(1f, tween(400)) }
    val folds = item.folds.mapIndexed { i, f -> tr(R.string.spa_fold_spoken, i + 1, tr(f.label)).toString() }; val punched = tr(R.string.spa_punch_spoken, item.punches.sortedWith(compareBy({ it.row }, { it.col })).joinToString { it.toString() }).toString()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
        @Composable fun step(n: Int, caption: CharSequence, spoken: String, draw: DrawScope.(Float) -> Unit) = Column(Modifier.weight(1f, fill = false).widthIn(max = 108.dp).clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) { draw(size.width / SIDE) }
            TextAtMost(1.3f) { Words("$n. $caption", align = TextAlign.Center, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium) }
        }
        item.folds.forEachIndexed { i, f -> step(i + 1, tr(f.label), folds[i]) { cell -> fold(item.folds.take(i), f, moves[i].value, cell, c) } }
        step(item.folds.size + 1, tr(R.string.spa_punch), punched) { cell -> frame(cell, c.outline); paper(rest(item.folds), cell, c); for (p in item.punches) hole(p, cell, c.ink) }
    }
    if (replay) SideButton(tr(R.string.spa_replay)) { round++ }
}

class HolesView @Inject constructor() : BoardScreen<PaperItem, Holes>(HolesBoard) {
    @Composable
    override fun Draw(task: PaperItem, state: Holes, open: Boolean, review: Boolean, onState: (Holes) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Steps(task, replay = review)
        val steps = remember(task) { HolesBoard.steps(task) }; var step by rememberSaveable(review) { mutableIntStateOf(0) }; val c = App.colors
        if (!review) Muted(trCount(R.plurals.spa_cells_marked, state.cells.size))
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val cell = ((maxWidth - 24.dp) / SIDE).coerceIn(44.dp, 56.dp)
            Column {
                Row { Spacer(Modifier.width(24.dp)); for (i in 1..SIDE) Box(Modifier.size(cell, 20.dp), contentAlignment = Alignment.Center) { Text("$i", color = c.inkSoft, fontSize = fixed(13.dp), lineHeight = fixed(18.dp)) } }
                for (r in 0 until SIDE) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp, cell)) { Text("${'A' + r}", Modifier.align(Alignment.Center), color = c.inkSoft, fontSize = fixed(13.dp), lineHeight = fixed(18.dp)) }
                    for (i in 0 until SIDE) {
                        val at = Cell(r, i); val chosen = at in state.cells; val known = if (review) steps[step] else null; val right = if (review) at in steps.last() else null
                        val mark = if (chosen && right == false) Mark.WRONG else if (chosen && right == true) Mark.RIGHT else if (right == true && step == steps.lastIndex) Mark.MISSED else Mark.NONE
                        BoardCell(tr(if (chosen) R.string.spa_cell_hole else R.string.spa_cell_empty, at.toString()), Modifier.size(cell), mark, open, shape = RoundedCornerShape(2.dp), selected = chosen, border = BorderStroke(1.dp, c.outline), onClick = { onState(Holes(if (chosen) state.cells - at else state.cells + at)) }) {
                            Canvas(Modifier.fillMaxSize()) {
                                if (known != null && at in known) drawCircle(if (step > 0 && at !in steps[step - 1]) c.good else c.ink, 0.28f * size.width)
                                else if (chosen) drawCircle(if (right == false) c.bad else c.ink, 0.28f * size.width)
                            }
                        }
                    }
                }
            }
        }
        if (review) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SideButton(tr(if (step < steps.lastIndex) R.string.spa_next_step else R.string.spa_first_step)) { step = (step + 1) % steps.size }
            Muted(if (step == 0) tr(R.string.spa_still_folded) else tr(R.string.spa_undone, tr(task.folds[task.folds.size - step].label)), Modifier.weight(1f))
        }
    }
}

class SheetsView @Inject constructor() : BoardScreen<SheetsTask, Picked>(SheetsBoard) {
    @Composable
    override fun Draw(task: SheetsTask, state: Picked, open: Boolean, review: Boolean, onState: (Picked) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Steps(task.paper, replay = review); val c = App.colors; val right = remember(task) { SheetsBoard.right(task) }
        for (row in task.options.indices.chunked(3)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            for (i in row) {
                val mark = Mark.of(i == state.at, if (review) i == right else null); val name = "${'A' + i}"; val holes = task.options[i].sortedWith(compareBy({ it.row }, { it.col })).joinToString { it.toString() }
                BoardCell(tr(R.string.spa_sheet_spoken, name, holes), Modifier.weight(1f, fill = false).size(104.dp, 128.dp), mark, open, onClick = { onState(Picked(i)) }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(name, fontWeight = FontWeight.Bold, fontSize = fixed(15.dp), lineHeight = fixed(20.dp), color = c.ink)
                        Canvas(Modifier.size(90.dp)) { val cell = size.width / SIDE; paper(Rect(0f, 0f, 6f, 6f), cell, c); for (h in task.options[i]) hole(h, cell, c.ink) }
                    }
                }
            }
        }
        if (review) SheetsBoard.slip(task, state.at)?.let { StatusLine(UiR.drawable.ic_close, tr(if (it == SheetsBoard.Slip.FOLD_LEFT) R.string.spa_slip_fold_left else R.string.spa_slip_fold_line), c.bad) }
    }
}
