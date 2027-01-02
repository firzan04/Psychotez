package com.assessforge.proedge.feature.games.sheet

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.ResultCard
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.RunValue
import com.assessforge.proedge.ui.RunsCard
import com.assessforge.proedge.ui.SaveRun
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Tip
import com.assessforge.proedge.ui.TipsCard
import com.assessforge.proedge.ui.Upright
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.DigitPad
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.progress.EndState
import id.psychotez.sheet.DigitStream
import id.psychotez.sheet.SheetForm
import id.psychotez.sheet.SheetScore
import id.psychotez.sheet.SheetState
import id.psychotez.sheet.SheetTip
import id.psychotez.sheet.Sum
import id.psychotez.sheet.sheetTips
import id.psychotez.sheet.wrongByCarry
import java.text.NumberFormat
import kotlinx.coroutines.delay

/** A column of digits. Two neighbours are added, and only the last digit of the sum is typed. */
@Composable
fun NumberSheetScreen(onLeave: () -> Unit, onResult: (String) -> Unit, model: SheetModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }; val sheet = state.sheet
    LaunchedEffect(state.saved) { if (state.saved) onResult(model.runId) }
    WhileAway(model::left, model::back); BackHandler { leaving = true }; KeepAwake(); Upright()
    if (leaving) LeaveDialog(tr(UiR.string.leave_simulation), { leaving = false }, { leaving = false; model.left(); onLeave() }) { leaving = false; model.finish(EndState.INTERRUPTED) }
    if (sheet == null || state.over) { Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    var moved by remember { mutableStateOf(false) }; val haptics = LocalHapticFeedback.current; val sound = App.access.tones; val tone = remember(sound) { if (!sound) null else runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() }; DisposableEffect(tone) { onDispose { tone?.release() } }
    LaunchedEffect(state.signal) { if (state.signal > 0) { moved = true; tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 180); haptics.performHapticFeedback(HapticFeedbackType.LongPress); delay(400); moved = false } }
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        RunBar(tr(if (state.form.newColumn) R.string.sheet_column else R.string.sheet_interval, sheet.interval + 1, state.intervals), { leaving = true }, progress = sheet.interval.toFloat() / state.intervals, clock = model::remaining)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            NumberColumn(state.form, sheet, model.digits)
            if (moved) Surface(Modifier.align(Alignment.TopCenter).padding(8.dp).semantics { liveRegion = LiveRegionMode.Assertive }, color = App.colors.accent, contentColor = App.colors.onAccent, shape = MaterialTheme.shapes.medium) { Words(tr(if (state.form.newColumn) R.string.sheet_next else R.string.sheet_line), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), weight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge) }
        }
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DigitPad(0..9, height = 72.dp, onDigit = model::type); SideButton(tr(R.string.sheet_undo), Modifier.fillMaxWidth(), enabled = sheet.sums.lastOrNull()?.interval == sheet.interval, onClick = model::undo)
        }
    }
}

/** The pair to add is large and in the middle. Above and below it the column goes on, with the sums that are done. */
@Composable
internal fun NumberColumn(form: SheetForm, s: SheetState, digits: DigitStream) {
    val own = s.sums.filter { it.interval == s.interval }; val a = SheetState.digitAt(form, digits, s.column, s.at); val b = SheetState.digitAt(form, digits, s.column, s.at + 1); val spoken = tr(R.string.sheet_pair, a, b).toString(); val line = App.colors.outline
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        // A printed sheet is worked upwards, so there the next digits stand above the pair.
        for (offset in if (form.upward) 4 downTo -3 else (-3..4)) {
            val i = s.at + offset; val pair = offset == 0 || offset == 1; val size = if (pair) 46.sp else 22.sp; val there = i in 0 until form.digits
            Row(Modifier.width(220.dp).height(if (pair) 56.dp else 30.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)); Words(if (there) "${SheetState.digitAt(form, digits, s.column, i)}" else " ", Modifier.width(60.dp), align = TextAlign.Center, color = if (pair) App.colors.ink else App.colors.inkSoft, weight = if (pair) FontWeight.Bold else null, style = MaterialTheme.typography.bodyLarge.tabular().copy(fontSize = size, lineHeight = size))
                val sum = if (offset < 0) own.getOrNull(own.size + offset)?.takeIf { s.at + offset >= 0 } else null; Words(sum?.typed?.toString() ?: " ", Modifier.weight(1f).padding(start = 24.dp), color = App.colors.accent, style = MaterialTheme.typography.titleMedium.tabular())
            }
            if (offset == (if (form.upward) 1 else 0)) Canvas(Modifier.width(60.dp).height(2.dp)) { drawLine(line, Offset.Zero, Offset(this.size.width, 0f), 2.dp.toPx()) }
        }
    }
}

@Composable
fun NumberSheetResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, model: SheetResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); val r = result; if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    ScreenFrame(r.now.run.pack.title.of(r.now.run.lang), onBack, bottom = { RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { onAgain(r.now.run.pack.id) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) } }) { modifier ->
        val one = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val two = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }; val percent = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 } }; val s = r.now.score; val few = s.perInterval.size < 2
        CardList(modifier) {
            item(key = "chart") { InfoCard { CardTitle(tr(R.string.sheet_chart)); RunFacts(r.now.run.session.endState == EndState.INTERRUPTED, r.now.run.session.timeFactor); if (s.perInterval.isEmpty()) Words(tr(R.string.sheet_none)) else { IntervalChart(s.perInterval, s.speed, s.endurance); Muted(tr(R.string.sheet_chart_text)) } } }
            item(key = "tips") { TipsCard(sheetTips(s, r.now.sums).map { tip -> sheetTip(tip, s, r.now.sums, one, percent) }.ifEmpty { if (s.perInterval.isEmpty()) emptyList() else listOf(Tip(UiR.drawable.ic_tick, true, tr(R.string.tip_sheet_good), tr(R.string.tip_sheet_good_do))) }) }
            item(key = "numbers") { ResultCard {
                Fact(tr(R.string.sheet_speed), if (s.perInterval.isEmpty()) "–" else one.format(s.speed), tr(R.string.sheet_speed_text)); Fact(tr(R.string.sheet_accuracy), s.accuracy?.let(percent::format) ?: "–", tr(R.string.sheet_accuracy_text, r.now.right, r.now.sums.size))
                Fact(tr(R.string.sheet_steadiness), if (few) "–" else two.format(s.steadiness), tr(R.string.sheet_steadiness_text)); Fact(tr(R.string.sheet_endurance), if (few) "–" else (if (s.endurance > 0) "+" else "") + one.format(s.endurance + 0.0), tr(R.string.sheet_endurance_text)); Fact(tr(R.string.sheet_corrected), "${s.corrected}"); Muted(tr(R.string.sheet_formulas))
            } }
            if (s.perInterval.isNotEmpty()) item(key = "before") { RunsCard((r.before.reversed() + r.now).map { b -> RunValue(b.run.run.startedAt, b.score.speed, tr(R.string.sheet_before_line, one.format(b.score.speed), b.score.accuracy?.let(percent::format) ?: "–").toString()) }, tr(R.string.sheet_before_name), tr(R.string.sheet_before_text), tr(R.string.sheet_before)) }
            item(key = "away") { AwayCard(r.now.run.away.map { null to it.second }) }; item(key = "note") { NoteCard(r.now.run.run.note.orEmpty(), model::note) }
            item(key = "files") { SaveRun(r.now.run.run.runId) }
        }
    }
}

@Composable
private fun sheetTip(tip: SheetTip, s: SheetScore, sums: List<Sum>, one: NumberFormat, percent: NumberFormat): Tip = when (tip) {
    SheetTip.CARRY -> {
        val (over, under) = wrongByCarry(sums); fun share(x: Pair<Int, Int>) = percent.format(if (x.second == 0) 0.0 else x.first.toDouble() / x.second)
        Tip(UiR.drawable.ic_target, false, tr(R.string.tip_carry, share(over), share(under)), tr(R.string.tip_carry_do))
    }
    SheetTip.WRONG -> Tip(UiR.drawable.ic_warning, false, tr(R.string.tip_wrong_sums, sums.count { !it.right }, sums.size), tr(R.string.tip_wrong_sums_do))
    SheetTip.SLOWER -> Tip(UiR.drawable.ic_down, false, tr(R.string.tip_sheet_slower, one.format(-s.endurance)), tr(R.string.tip_sheet_slower_do))
    SheetTip.UNEVEN -> Tip(UiR.drawable.ic_clock, false, tr(R.string.tip_uneven, s.perInterval.min(), s.perInterval.max()), tr(R.string.tip_uneven_do))
}

/** One point for each interval, joined by a line, and the straight trend line dashed behind it. */
@Composable
internal fun IntervalChart(values: List<Int>, mean: Double, change: Double) {
    val ink = App.colors.accent; val soft = App.colors.outline; val measure = rememberTextMeasurer(); val style = MaterialTheme.typography.bodyMedium.tabular().copy(color = App.colors.inkSoft); val ground = App.colors.surface
    val low = (values.min() - 2).coerceAtLeast(0); val high = (values.max() + 2).coerceAtLeast(low + 4); val spoken = tr(R.string.sheet_chart_spoken, values.size, values.min(), values.max(), values.joinToString(", ")).toString()
    Canvas(Modifier.fillMaxWidth().height(200.dp).clearAndSetSemantics { contentDescription = spoken }) {
        val left = measure.measure("$high", style).size.width + 8.dp.toPx(); val bottom = size.height - 22.dp.toPx(); val top = 8.dp.toPx(); val right = size.width - 8.dp.toPx()
        fun x(i: Int) = if (values.size == 1) (left + right) / 2 else left + (right - left) * i / (values.size - 1)
        fun y(v: Double) = bottom - (bottom - top) * ((v - low) / (high - low)).toFloat()
        for (v in listOf(low, (low + high) / 2, high)) { drawLine(soft.copy(alpha = 0.35f), Offset(left, y(v.toDouble())), Offset(right, y(v.toDouble())), 1.dp.toPx()); val t = measure.measure("$v", style); drawText(t, topLeft = Offset(left - 8.dp.toPx() - t.size.width, y(v.toDouble()) - t.size.height / 2)) }
        for (i in setOf(0, values.lastIndex)) { val t = measure.measure("${i + 1}", style); drawText(t, topLeft = Offset((x(i) - t.size.width / 2).coerceIn(left, size.width - t.size.width), bottom + 4.dp.toPx())) }
        if (values.size > 1) drawLine(soft, Offset(x(0), y(mean - change / 2)), Offset(x(values.lastIndex), y(mean + change / 2)), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
        for (i in 1 until values.size) drawLine(ink, Offset(x(i - 1), y(values[i - 1].toDouble())), Offset(x(i), y(values[i].toDouble())), 2.dp.toPx(), StrokeCap.Round)
        val dot = (if (values.size > 25) 2.5f else 4f).dp.toPx(); for ((i, v) in values.withIndex()) { drawCircle(ground, dot + 1.5.dp.toPx(), Offset(x(i), y(v.toDouble()))); drawCircle(ink, dot, Offset(x(i), y(v.toDouble()))) }
    }
}
