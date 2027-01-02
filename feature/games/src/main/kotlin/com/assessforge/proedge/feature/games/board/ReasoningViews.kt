package com.assessforge.proedge.feature.games.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.DragLayer
import com.assessforge.proedge.ui.Dragging
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.draggedTo
import com.assessforge.proedge.ui.dropPlace
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.Pick
import com.assessforge.proedge.ui.question.fixed
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.board.Chain
import id.psychotez.board.ChainBoard
import id.psychotez.board.ChainTask
import id.psychotez.board.ChartBoard
import id.psychotez.board.ChartKind
import id.psychotez.board.ChartState
import id.psychotez.board.ChartTask
import id.psychotez.board.LoopBoard
import id.psychotez.board.LoopState
import id.psychotez.board.LoopTask
import id.psychotez.board.Plan
import id.psychotez.board.RoutingBoard
import id.psychotez.board.RoutingTask
import id.psychotez.board.SLOTS
import id.psychotez.board.ScheduleBoard
import id.psychotez.board.ScheduleTask
import id.psychotez.board.Walk
import id.psychotez.board.open
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---- bars and slices ----

/** Six colours that stay apart for people who see red and green alike. Every slice also has its name beside it. */
private val SLICES = listOf(Color(0xFF3B7DD8), Color(0xFFE08A1E), Color(0xFF5BA57B), Color(0xFFB06AB3), Color(0xFF8A8F99), Color(0xFFD1584A))

class ChartView @Inject constructor() : BoardScreen<ChartTask, ChartState>(ChartBoard) {
    @Composable
    override fun Draw(task: ChartTask, state: ChartState, open: Boolean, review: Boolean, onState: (ChartState) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val free = remember(task) { task.open() }; var held by rememberSaveable { mutableIntStateOf(free.first()) }; val shown = ChartBoard.shown(task, state)
        fun set(at: Int, value: Int) = onState(ChartState(state.set + (at to value.coerceIn(0, task.top))))
        val mark = { at: Int -> if (!review || at in task.known) null else ChartBoard.near(task, state, at) }
        if (task.kind == ChartKind.BARS) Bars(task, shown, held, open, mark, { held = it }, ::set) else Slices(task, shown, held.takeIf { open })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in task.names.indices) Chip("${task.names[i]}: " + (if (i in task.known || i in state.set) "${shown[i]}${task.unit}" else "?"), chosen = open && i == held, mark = mark(i)?.let { if (it) Mark.RIGHT else Mark.WRONG } ?: if (open && i == held) Mark.CHOSEN else Mark.NONE, open = open && i in free) { held = i }
        }
        if (open) InfoCard {
            Words("${task.names[held]}: ${state.set[held] ?: "?"}${task.unit}", weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium.tabular())
            val name = task.names[held]
            Slider(shown[held].toFloat(), { set(held, it.roundToInt()) }, Modifier.semantics { contentDescription = name }, valueRange = 0f..task.top.toFloat())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (d in listOf(-10, -1, 1, 10)) SideButton(if (d < 0) "\u2212${-d}" else "+$d", Modifier.weight(1f)) { set(held, shown[held] + d) } }
        }
        if (task.kind == ChartKind.PIE) { val sum = shown.sum(); StatusLine(if (sum == 100) UiR.drawable.ic_check else UiR.drawable.ic_warning, tr(R.string.gam_sum, sum), if (sum == 100) App.colors.good else App.colors.warn) }
        if (review) for (i in free) if (mark(i) == false) StatusLine(UiR.drawable.ic_close, tr(R.string.gam_value_right, task.names[i], "${task.values[i]}${task.unit}"), App.colors.bad)
    }
}

@Composable
private fun Bars(task: ChartTask, shown: List<Int>, held: Int, open: Boolean, right: (Int) -> Boolean?, onHold: (Int) -> Unit, onValue: (Int, Int) -> Unit) = Row(Modifier.fillMaxWidth().height(190.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val set by rememberUpdatedState(onValue); val hold by rememberUpdatedState(onHold)
    for (i in shown.indices) {
        val free = open && i !in task.known; val c = App.colors; val color = when { i in task.known -> c.inkSoft; right(i) == true -> c.good; right(i) == false -> c.bad; else -> c.accent }
        val touch = if (!free) Modifier else Modifier.pointerInput(i) {
            fun at(y: Float) = (task.top * (1 - y / size.height)).roundToInt()
            detectVerticalDragGestures(onDragStart = { hold(i); set(i, at(it.y)) }) { change, _ -> change.consume(); set(i, at(change.position.y)) }
        }.clickable(role = Role.Button) { hold(i) }
        val spoken = "${task.names[i]}: ${shown[i]}"
        Box(Modifier.weight(1f).fillMaxHeight().then(if (free && i == held) Modifier.border(1.dp, c.accent, RoundedCornerShape(6.dp)) else Modifier).then(touch).semantics { contentDescription = spoken }, contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxWidth(0.7f).fillMaxHeight()) {
                val h = size.height * shown[i] / task.top; val at = Offset(0f, size.height - h)
                drawRect(color.copy(alpha = if (i in task.known) 0.7f else 0.85f), at, Size(size.width, h))
                if (free) { drawLine(c.ink, at, at + Offset(size.width, 0f), 3.dp.toPx(), StrokeCap.Round); if (h == 0f) drawRect(c.outline, Offset(0f, size.height * 0.5f), Size(size.width, size.height * 0.5f), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))) }
            }
        }
    }
}

@Composable
private fun Slices(task: ChartTask, shown: List<Int>, held: Int?) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
    val c = App.colors
    Canvas(Modifier.size(150.dp)) {
        var from = -90f; drawCircle(c.outline, style = Stroke(1.dp.toPx()))
        shown.forEachIndexed { i, v -> val sweep = v * 3.6f; drawArc(SLICES[i % SLICES.size], from, sweep, useCenter = true); if (i == held && v > 0) drawArc(c.ink, from, sweep, useCenter = true, style = Stroke(3.dp.toPx())); from += sweep }
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { task.names.forEachIndexed { i, n -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp).background(SLICES[i % SLICES.size])); Words(n, style = MaterialTheme.typography.bodyMedium) } } }
}

// ---- days and tasks ----

class ScheduleView @Inject constructor() : BoardScreen<ScheduleTask, Plan>(ScheduleBoard) {
    @Composable
    override fun Draw(task: ScheduleTask, state: Plan, open: Boolean, review: Boolean, onState: (Plan) -> Unit) {
        var held by rememberSaveable { mutableStateOf<Int?>(null) }; val drag = remember { Dragging() }; val c = App.colors; val shape = RoundedCornerShape(8.dp)
        val broken = if (review) ScheduleBoard.broken(task, state) else emptyList()
        fun put(t: Int, place: Int) { held = null; onState(ScheduleBoard.put(state, t, place)) }
        fun drop(t: Int, place: Any) { if (place is Int) put(t, place) else { held = null; onState(Plan(state.at - t)) } }
        DragLayer(drag, Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoCard { task.ruleTexts.forEachIndexed { i, text -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words("${i + 1}.", weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.tabular()); Words(text, Modifier.weight(1f)); if (review) StatusLine(if (i in broken) UiR.drawable.ic_close else UiR.drawable.ic_tick, "", if (i in broken) c.bad else c.good) } } }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.width(72.dp)); for (s in listOf(R.string.gam_morning, R.string.gam_afternoon)) Words(tr(s), Modifier.weight(1f), c.inkSoft, MaterialTheme.typography.bodyMedium, TextAlign.Center) }
                task.days.forEachIndexed { d, day -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(day, Modifier.width(72.dp), style = MaterialTheme.typography.bodyMedium, weight = FontWeight.SemiBold)
                    for (s in 0 until SLOTS) {
                        val place = d * SLOTS + s; val there = state.at.entries.find { it.value == place }?.key; val hot = held != null || drag.over == place
                        val spoken = "$day, ${tr(if (s == 0) R.string.gam_morning else R.string.gam_afternoon)}: " + (there?.let { task.tasks[it] } ?: tr(UiR.string.field_empty))
                        Box(
                            Modifier.weight(1f).clip(shape).background(if (there != null && there == held) c.accent.copy(alpha = 0.18f) else c.surface).border(if (drag.over == place) 3.dp else if (hot) 2.dp else 1.dp, if (hot) c.accent else c.outline, shape).dropPlace(drag, place)
                                .then(if (there != null) Modifier.draggedTo(drag, there, task.tasks[there], open) { drop(there, it) } else Modifier)
                                .clickable(open, role = Role.Button) { val h = held; if (h != null && h != there) put(h, place) else held = if (h == there) null else there }.semantics(mergeDescendants = true) { contentDescription = spoken }.defaultMinSize(minHeight = 52.dp).padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) { if (there != null) Words(task.tasks[there], style = MaterialTheme.typography.bodyMedium, align = TextAlign.Center, weight = FontWeight.Medium) }
                    }
                } }
            }
            val left = task.tasks.indices.filter { it !in state.at }
            if (open) Muted(tr(if (held == null) R.string.gam_plan_hint else R.string.gam_plan_place))
            if (left.isNotEmpty() || open) FlowRow(Modifier.fillMaxWidth().dropPlace(drag, "pile").defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in left) Chip(task.tasks[t], t == held, open = open, modifier = Modifier.draggedTo(drag, t, task.tasks[t], open) { drop(t, it) }) { held = if (held == t) null else t }
                held?.takeIf { it in state.at }?.let { t -> SideButton(tr(R.string.gam_plan_back)) { drop(t, "pile") } }
            }
            if (review && broken.isNotEmpty()) InfoCard { Words(tr(R.string.gam_plan_right), weight = FontWeight.SemiBold); ScheduleBoard.solution(task)?.at?.entries?.sortedBy { it.value }?.forEach { (t, p) -> Words("${task.days[p / SLOTS]}, ${tr(if (p % SLOTS == 0) R.string.gam_morning else R.string.gam_afternoon)}: ${task.tasks[t]}") } }
        } }
    }
}

// ---- nodes ----

private fun DrawScope.arrow(a: Offset, b: Offset, gap: Float, color: Color, width: Float) {
    val d = (b - a) / (b - a).getDistance(); val from = a + d * gap; val to = b - d * gap; val n = Offset(-d.y, d.x); val head = 9.dp.toPx()
    drawLine(color, from, to, width, StrokeCap.Round); for (s in listOf(-1, 1)) drawLine(color, to, to - d * head + n * (s * head * 0.6f), width, StrokeCap.Round)
}

class ChainView @Inject constructor() : BoardScreen<ChainTask, Chain>(ChainBoard) {
    @Composable
    override fun Draw(task: ChainTask, state: Chain, open: Boolean, review: Boolean, onState: (Chain) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val c = App.colors; val n = task.nodes.size; val right = remember(task) { ChainBoard.solution(task)!! }
        // A little in and out, so that no chain is simply the way round.
        val places = remember(task) { List(n) { i -> val a = 2 * PI * i / n - PI / 2; val r = if (i % 2 == 0) 0.40 else 0.27; Offset((0.5 + r * cos(a)).toFloat(), (0.5 + r * sin(a)).toFloat()) } }
        BoxWithConstraints(Modifier.widthIn(max = 380.dp).fillMaxWidth().height(320.dp)) {
            val w = maxWidth; val h = maxHeight
            Canvas(Modifier.fillMaxWidth().height(h)) {
                fun at(i: Int) = Offset(places[i].x * size.width, places[i].y * size.height)
                state.at.zipWithNext().forEachIndexed { k, (a, b) -> arrow(at(a), at(b), 31.dp.toPx(), if (!review) c.accent else if (right.at.getOrNull(k) == a && right.at.getOrNull(k + 1) == b) c.good else c.bad, 3.dp.toPx()) }
            }
            for (i in 0 until n) {
                val step = state.at.indexOf(i); val label = task.nodes[i].label; val spoken = if (step >= 0) tr(R.string.gam_node_at, label, step + 1).toString() else label
                Box(
                    Modifier.offset(w * places[i].x - 28.dp, h * places[i].y - 28.dp).size(56.dp).clip(CircleShape).background(if (step >= 0) c.accent else c.surface).border(if (i == 0) 4.dp else 1.5.dp, if (i == 0) c.ink else c.outline, CircleShape)
                        .clickable(open, role = Role.Button) { onState(ChainBoard.tap(state, i)) }.semantics(mergeDescendants = true) { contentDescription = spoken; selected = step >= 0 },
                    contentAlignment = Alignment.Center,
                ) { Words(label, color = if (step >= 0) c.onAccent else c.ink, style = MaterialTheme.typography.titleMedium.tabular(), weight = if (i == 0) FontWeight.Bold else FontWeight.SemiBold) }
            }
        }
        Words(state.at.joinToString(" → ") { task.nodes[it].label }, style = MaterialTheme.typography.bodyLarge.tabular(), weight = FontWeight.Medium)
        if (open) Muted(tr(R.string.gam_chain_hint))
    }
}

// ---- rules one by one ----

class RoutingView @Inject constructor() : BoardScreen<RoutingTask, Walk>(RoutingBoard) {
    @Composable
    override fun Draw(task: RoutingTask, state: Walk, open: Boolean, review: Boolean, onState: (Walk) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        InfoCard { for (f in task.facts) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Words(f.name, Modifier.weight(1f), App.colors.inkSoft); Words(f.text, weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.tabular()) } }
        val slip = if (review) RoutingBoard.firstSlip(task, state) else null
        task.rules.forEachIndexed { i, rule ->
            val said = state.steps.getOrNull(i); val now = open && state.exit == null && i == state.steps.size; val c = App.colors
            InfoCard(border = if (now) c.accent else if (i == slip) c.bad else c.outline.copy(alpha = 0.45f)) {
                Words("R${i + 1}. ${rule.text.replaceFirstChar(Char::uppercase)}", weight = if (now || said == true) FontWeight.SemiBold else null); Muted("→ ${rule.exit}")
                if (now) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (i < task.rules.lastIndex) SideButton(tr(R.string.gam_rule_no), Modifier.weight(1f)) { onState(Walk(state.steps + false)) }
                    SideButton(tr(R.string.gam_rule_yes), Modifier.weight(1f)) { onState(Walk(state.steps + true)) }
                }
                if (said != null) StatusLine(if (said) UiR.drawable.ic_check else UiR.drawable.ic_close, tr(if (said) R.string.gam_rule_fits else R.string.gam_rule_fits_not), if (said) c.accent else c.inkSoft)
                if (i == slip) StatusLine(UiR.drawable.ic_warning, tr(if (task.fits(i)) R.string.gam_rule_slip_fits else R.string.gam_rule_slip_not), c.bad)
            }
        }
        if (open && state.steps.isNotEmpty()) SideButton(tr(UiR.string.undo)) { onState(Walk(state.steps.dropLast(1))) }
    }
}

// ---- causes ----

class LoopView @Inject constructor() : BoardScreen<LoopTask, LoopState>(LoopBoard) {
    @Composable
    override fun Draw(task: LoopTask, state: LoopState, open: Boolean, review: Boolean, onState: (LoopState) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val c = App.colors; val n = task.names.size
        val measure = rememberTextMeasurer(); val number = TextStyle(c.ink, fixed(15.dp), FontWeight.Bold)
        // The circle shows how the causes hang together. The signs are set in the list below, where there is room for words.
        Canvas(Modifier.fillMaxWidth().height(170.dp)) {
            val r = size.height * 0.38f; fun at(i: Int): Offset { val a = 2 * PI * i / n - PI / 2; return center + Offset((1.35 * r * cos(a)).toFloat(), (r * sin(a)).toFloat()) }
            for (i in 0 until n) { val color = when { state.plus[i] == null -> c.outline; review -> if (state.plus[i] == task.plus[i]) c.good else c.bad; else -> c.accent }; arrow(at(i), at((i + 1) % n), 20.dp.toPx(), color, 2.5.dp.toPx())
                state.plus[i]?.let { p -> val m = (at(i) + at((i + 1) % n)) / 2f; val out = (m - center).let { it / maxOf(1f, it.getDistance()) } * 16.dp.toPx(); val s = 6.dp.toPx(); drawLine(color, m + out - Offset(s, 0f), m + out + Offset(s, 0f), 3.dp.toPx()); if (p) drawLine(color, m + out - Offset(0f, s), m + out + Offset(0f, s), 3.dp.toPx()) } }
            for (i in 0 until n) drawCircle(c.ink, 14.dp.toPx(), at(i), style = Stroke(2.dp.toPx()))
            for (i in 0 until n) { val t = measure.measure("${i + 1}", number); drawText(t, topLeft = at(i) - Offset(t.size.width / 2f, t.size.height / 2f)) }
        }
        for (i in 0 until n) InfoCard {
            Words("${i + 1} → ${(i + 1) % n + 1}", weight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium.tabular()); Words(task.links[i])
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((plus, name) in listOf(true to R.string.gam_same_way, false to R.string.gam_other_way)) { val chosen = state.plus[i] == plus; Chip(tr(name), chosen, Mark.of(chosen, if (review) task.plus[i] == plus else null), open) { onState(state.copy(plus = state.plus + (i to plus))) } } }
        }
        for ((kind, name) in listOf(true to R.string.gam_reinforcing, false to R.string.gam_balancing)) { val chosen = state.reinforcing == kind; Pick(chosen, Mark.of(chosen, if (review) task.reinforcing == kind else null), several = false, open = open, onClick = { onState(state.copy(reinforcing = kind)) }) { Words(tr(name), Modifier.weight(1f)) } }
    }
}
