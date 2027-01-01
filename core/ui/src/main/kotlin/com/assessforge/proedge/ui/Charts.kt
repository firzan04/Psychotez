package com.assessforge.proedge.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// Charts are drawn here with the ten colours of the app. Each has one scale, a sentence for the screen reader and the
// same numbers as a table. Nothing is told by colour alone.

/** The numbers of a chart. [head] names the columns. */
class ChartTable(val head: List<CharSequence>, val rows: List<List<CharSequence>>)

/**
 * A chart with its title, its sentence and its table.
 * @param drawn false shows only the table, because fewer than three points make no picture
 * @param above and [below] stand outside of the picture, so that the screen reader and a finger can reach them
 */
@Composable
fun ChartCard(title: CharSequence, sentence: CharSequence, table: ChartTable, note: CharSequence? = null, drawn: Boolean = table.rows.size >= LEAST, above: @Composable () -> Unit = {}, below: @Composable () -> Unit = {}, chart: @Composable () -> Unit) = InfoCard {
    val context = LocalContext.current; val reader = remember(context) { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    var open by rememberSaveable { mutableStateOf(reader) }
    CardTitle(title); above(); if (note != null) Muted(note)
    if (drawn) Box(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.clearAndSetSemantics { contentDescription = sentence.toString() }) { chart() }; if (drawn) below()
    if (!drawn || open) TableView(table)
    if (drawn) SideButton(tr(if (open) R.string.chart_hide else R.string.chart_table)) { open = !open }
}
private const val LEAST = 3

@Composable
private fun TableView(t: ChartTable) = Column(Modifier.fillMaxWidth()) {
    val style = MaterialTheme.typography.bodyMedium.tabular()
    @Composable fun line(cells: List<CharSequence>, head: Boolean) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, c -> Words(c, Modifier.weight(1f), color = if (head) App.colors.inkSoft else App.colors.ink, style = style, weight = if (head) FontWeight.SemiBold else null, align = if (i == 0) TextAlign.Start else TextAlign.End) }
    }
    line(t.head, true); HorizontalDivider(color = App.colors.outline)
    for (r in t.rows) { Box(Modifier.height(4.dp)); line(r, false) }
}

/** One column. @property label below it, if there is room. @property mark a short sign on top. @property spoken what a tap on it says. @property strong it needs attention and has a [mark] for that */
class ChartBar(val value: Double, val label: String?, val spoken: CharSequence, val mark: String? = null, val strong: Boolean = false)

/**
 * Columns that stand on zero. A tap says what one of them means.
 * @param limit a value to compare with, and its name
 * @param top the end of the scale, where the columns themselves do not say it, such as 100 percent
 */
@Composable
fun ColumnChart(bars: List<ChartBar>, modifier: Modifier = Modifier, height: Dp = 150.dp, limit: Pair<Double, String>? = null, top: Double? = null, axis: (Double) -> String = ::plain) {
    var picked by remember(bars.size) { mutableIntStateOf(bars.lastIndex) }; val kit = kit(); val s = remember(bars, limit) { top?.let { Scale(it, listOf(0.0, it / 2, it)) } ?: scale(maxOf(bars.maxOf { it.value }, limit?.first ?: 0.0)) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        bars.getOrNull(picked)?.let { Words(it.spoken, weight = FontWeight.Medium) }
        Canvas(Modifier.fillMaxWidth().height(height * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).pointerInput(bars) { detectTapGestures { at -> val p = plot(size.width.toFloat(), size.height.toFloat(), kit, s.steps.map(axis)); picked = ((at.x - p.left) / (p.width / bars.size)).toInt().coerceIn(0, bars.lastIndex) } }) {
            val p = plot(size.width, size.height, kit, s.steps.map(axis)); fun y(v: Double) = p.bottom - (v / s.top * p.height).toFloat()
            grid(kit, p, s.steps.map { axis(it) to y(it) })
            val slot = p.width / bars.size; val wide = minOf(slot - minOf(2.dp.toPx(), slot * 0.25f), 24.dp.toPx())
            bars.forEachIndexed { i, b ->
                val x = p.left + slot * i + (slot - wide) / 2; val color = if (b.strong) kit.c.warn else kit.c.accent
                if (b.value > 0) column(Rect(x, minOf(y(b.value), p.bottom - 1.dp.toPx()), x + wide, p.bottom), if (i == picked) color else color.copy(alpha = 0.72f))
                b.mark?.let { m -> val t = kit.measure(m, bold = true, room = slot); drawText(t, topLeft = Offset((x + wide / 2 - t.size.width / 2).coerceIn(0f, size.width - t.size.width), (y(b.value) - t.size.height - 1.dp.toPx()).coerceAtLeast(0f))) }
            }
            limit?.let { (v, name) -> val t = kit.measure(name); drawLine(kit.c.inkSoft, Offset(p.left, y(v)), Offset(p.right, y(v)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))); val at = Offset(p.right - t.size.width, y(v) - t.size.height); drawRect(kit.c.surface.copy(alpha = 0.85f), at, Size(t.size.width.toFloat(), t.size.height.toFloat())); drawText(t, topLeft = at) }
            under(kit, p, bars.mapIndexed { i, b -> b.label to p.left + slot * (i + 0.5f) })
        }
    }
}

/** What came out of one question. */
enum class Outcome { RIGHT, WRONG, EMPTY, NONE }
/** One question in a picture of times. @property target the seconds that it should take, or null. @property spoken what a tap on it says */
class TimeBar(val number: Int, val seconds: Double, val target: Int?, val outcome: Outcome, val spoken: CharSequence) { val long get() = target != null && seconds >= 2 * target }

/** The top of the picture. One very long answer would press all others flat, so it is cut and gets an arrow. */
internal fun timeTop(bars: List<TimeBar>): Double {
    val most = bars.maxOf { it.seconds }; val middle = bars.map { it.seconds }.sorted().let { it[it.size / 2] }
    return maxOf(most.coerceAtMost(maxOf(3.0 * (bars.maxOfOrNull { it.target ?: 0 } ?: 0), 4 * middle)), (bars.maxOfOrNull { it.target ?: 0 } ?: 0) * 1.15, 4.0)
}
/** At most four lines at times that people think in. */
internal fun timeSteps(top: Double): List<Double> { val step = listOf(1, 2, 5, 10, 15, 20, 30, 60, 90, 120, 180, 300, 600, 900, 1800, 3600).firstOrNull { it * 4 >= top } ?: ceil(top / 4).toInt(); return (0..4).map { it * step.toDouble() }.filter { it <= top + 1e-9 } }

/**
 * The time of each question in order. A short line across a bar is its target, and a sign below it says how the answer was.
 * A long session gets several rows with one scale, so that each bar stays wide enough to be seen and touched.
 * @param picked the bar that the line below the picture speaks about
 * @param millis the values are thousandths of a second, as in games of reaction
 */
@Composable
fun TimeChart(bars: List<TimeBar>, picked: Int, modifier: Modifier = Modifier, millis: Boolean = false, onPick: (Int) -> Unit) = Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val top = remember(bars) { timeTop(bars) }; val rows = (bars.size + ROW - 1) / ROW; val size = (bars.size + rows - 1) / rows
    bars.chunked(size).forEachIndexed { i, row -> TimeRow(row, size, top, picked - i * size, if (rows == 1) 170.dp else 130.dp, millis) { onPick(i * size + it) } }
}
private const val ROW = 40

@Composable
private fun TimeRow(bars: List<TimeBar>, places: Int, top: Double, picked: Int, height: Dp, millis: Boolean, onPick: (Int) -> Unit) {
    val kit = kit(); val steps = remember(top) { if (millis) scale(top).steps.filter { it <= top } else timeSteps(top) }; val names = steps.map { if (millis) plain(it) else clockText(it.toLong()) }; val signs = bars.any { it.outcome != Outcome.NONE }
    Canvas(Modifier.fillMaxWidth().height(height * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).pointerInput(bars) { detectTapGestures { at -> val p = plot(size.width.toFloat(), size.height.toFloat(), kit, names); onPick(((at.x - p.left) / (p.width / places)).toInt().coerceIn(0, bars.lastIndex)) } }) {
        val whole = plot(size.width, size.height, kit, names); val row = if (signs) 14.dp.toPx() else 0f; val p = Rect(whole.left, whole.top, whole.right, whole.bottom - row); fun y(v: Double) = p.bottom - (minOf(v, top) / top * p.height).toFloat()
        grid(kit, p, steps.mapIndexed { i, x -> names[i] to y(x) })
        val slot = p.width / places; val wide = minOf(slot - minOf(2.dp.toPx(), slot * 0.25f), 24.dp.toPx())
        bars.forEachIndexed { i, b ->
            val x = p.left + slot * i + (slot - wide) / 2; val middle = x + wide / 2; val color = if (b.long) kit.c.warn else kit.c.accent
            if (b.seconds > 0) column(Rect(x, minOf(y(b.seconds), p.bottom - 1.dp.toPx()), x + wide, p.bottom), if (i == picked) color else color.copy(alpha = 0.6f))
            if (b.seconds > top * 1.001) { val r = minOf(slot * 0.5f, 5.dp.toPx()); drawPath(Path().apply { moveTo(middle - r, p.top - 2.dp.toPx()); lineTo(middle + r, p.top - 2.dp.toPx()); lineTo(middle, p.top - 2.dp.toPx() - r * 1.3f); close() }, kit.c.ink) }
            b.target?.let { t -> val line = y(t.toDouble()); drawLine(kit.c.surface, Offset(p.left + slot * i, line), Offset(p.left + slot * (i + 1), line), 4.dp.toPx()); drawLine(kit.c.ink, Offset(p.left + slot * i, line), Offset(p.left + slot * (i + 1), line), 2.dp.toPx()) }
            sign(b.outcome, Offset(middle, p.bottom + row / 2 + 1.dp.toPx()), minOf(slot * 0.38f, 4.dp.toPx()), kit.c)
        }
        under(kit, whole, bars.mapIndexed { i, b -> (if (i == 0 || b.number % 5 == 0) "${b.number}" else null) to p.left + slot * (i + 0.5f) })
    }
}
/** A tick, a cross or an open ring. The shape says it, the colour only helps. */
internal fun DrawScope.sign(o: Outcome, at: Offset, r: Float, c: AppColors) {
    val w = (r * 0.55f).coerceAtLeast(1.5.dp.toPx())
    when (o) {
        Outcome.RIGHT -> drawPath(Path().apply { moveTo(at.x - r, at.y + r * 0.1f); lineTo(at.x - r * 0.25f, at.y + r * 0.8f); lineTo(at.x + r, at.y - r * 0.75f) }, c.good, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        Outcome.WRONG -> { drawLine(c.bad, at - Offset(r, r) * 0.85f, at + Offset(r, r) * 0.85f, w, StrokeCap.Round); drawLine(c.bad, at + Offset(-r, r) * 0.85f, at + Offset(r, -r) * 0.85f, w, StrokeCap.Round) }
        Outcome.EMPTY -> drawCircle(c.inkSoft, r * 0.85f, at, style = Stroke(w * 0.85f))
        Outcome.NONE -> Unit
    }
}

/** A point of a line. @property x from 0 to 1 */
class ChartPoint(val x: Float, val value: Double, val label: String?, val spoken: CharSequence)

/** @param from and [to] the ends of the scale. @param band a stretch that is meant to be reached, and its name */
@Composable
fun LineChart(points: List<ChartPoint>, from: Double, to: Double, modifier: Modifier = Modifier, height: Dp = 150.dp, band: Triple<Double, Double, String>? = null, axis: (Double) -> String = ::plain) {
    var picked by remember(points.size) { mutableIntStateOf(points.lastIndex) }; val kit = kit(); val steps = listOf(from, (from + to) / 2, to)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        points.getOrNull(picked)?.let { Words(it.spoken, weight = FontWeight.Medium) }
        Canvas(Modifier.fillMaxWidth().height(height * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).pointerInput(points) { detectTapGestures { at -> val p = plot(size.width.toFloat(), size.height.toFloat(), kit, steps.map(axis)); picked = points.indices.minBy { abs(along(p, points[it].x, kit) - at.x) } } }) {
            val p = plot(size.width, size.height, kit, steps.map(axis)); fun y(v: Double) = p.bottom - ((v.coerceIn(from, to) - from) / (to - from) * p.height).toFloat()
            band?.let { (a, b, name) -> drawRect(kit.c.good.copy(alpha = 0.16f), Offset(p.left, y(b)), Size(p.width, y(a) - y(b))); val t = kit.measure(name); drawText(t, topLeft = Offset(p.left + 4.dp.toPx(), y(b) - t.size.height)) }
            grid(kit, p, steps.map { axis(it) to y(it) })
            val line = Path().apply { points.forEachIndexed { i, q -> val at = Offset(along(p, q.x, kit), y(q.value)); if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }
            drawPath(line, kit.c.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            points.forEachIndexed { i, q -> val at = Offset(along(p, q.x, kit), y(q.value)); drawCircle(kit.c.surface, 6.dp.toPx(), at); drawCircle(kit.c.accent, if (i == picked) 5.dp.toPx() else 4.dp.toPx(), at) }
            under(kit, p, points.map { it.label to along(p, it.x, kit) })
        }
    }
}

/** A result with the range that it lies in. @property x from 0 to 1 */
class ChartRange(val x: Float, val value: Double, val from: Double, val to: Double, val label: String?)

/** Results from 0 to 100, one after the other. Their ranges say whether two of them really differ. */
@Composable
fun RangeChart(ranges: List<ChartRange>, modifier: Modifier = Modifier, height: Dp = 120.dp) {
    val kit = kit(); val steps = listOf(0.0, 50.0, 100.0)
    Canvas(modifier.fillMaxWidth().height(height * LocalDensity.current.fontScale.coerceIn(1f, 1.5f))) {
        val p = plot(size.width, size.height, kit, steps.map(::plain)); fun y(v: Double) = p.bottom - (v / 100 * p.height).toFloat()
        grid(kit, p, steps.map { plain(it) to y(it) })
        for (r in ranges) { val x = along(p, r.x, kit); drawLine(kit.c.accent.copy(alpha = 0.55f), Offset(x, y(r.from)), Offset(x, y(r.to)), 4.dp.toPx(), StrokeCap.Round); drawCircle(kit.c.surface, 7.dp.toPx(), Offset(x, y(r.value))); drawCircle(kit.c.accent, 5.dp.toPx(), Offset(x, y(r.value))) }
        under(kit, p, ranges.map { it.label to along(p, it.x, kit) })
    }
}

/** Bars to both sides of a middle line. [left] and [right] say what the sides mean. */
@Composable
fun SidesChart(rows: List<Triple<CharSequence, Double, CharSequence>>, left: CharSequence, right: CharSequence, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val c = App.colors; val most = rows.maxOf { abs(it.second) }.coerceAtLeast(0.1)
    Row { Muted(left, Modifier.weight(1f)); Words(right, Modifier.weight(1f), color = c.inkSoft, align = TextAlign.End, style = MaterialTheme.typography.bodyMedium) }
    for ((name, value, text) in rows) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words(name, Modifier.weight(1f)); Words(text, weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium.tabular()) }
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val mid = size.width / 2; val end = mid + (value / most * (mid - 2.dp.toPx())).toFloat(); val r = CornerRadius(4.dp.toPx())
            drawLine(c.outline.copy(alpha = 0.4f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
            if (abs(end - mid) >= 1) drawPath(Path().apply { addRoundRect(if (end > mid) RoundRect(mid, 0f, end, size.height, topRightCornerRadius = r, bottomRightCornerRadius = r) else RoundRect(end, 0f, mid, size.height, topLeftCornerRadius = r, bottomLeftCornerRadius = r)) }, c.accent)
            drawLine(c.ink, Offset(mid, 0f), Offset(mid, size.height), 1.5.dp.toPx())
        }
    }
}

// ---- what all charts share ----
private class Kit(val c: AppColors, val measurer: TextMeasurer, val style: TextStyle) {
    /** @param room signs side by side get smaller before they touch. The table has them too */
    fun measure(text: String, bold: Boolean = false, room: Float? = null): TextLayoutResult {
        val s = if (bold) style.copy(color = c.ink, fontWeight = FontWeight.Bold) else style; val t = measurer.measure(text, s, maxLines = 1)
        return if (room == null || t.size.width <= room) t else measurer.measure(text, s.copy(fontSize = s.fontSize * (room / t.size.width).coerceAtLeast(0.4f)), maxLines = 1)
    }
    val line get() = measure("0").size.height.toFloat()
}
@Composable
private fun kit() = Kit(App.colors, rememberTextMeasurer(), MaterialTheme.typography.bodyMedium.tabular().copy(color = App.colors.inkSoft, fontSize = MaterialTheme.typography.bodyMedium.fontSize * 0.86f, lineHeight = MaterialTheme.typography.bodyMedium.fontSize))

/** The place of the marks: to the right of the numbers, above the names. */
private fun plot(width: Float, height: Float, kit: Kit, numbers: List<String>): Rect { val line = kit.line; return Rect(numbers.maxOf { kit.measure(it).size.width } + line * 0.5f, line * 1.15f, width, height - line * 1.25f) }
/** Points keep away from the edges, so that none is cut in half. */
private fun along(p: Rect, x: Float, kit: Kit): Float { val pad = kit.line * 0.6f; return p.left + pad + (p.width - 2 * pad) * x }

private fun DrawScope.grid(kit: Kit, p: Rect, steps: List<Pair<String, Float>>) { for ((name, y) in steps) {
    drawLine(kit.c.outline.copy(alpha = if (y == p.bottom) 0.8f else 0.3f), Offset(p.left, y), Offset(p.right, y), 1.dp.toPx())
    val t = kit.measure(name); drawText(t, topLeft = Offset(p.left - kit.line * 0.5f - t.size.width, (y - t.size.height / 2).coerceIn(0f, size.height - t.size.height)))
} }
private fun DrawScope.column(r: Rect, color: Color) { val round = CornerRadius(minOf(4.dp.toPx(), r.width / 2, r.height)); drawPath(Path().apply { addRoundRect(RoundRect(r, topLeft = round, topRight = round)) }, color) }
/** Names below the marks. One that would touch its neighbour is left out. */
private fun DrawScope.under(kit: Kit, p: Rect, names: List<Pair<String?, Float>>) { var free = 0f; for ((name, x) in names) {
    val t = kit.measure(name ?: continue); val at = (x - t.size.width / 2).coerceIn(0f, size.width - t.size.width); if (at < free) continue
    drawText(t, topLeft = Offset(at, p.bottom + kit.line * 0.2f)); free = at + t.size.width + kit.line * 0.4f
} }

private class Scale(val top: Double, val steps: List<Double>)
/** At most four steps with round numbers. */
private fun scale(most: Double): Scale {
    val m = most.coerceAtLeast(1.0); val raw = m / 4; val p = 10.0.pow(floor(log10(raw))); val step = listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { it >= raw - 1e-9 }; val n = ceil(m / step - 1e-9).toInt()
    return Scale(n * step, (0..n).map { it * step })
}
private fun plain(x: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(x)
