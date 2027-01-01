package com.assessforge.proedge.feature.results

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.TrendData
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.MistakeCount
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.ChartBar
import com.assessforge.proedge.ui.ChartCard
import com.assessforge.proedge.ui.ChartPoint
import com.assessforge.proedge.ui.ChartRange
import com.assessforge.proedge.ui.ChartTable
import com.assessforge.proedge.ui.ColumnChart
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LineChart
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RangeChart
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SidesChart
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.letter
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isEmpty
import id.psychotez.engine.Tier
import id.psychotez.interview.learned
import id.psychotez.pack.Runner
import id.psychotez.progress.CheckRow
import id.psychotez.review.Minutes
import id.psychotez.review.Mistake
import id.psychotez.review.Span
import id.psychotez.review.Speed
import id.psychotez.review.WeekCount
import id.psychotez.review.WeekShare
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch

/** Seven days, a month or three months in charts. */
@HiltViewModel
class TrendsModel @Inject constructor(private val saved: SavedStateHandle, private val engine: EngineStore, private val runs: RunStore, private val book: MistakeBook, private val clock: SessionClock) : ViewModel() {
    /** @property weakest the kind of mistake that came most often in the last month */
    data class State(val span: Span, val data: TrendData, val weakest: MistakeCount?)
    private val mutableState = MutableStateFlow<State?>(null); val state: StateFlow<State?> = mutableState.asStateFlow()
    val nothing = MutableStateFlow(false)
    fun load(span: Span = saved.get<String>("span")?.let(Span::valueOf) ?: Span.MONTH) { saved["span"] = span.name; viewModelScope.launch { mutableState.value = State(span, engine.trends(span), book.counts(clock.wall() - MONTH_MS).firstOrNull { it.code != Mistake.OTHER }) } }
    fun drill(of: MistakeCount, lang: Lang, onRun: (String) -> Unit) { viewModelScope.launch { runs.drill(of.skills.take(DRILL_SKILLS), lang)?.let(onRun) ?: run { nothing.value = true } } }
}
internal const val MONTH_MS = 30 * 86_400_000L
/** A drill of six questions has room for at most three kinds. */
internal const val DRILL_SKILLS = 3

@Composable
fun TrendsScreen(go: ResultsNavigation, model: TrendsModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val nothing by model.nothing.collectAsStateWithLifecycle(); val lang = langOf(); LifecycleResumeEffect(Unit) { model.load(); onPauseOrDispose { } }
    ScreenFrame(tr(R.string.trends_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val d = s.data
        CardList(modifier) {
            item(key = "span") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (x in Span.entries) Chip(trCount(R.plurals.trends_days, x.days), x == s.span) { model.load(x) } } }
            if (d.minutes.all { it.minutes == 0 } && d.checks.isEmpty() && d.success.isEmpty()) item(key = "none") { InfoCard { Words(tr(R.string.trends_none)) } }
            item(key = "minutes") { MinutesChart(d, s.span) }
            if (d.checks.isNotEmpty()) item(key = "checks") { ChecksChart(d, s.span) }
            if (d.learned.isNotEmpty()) item(key = "learned") { LearnedChart(d.learned) }
            if (d.success.isNotEmpty()) item(key = "success") { SuccessChart(d.success) }
            if (d.speed.isNotEmpty()) item(key = "speed") { SpeedChart(d.speed) }
            item(key = "next") { NextStep(s, go) { model.drill(it, lang) { run -> go.run(Runner.QUESTIONS, run) } } }
        }
        if (nothing) NothingToDrill { model.nothing.value = false }
    }
}

@Composable
internal fun NothingToDrill(onDismiss: () -> Unit) = AlertDialog(onDismiss, { TextButton(onDismiss) { Words(tr(UiR.string.got_it)) } }, title = { Words(tr(R.string.drill_empty)) }, text = { Words(tr(R.string.drill_empty_text)) })

@Composable
private fun MinutesChart(d: TrendData, span: Span) {
    val all = d.minutes.sumOf { it.minutes }; val active = d.minutes.count { it.minutes > 0 }
    @Composable fun name(m: Minutes) = if (span.byWeek) tr(R.string.trends_week, m.from.brief()).toString() else m.from.brief()
    @Composable fun amount(m: Minutes) = listOfNotNull(trCount(R.plurals.trends_minutes, m.minutes), m.tier?.let { tr(it.label) }).dotted()
    val bars = d.minutes.map { m -> ChartBar(m.minutes.toDouble(), if (span != Span.MONTH || m.from.dayOfWeek == DayOfWeek.MONDAY) (if (span == Span.WEEK) m.from.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, LocalConfiguration.current.locales[0]) else m.from.brief()) else null, listOf(name(m), amount(m)).dotted(), m.tier?.letter) }
    ChartCard(tr(if (span.byWeek) R.string.trends_minutes_week else R.string.trends_minutes_day), tr(R.string.trends_minutes_spoken, all, active, d.minutes.size), ChartTable(listOf(tr(if (span.byWeek) R.string.trends_column_week else R.string.trends_column_day), tr(R.string.trends_column_time)), d.minutes.map { listOf(name(it), amount(it)) }),
        if (span.byWeek) null else tr(R.string.trends_letters, Tier.entries.map { "${it.letter} = ${tr(it.label)}" }.joinToString(", "))) { ColumnChart(bars) }
}

@Composable
private fun ChecksChart(d: TrendData, span: Span) {
    val first = span.from(d.day); fun x(c: CheckRow) = (ChronoUnit.DAYS.between(first, LocalDate.parse(c.dayKey)).toFloat() / (span.days - 1)).coerceIn(0f, 1f)
    val fields = d.checks.groupBy { it.domain }.toSortedMap(); val rows = d.checks.mapNotNull { c -> Shown.of(c)?.let { listOf(tr(c.domain.label), LocalDate.parse(c.dayKey).brief(), it.text()) } }
    val spoken = fields.map { (domain, all) -> listOf(tr(domain.label), all.mapNotNull(Shown::of).last().text()).joinToString(" ") }.joinToString(". ")
    ChartCard(tr(R.string.trends_checks), spoken, ChartTable(listOf(tr(R.string.trends_column_field), tr(R.string.trends_column_day), tr(R.string.trends_column_result)), rows), tr(R.string.trends_checks_text)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for ((domain, all) in fields) Column { Words(tr(domain.label), weight = FontWeight.Medium); RangeChart(all.mapNotNull { c -> Shown.of(c)?.let { ChartRange(x(c), it.value, it.from, it.to, LocalDate.parse(c.dayKey).brief()) } }) } }
    }
}

@Composable
private fun LearnedChart(weeks: List<WeekCount>) = ChartCard(tr(R.string.trends_learned), tr(R.string.trends_learned_spoken, weeks.last().count, weeks.first().count), ChartTable(listOf(tr(R.string.trends_column_week), tr(R.string.trends_column_kinds)), weeks.map { listOf(it.monday.brief(), "${it.count}") }), tr(R.string.trends_learned_text)) {
    ColumnChart(weeks.map { w -> ChartBar(w.count.toDouble(), w.monday.brief(), listOf(tr(R.string.trends_week, w.monday.brief()), trCount(R.plurals.trends_kinds, w.count)).dotted()) })
}

@Composable
private fun SuccessChart(weeks: List<WeekShare>) {
    fun percent(w: WeekShare) = (w.share.value * 100).roundToInt()
    val first = weeks.first().monday; val length = ChronoUnit.DAYS.between(first, weeks.last().monday).coerceAtLeast(1).toFloat()
    ChartCard(tr(R.string.trends_success), tr(R.string.trends_success_spoken, percent(weeks.last()), percent(weeks.first())), ChartTable(listOf(tr(R.string.trends_column_week), tr(R.string.trends_column_right)), weeks.map { listOf(it.monday.brief(), tr(R.string.trends_of, percent(it), it.share.all)) }), tr(R.string.trends_success_text)) {
        LineChart(weeks.map { w -> ChartPoint(ChronoUnit.DAYS.between(first, w.monday) / length, w.share.value * 100, w.monday.brief(), listOf(tr(R.string.trends_week, w.monday.brief()), tr(R.string.trends_of, percent(w), w.share.all)).dotted()) }, 0.0, 100.0, band = Triple(70.0, 80.0, tr(R.string.trends_goal).toString()), axis = { "${it.roundToInt()}%" })
    }
}

/** An index of 0 is the time that a question should take. Nobody can read a logarithm, so the page says it in percent. */
@Composable
private fun pace(index: Double): CharSequence { val p = ((exp(index) - 1) * 100).roundToInt(); return if (p == 0) tr(R.string.trends_on_time) else tr(if (p < 0) R.string.trends_faster else R.string.trends_slower, abs(p)) }

@Composable
private fun SpeedChart(all: List<Speed>) = ChartCard(tr(R.string.trends_speed), all.map { "${tr(it.domain.label)}: ${pace(it.index)}" }.joinToString(". "), ChartTable(listOf(tr(R.string.trends_column_field), tr(R.string.trends_speed), tr(R.string.trends_column_answers)), all.map { listOf(tr(it.domain.label), pace(it.index), "${it.answers}") }), tr(R.string.trends_speed_text), drawn = true) {
    SidesChart(all.map { Triple(tr(it.domain.label), it.index, pace(it.index)) }, tr(R.string.trends_side_fast), tr(R.string.trends_side_slow))
}

/** One step, from what the planner knows. */
@Composable
private fun NextStep(s: TrendsModel.State, go: ResultsNavigation, onDrill: (MistakeCount) -> Unit) {
    val best = s.data.best; val weak = s.weakest; if (s.data.due == 0 && best == null && weak == null) return
    InfoCard(border = App.colors.accent) {
        CardTitle(tr(R.string.trends_next))
        when {
            s.data.due > 0 -> { Words(trCount(R.plurals.trends_due, s.data.due)); MainButton(tr(R.string.trends_due_go), Modifier.fillMaxWidth(), onClick = go::daily) }
            best != null -> { Words(tr(R.string.trends_best, tr(best.label))); MainButton(tr(R.string.trends_best_go), Modifier.fillMaxWidth()) { go.skills(best) } }
            weak != null -> { Words(tr(R.string.trends_weak, tr(weak.code.label))); MainButton(tr(R.string.drill_go), Modifier.fillMaxWidth()) { onDrill(weak) } }
        }
    }
}

@HiltViewModel
class MistakesModel @Inject constructor(private val runs: RunStore, private val book: MistakeBook, private val clock: SessionClock) : ViewModel() {
    private val mutableCounts = MutableStateFlow<List<MistakeCount>?>(null); val counts: StateFlow<List<MistakeCount>?> = mutableCounts.asStateFlow()
    val nothing = MutableStateFlow(false)
    fun load() { viewModelScope.launch { mutableCounts.value = book.counts(clock.wall() - MONTH_MS) } }
    fun drill(of: MistakeCount, lang: Lang, onRun: (String) -> Unit) { viewModelScope.launch { runs.drill(of.skills.take(DRILL_SKILLS), lang)?.let(onRun) ?: run { nothing.value = true } } }
}

/** Kinds of mistakes of the last thirty days. A tap leads to a few questions of the kinds where they happened. */
@Composable
fun MistakesScreen(go: ResultsNavigation, model: MistakesModel = hiltViewModel()) {
    val loaded by model.counts.collectAsStateWithLifecycle(); val nothing by model.nothing.collectAsStateWithLifecycle(); val lang = langOf(); LifecycleResumeEffect(Unit) { model.load(); onPauseOrDispose { } }
    ScreenFrame(tr(UiR.string.mistakes_title), go::back) { modifier ->
        val all = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "about") { Muted(tr(if (all.isEmpty()) R.string.mistakes_none else R.string.mistakes_about)) }
            val most = all.maxOfOrNull { it.n } ?: 1
            for (m in all) item(key = m.code.name) { InfoCard(onClick = { model.drill(m, lang) { go.run(Runner.QUESTIONS, it) } }) {
                MeasureRow(tr(m.code.label), "${m.n}") {
                    CountBar(m.n.toFloat() / most); if (m.hints > 0) Muted(tr(UiR.string.mistakes_guessed, m.hints))
                    Muted(tr(R.string.mistakes_where, m.skills.take(DRILL_SKILLS).map { skillLabel(it) }.joinToString(", ")))
                }
                StatusLine(UiR.drawable.ic_play, tr(R.string.drill_go), App.colors.accent)
            } }
        }
        if (nothing) NothingToDrill { model.nothing.value = false }
    }
}
@Composable
private fun CountBar(share: Float) { val color = App.colors.accent; Canvas(Modifier.fillMaxWidth().height(14.dp)) { val r = CornerRadius(4.dp.toPx()); drawPath(Path().apply { addRoundRect(RoundRect(0f, 0f, size.width * share, size.height, topRightCornerRadius = r, bottomRightCornerRadius = r)) }, color) } }
