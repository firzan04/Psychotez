package com.assessforge.proedge.feature.games.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.SignView
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Badge
import com.assessforge.proedge.ui.question.BoardCell
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.DigitPad
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.sides
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.board.DigitBoard
import id.psychotez.board.DigitState
import id.psychotez.board.DigitTask
import id.psychotez.board.DotsBoard
import id.psychotez.board.DotsState
import id.psychotez.board.DotsTask
import id.psychotez.board.MotionBoard
import id.psychotez.board.MotionState
import id.psychotez.board.MotionTask
import id.psychotez.board.PatternPair
import id.psychotez.board.Slide
import id.psychotez.board.SymbolsBoard
import id.psychotez.board.SymbolsTask
import id.psychotez.board.Typed
import id.psychotez.board.steps
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// ---- symbol code ----

class SymbolsView @Inject constructor() : BoardScreen<SymbolsTask, Typed>(SymbolsBoard) {
    @Composable
    override fun Draw(task: SymbolsTask, state: Typed, open: Boolean, review: Boolean, onState: (Typed) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val c = App.colors; val spoken = task.key.mapIndexed { i, s -> "${tr(s.label)} ${i + 1}" }.joinToString()
        Row(Modifier.fillMaxWidth().border(1.dp, c.outline, RoundedCornerShape(8.dp)).padding(vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = spoken }) {
            task.key.forEachIndexed { i, s -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { SignView(s, size = 26.dp); Words("${i + 1}", weight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium.tabular()) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            task.row.forEachIndexed { i, s ->
                val typed = state.digits.getOrNull(i); val right = if (review) typed == task.digit(i) else null; val now = open && i == state.digits.size; val words = "${tr(s.label)}: ${typed ?: tr(UiR.string.field_empty)}"
                val color = if (right == null) (if (now) c.accent else c.outline) else if (right) c.good else c.bad
                Column(Modifier.border(if (now || right != null) 3.dp else 1.dp, color, RoundedCornerShape(8.dp)).padding(8.dp).semantics(mergeDescendants = true) { contentDescription = words }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SignView(s, size = 30.dp); Words(typed?.toString() ?: " ", weight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge.tabular()); if (right == false) Words("${task.digit(i)}", color = c.good, weight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium.tabular())
                }
            }
        }
        if (open) DigitPad(1..9, onDelete = { if (state.digits.isNotEmpty()) onState(Typed(state.digits.dropLast(1))) }) { d, _ -> if (state.digits.size < task.row.size) onState(Typed(state.digits + d)) }
    }
}

// ---- digits ----

class DigitView @Inject constructor() : BoardScreen<DigitTask, DigitState>(DigitBoard) {
    @Composable
    override fun Draw(task: DigitTask, state: DigitState, open: Boolean, review: Boolean, onState: (DigitState) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val c = App.colors; val free = (0 until task.boxes).firstOrNull { it !in state.digits }; var chosen by rememberSaveable { mutableStateOf<Int?>(null) }; val now = chosen ?: free
        val right = if (review) DigitBoard.points(task, state) == 1.0 else null
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until task.boxes) {
                if (i > 0) Words("${task.signs[i - 1]}", style = MaterialTheme.typography.headlineSmall)
                val d = state.digits[i]; val color = if (right == null) (if (i == now && open) c.accent else c.outline) else if (right) c.good else c.bad; val words = tr(R.string.gam_box, i + 1, d?.toString() ?: tr(UiR.string.field_empty)).toString()
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(c.surface).border(if (i == now && open) 3.dp else 1.5.dp, color, RoundedCornerShape(8.dp)).clickable(open, role = Role.Button) { chosen = i; if (d != null) onState(DigitState(state.digits - i)) }.semantics(mergeDescendants = true) { contentDescription = words; selected = i == now }, contentAlignment = Alignment.Center) { Words(d?.toString() ?: "", weight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall.tabular()) }
            }
            Words("= ${task.target}", weight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall.tabular())
        }
        if (DigitBoard.isDone(task, state)) { val digits = (0 until task.boxes).map(state.digits::getValue); DigitBoard.value(task.signs, digits)?.let { if (review) Muted(tr(R.string.gam_digit_makes, it)) } }
        if (open) DigitPad(1..9, enabled = { it !in state.digits.values }, onDelete = { state.digits.keys.maxOrNull()?.let { chosen = null; onState(DigitState(state.digits - it)) } }) { d, _ -> if (now != null) { chosen = null; onState(DigitState(state.digits + (now to d))) } }
    }
}

// ---- dots ----

class DotsView @Inject constructor() : BoardScreen<DotsTask, DotsState>(DotsBoard) {
    @Composable
    override fun Draw(task: DotsTask, state: DotsState, open: Boolean, review: Boolean, onState: (DotsState) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val step = state.step
        when {
            review -> {
                Muted(tr(R.string.gam_dots_review)); Field(task, { i -> val at = task.dots.indexOf(i); if (at >= 0) "${at + 1}" else null }, { i -> val right = task.dots.indexOf(i); val tap = state.taps.indexOf(i); if (tap < 0 && right < 0) Mark.NONE else if (tap < 0) Mark.MISSED else if (tap == right) Mark.RIGHT else Mark.WRONG }, open = false) {}
                Muted(tr(R.string.gam_mirrors, DotsBoard.rightMirrors(task, state), task.patterns.size))
            }
            step < task.steps && step % 2 == 0 -> {
                Muted(tr(R.string.gam_dots_watch, step / 2 + 1, task.dots.size)); Field(task, { null }, { Mark.NONE }, dot = task.dots[step / 2], open = false) {}
                LaunchedEffect(step) { delay(DOT_MS); onState(state.copy(step = step + 1)) }
            }
            step < task.steps -> {
                val pair = task.patterns[step / 2]; Muted(tr(R.string.gam_mirror_ask))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { Pattern(pair.left); Pattern(pair.right) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((yes, name) in sides(true to R.string.gam_mirror_yes, false to R.string.gam_mirror_no)) SideButton(tr(name), Modifier.weight(1f)) { onState(state.copy(step = step + 1, mirror = state.mirror + yes)) } }
            }
            else -> {
                Muted(tr(R.string.gam_dots_tap, state.taps.size, task.dots.size)); Field(task, { i -> state.taps.indexOf(i).takeIf { it >= 0 }?.let { "${it + 1}" } }, { if (it in state.taps) Mark.CHOSEN else Mark.NONE }, open = open) { i -> if (i !in state.taps && state.taps.size < task.dots.size) onState(state.copy(taps = state.taps + i)) }
                if (open && state.taps.isNotEmpty()) SideButton(tr(UiR.string.undo)) { onState(state.copy(taps = state.taps.dropLast(1))) }
            }
        }
    }
    private companion object { const val DOT_MS = 1_200L }
}

@Composable
private fun Field(task: DotsTask, number: (Int) -> String?, mark: (Int) -> Mark, dot: Int? = null, open: Boolean, onTap: (Int) -> Unit) = Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    for (r in 0 until task.side) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (c in 0 until task.side) { val i = r * task.side + c
        BoardCell(tr(UiR.string.cell_place, r + 1, c + 1).toString() + if (i == dot) ", " + tr(UiR.string.sign_dot) else "", Modifier.weight(1f).aspectRatio(1f), mark(i), open, onClick = { onTap(i) }) {
            if (i == dot) Box(Modifier.size(28.dp).clip(CircleShape).background(App.colors.accent)); number(i)?.let { Badge(it) }
        }
    } }
}

@Composable
private fun Pattern(cells: Set<Int>) { val ink = App.colors.ink; val line = App.colors.outline
    Canvas(Modifier.size(96.dp, 128.dp)) { val s = size.width / PatternPair.COLUMNS; for (i in 0 until PatternPair.COLUMNS * PatternPair.ROWS) { val at = Offset(i % PatternPair.COLUMNS * s, i / PatternPair.COLUMNS * s); if (i in cells) drawRect(ink, at, Size(s, s)); drawRect(line, at, Size(s, s), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())) } }
}

// ---- sliding blocks ----

class MotionView @Inject constructor() : BoardScreen<MotionTask, MotionState>(MotionBoard) {
    @Composable
    override fun Draw(task: MotionTask, state: MotionState, open: Boolean, review: Boolean, onState: (MotionState) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val best = remember(task, review) { if (review) MotionBoard.solution(task)?.slides.orEmpty() else emptyList() }; var played by rememberSaveable(review) { mutableIntStateOf(0) }
        val slides = if (review) best.take(played) else state.slides; val slabs = remember(task, slides) { MotionBoard.slabs(task, MotionState(slides)) }; val done = MotionBoard.isDone(task, MotionState(slides))
        /** Two slides of one block after each other are one slide. */
        fun slide(at: Int, by: Int) { if (by == 0) return; val last = state.slides.lastOrNull(); onState(MotionState(if (last?.slab == at) state.slides.dropLast(1) + listOfNotNull(Slide(at, last.by + by).takeIf { it.by != 0 }) else state.slides + Slide(at, by))) }
        Words(if (review) tr(R.string.gam_motion_yours, state.slides.size, task.best) else tr(R.string.gam_motion_count, state.slides.size), weight = FontWeight.SemiBold)
        var held by rememberSaveable { mutableStateOf<Int?>(null) }; val c = App.colors
        BoxWithConstraints(Modifier.widthIn(max = 372.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(c.surface).border(2.dp, c.ink, RoundedCornerShape(8.dp))) {
            val cell = maxWidth / MotionTask.SIDE; val px = with(LocalDensity.current) { cell.toPx() }; val out = remember(task) { Animatable(0f) }; val calm = App.calm
            LaunchedEffect(done) { val end = (MotionTask.SIDE - task.ballCol).toFloat(); if (done && !calm) out.animateTo(end, tween(700, easing = LinearEasing)) else out.snapTo(if (done) end else 0f) }
            Canvas(Modifier.fillMaxSize()) { for (i in 1 until MotionTask.SIDE) { drawLine(c.outline.copy(alpha = 0.3f), Offset(i * px, 0f), Offset(i * px, size.height), 1f); drawLine(c.outline.copy(alpha = 0.3f), Offset(0f, i * px), Offset(size.width, i * px), 1f) }
                val y = (task.ballRow + 0.5f) * px; drawLine(c.accent, Offset(size.width - 3.dp.toPx(), y - px / 2), Offset(size.width - 3.dp.toPx(), y + px / 2), 6.dp.toPx()); drawCircle(c.accent, px * 0.32f, Offset((task.ballCol + 0.5f + out.value) * px, y)) }
            for (i in slabs.indices) Block(slabs[i], MotionBoard.room(task, slabs, i), cell, px, i == held, open && !done, i, { held = if (held == i) null else i }) { slide(i, it) }
        }
        val h = held
        if (open && !done) {
            Muted(tr(if (h == null) R.string.gam_motion_hint else R.string.gam_motion_hint_held))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (h != null) { val room = MotionBoard.room(task, slabs, h); val across = slabs[h].across
                    IconAction(if (across) UiR.drawable.ic_back else UiR.drawable.ic_up, tr(if (across) R.string.gam_slide_left else R.string.gam_slide_up), room.first < 0) { slide(h, -1) }; IconAction(if (across) UiR.drawable.ic_next else UiR.drawable.ic_down, tr(if (across) R.string.gam_slide_right else R.string.gam_slide_down), room.last > 0) { slide(h, 1) } }
                SideButton(tr(UiR.string.undo), enabled = state.slides.isNotEmpty()) { onState(MotionState(state.slides.dropLast(1))) }; SideButton(tr(R.string.gam_motion_again), enabled = state.slides.isNotEmpty()) { held = null; onState(MotionState()) }
            }
        }
        if (done && !review) StatusLine(UiR.drawable.ic_tick, tr(R.string.gam_motion_free), c.good)
        if (review) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { SideButton(tr(if (played < best.size) R.string.gam_motion_step else R.string.gam_motion_again)) { played = if (played < best.size) played + 1 else 0 }; Muted("$played/${best.size}") }
    }
}

@Composable
private fun Block(slab: id.psychotez.board.Slab, room: IntRange, cell: Dp, px: Float, held: Boolean, open: Boolean, at: Int, onTap: () -> Unit, onSlide: (Int) -> Unit) {
    var shift by remember(slab) { mutableFloatStateOf(0f) }; val c = App.colors; val shape = RoundedCornerShape(8.dp); val spoken = tr(if (slab.across) R.string.gam_block_across else R.string.gam_block_down, at + 1, slab.row + 1, slab.col + 1).toString()
    val drag = rememberDraggableState { shift = (shift + it).coerceIn(room.first * px, room.last * px) }
    Box(
        Modifier.offset { IntOffset((slab.col * px + if (slab.across) shift else 0f).roundToInt(), (slab.row * px + if (slab.across) 0f else shift).roundToInt()) }.size(if (slab.across) cell * slab.size else cell, if (slab.across) cell else cell * slab.size).padding(3.dp)
            .clip(shape).background(if (held) c.accent else c.inkSoft.copy(alpha = 0.55f)).border(if (held) 3.dp else 1.dp, c.ink, shape)
            .draggable(drag, if (slab.across) Orientation.Horizontal else Orientation.Vertical, enabled = open, onDragStopped = { val by = (shift / px).roundToInt(); shift = 0f; onSlide(by) })
            .clickable(open, role = Role.Button, onClick = onTap).semantics { contentDescription = spoken; selected = held },
    )
}
