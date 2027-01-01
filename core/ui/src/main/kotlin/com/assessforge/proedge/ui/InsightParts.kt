package com.assessforge.proedge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.psychotez.review.Basis
import id.psychotez.review.Finding
import id.psychotez.review.Insight
import id.psychotez.review.KindResult
import id.psychotez.review.SessionPoint
import id.psychotez.review.Stretch
import id.psychotez.review.Timed
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

// The end of every session with right and wrong answers: what to do next, where the time went, and how it changes.

/**
 * All cards of a session, the most useful first.
 * @param onOpen opens one question of [timed]. @param onSkill opens the page of one kind of question
 * @param onPractise starts a few questions of one kind, and calls back when there are none
 */
fun LazyListScope.insightCards(insight: Insight?, timed: List<Timed>, onOpen: (Int) -> Unit, onSkill: ((String) -> Unit)? = null, onPractise: ((String, () -> Unit) -> Unit)? = null, between: LazyListScope.() -> Unit = {}) {
    if (insight != null && insight.findings.isNotEmpty()) item(key = "improve") { ImproveCard(insight, onOpen, onPractise) }
    between()
    if (timed.any { it.millis > 0 }) item(key = "time") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { TimeCard(timed, onOpen) } }
    if (insight == null) return
    if (insight.kinds.isNotEmpty()) item(key = "kinds") { KindsCard(insight.kinds, onSkill) }
    if (insight.course.isNotEmpty()) item(key = "course") { CourseCard(insight.course) }
    if (insight.sessions.isNotEmpty()) item(key = "sessions") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SessionsCard(insight.sessions, insight.basis, insight.sameTest) } }
}

/** One thing to work on, or one that went well, in words. */
class Tip(@param:DrawableRes val icon: Int, val good: Boolean, val fact: CharSequence, val advice: CharSequence)
/** What to work on after a game, a sheet or an inbox. These have no questions to open. */
@Composable
fun TipsCard(tips: List<Tip>) { if (tips.isNotEmpty()) InfoCard(border = App.colors.accent) {
    CardTitle(tr(if (tips.all { it.good }) R.string.insight_fine else R.string.insight_title))
    tips.forEachIndexed { i, t -> if (i > 0) HorizontalDivider(color = App.colors.outline.copy(alpha = 0.4f)); StatusLine(t.icon, t.fact, if (t.good) App.colors.good else App.colors.warn); Words(t.advice) }
} }

/** What one run reached. @property text the value as the table and the picture say it */
class RunValue(val at: Long, val value: Double, val text: String)
/**
 * One number of a run next to the runs before it.
 * @param runs the oldest first, and the last one is this run. @param name what the number is. @param top the end of the scale, if it has one
 */
@Composable
fun RunsCard(runs: List<RunValue>, name: CharSequence, note: CharSequence? = null, title: CharSequence = tr(R.string.sessions_title), top: Double? = null, axis: ((Double) -> String)? = null) {
    if (runs.size < 2) return InfoCard { CardTitle(title); Words(tr(R.string.sessions_first)) }
    ChartCard(title, tr(R.string.runs_spoken, name, runs.size), ChartTable(listOf(tr(R.string.sessions_day), name), days(runs.map { it.at }).zip(runs) { d, r -> listOf(d, r.text) }), note, drawn = true) { RunsLine(runs, name, top, axis) }
}
/** Only the line, for a card that holds more than that. */
@Composable
fun RunsLine(runs: List<RunValue>, name: CharSequence, top: Double? = null, axis: ((Double) -> String)? = null) {
    val days = days(runs.map { it.at }); val most = runs.maxOf { it.value }; val least = runs.minOf { it.value }; val to = top ?: roundTop(most); val from = if (least < 0) -roundTop(-least) else 0.0
    val points = runs.mapIndexed { i, r -> ChartPoint(if (runs.size < 2) 0.5f else i.toFloat() / (runs.size - 1), r.value, days[i], tr(R.string.sessions_one_time, days[i], r.text)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Words(name, weight = FontWeight.SemiBold); if (axis == null) LineChart(points, from, to, height = 120.dp) else LineChart(points, from, to, height = 120.dp, axis = axis) }
}
/** The next round number with a round half. */
private fun roundTop(x: Double): Double { val p = 10.0.pow(floor(log10(x.coerceAtLeast(1.0)))); return listOf(1.0, 2.0, 4.0, 6.0, 8.0, 10.0).map { it * p }.first { it >= x - 1e-9 } }
@Composable
private fun days(at: List<Long>): List<String> { val locale = LocalConfiguration.current.locales[0]; return remember(at, locale) { val f = DateTimeFormatter.ofPattern("d MMM", locale); at.map { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(f) } } }

/** What to work on, with one thing to do for each. */
@Composable
fun ImproveCard(insight: Insight, onOpen: (Int) -> Unit, onPractise: ((String, () -> Unit) -> Unit)?) = InfoCard(border = App.colors.accent) {
    val fine = insight.findings.all { it is Finding.Good || it is Finding.InTime }; var none by rememberSaveable { mutableStateOf(false) }
    CardTitle(tr(if (fine) R.string.insight_fine else R.string.insight_title))
    insight.findings.forEachIndexed { i, f ->
        if (i > 0) HorizontalDivider(color = App.colors.outline.copy(alpha = 0.4f))
        val (icon, color) = when (f) {
            is Finding.Good, Finding.InTime -> R.drawable.ic_tick to App.colors.good; is Finding.Sinks, is Finding.Slow -> R.drawable.ic_clock to App.colors.warn
            is Finding.Basics, is Finding.Weak -> R.drawable.ic_target to App.colors.accent; is Finding.Open -> R.drawable.ic_dash to App.colors.warn; is Finding.Rushed -> R.drawable.ic_warning to App.colors.warn
            is Finding.Fading -> R.drawable.ic_down to App.colors.warn; is Finding.Even -> R.drawable.ic_target to App.colors.accent
        }
        StatusLine(icon, f.fact(), color); Words(f.advice()); if (f.at.isNotEmpty()) Numbers(f.at, onOpen, SHOWN)
        if (f is Finding.Weak && onPractise != null) { MainButton(tr(R.string.insight_practise), Modifier.fillMaxWidth()) { none = false; onPractise(f.skill) { none = true } }; if (none) Muted(tr(R.string.insight_practise_none)) }
    }
    if (insight.few) Muted(trCount(R.plurals.insight_few, insight.answers))
}
private const val SHOWN = 8

@Composable
private fun Finding.fact(): CharSequence = when (this) {
    is Finding.Basics -> tr(R.string.insight_basics, share.right, share.all); is Finding.Weak -> tr(R.string.insight_weak, skillLabel(skill), share.right, share.all); is Finding.Open -> trCount(R.plurals.insight_open, at.size)
    is Finding.Sinks -> trCount(R.plurals.insight_sinks, at.size, at.size, clockText(extra.toLong())); is Finding.Rushed -> trCount(R.plurals.insight_rushed, at.size); is Finding.Fading -> tr(R.string.insight_fading, first.right, first.all, second.right, second.all)
    is Finding.Slow -> tr(R.string.insight_slow, at.size, right); is Finding.Good -> tr(R.string.insight_good, share.right, share.all); is Finding.Even -> tr(R.string.insight_even, share.right, share.all); Finding.InTime -> tr(R.string.insight_time)
}
@Composable
private fun Finding.advice(): CharSequence = when (this) {
    is Finding.Basics -> tr(R.string.insight_basics_do); is Finding.Weak -> tr(R.string.insight_weak_do); is Finding.Open -> tr(if (costs) R.string.insight_open_costs else R.string.insight_open_do)
    is Finding.Sinks -> if (wrong > 0) tr(R.string.insight_sinks_wrong, wrong) else tr(R.string.insight_sinks_right); is Finding.Rushed -> tr(R.string.insight_rushed_do); is Finding.Fading -> tr(R.string.insight_fading_do)
    is Finding.Slow -> tr(R.string.insight_slow_do); is Finding.Good -> tr(R.string.insight_good_do); is Finding.Even -> tr(R.string.insight_even_do); Finding.InTime -> tr(R.string.insight_time_do)
}

/** Each kind of question, the weakest first. The bar is the share of right answers, and the line in it is where it was before. */
@Composable
fun KindsCard(kinds: List<KindResult>, onSkill: ((String) -> Unit)?) = InfoCard {
    var all by rememberSaveable { mutableStateOf(false) }; CardTitle(tr(R.string.kinds_title))
    for (k in if (all || kinds.size <= FIRST + 1) kinds else kinds.take(FIRST)) MeasureRow(skillLabel(k.skill), tr(R.string.kinds_right, k.share.right, k.share.all), if (onSkill == null) Modifier else Modifier.clickable(role = Role.Button) { onSkill(k.skill) }.padding(vertical = 4.dp)) {
        val c = App.colors
        Canvas(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(8.dp)) {
            val r = CornerRadius(4.dp.toPx()); drawRoundRect(c.outline.copy(alpha = 0.25f), cornerRadius = r); if (k.share.right > 0) drawRoundRect(c.accent, size = Size((size.width * k.share.value).toFloat().coerceAtLeast(size.height), size.height), cornerRadius = r)
            k.earlier?.let { e -> val x = (size.width * e.value).toFloat().coerceIn(2.dp.toPx(), size.width - 2.dp.toPx()); drawLine(c.surface, Offset(x, -3.dp.toPx()), Offset(x, size.height + 3.dp.toPx()), 5.dp.toPx()); drawLine(c.ink, Offset(x, -3.dp.toPx()), Offset(x, size.height + 3.dp.toPx()), 2.dp.toPx()) }
        }
        Muted(listOfNotNull(k.target?.let { tr(R.string.kinds_time, clockText(k.seconds.toLong()), clockText(it.toLong())) } ?: tr(R.string.kinds_time_plain, clockText(k.seconds.toLong())), k.earlier?.let { tr(R.string.kinds_before, (it.value * 100).roundToInt()) }).dotted())
    }
    if (!all && kinds.size > FIRST + 1) SideButton(trCount(R.plurals.kinds_more, kinds.size - FIRST), Modifier.fillMaxWidth()) { all = true }
}
private const val FIRST = 6

/** One long session in four parts. */
@Composable
fun CourseCard(parts: List<Stretch>) {
    val bars = parts.map { p -> ChartBar(p.share.value * 100, "${p.from + 1}–${p.to + 1}", tr(R.string.course_one, p.from + 1, p.to + 1, p.share.right, p.share.all, clockText(p.seconds.toLong()))) }
    val table = ChartTable(listOf(tr(R.string.course_part), tr(R.string.course_right), tr(R.string.course_time)), parts.map { p -> listOf("${p.from + 1}–${p.to + 1}", tr(R.string.kinds_right, p.share.right, p.share.all), clockText(p.seconds.toLong())) })
    ChartCard(tr(R.string.course_title), tr(R.string.course_spoken), table, tr(R.string.course_text)) { ColumnChart(bars, height = 120.dp, limit = null, top = 100.0, axis = { "${it.roundToInt()}%" }) }
}

/** This session next to those before it. Two small pictures, because right answers and seconds have nothing in common. */
@Composable
fun SessionsCard(sessions: List<SessionPoint>, basis: Basis, same: Boolean) {
    val note = tr(if (basis == Basis.PLANNED) R.string.sessions_days else if (same) R.string.sessions_same else R.string.sessions_kinds)
    if (sessions.size < 2) return InfoCard { CardTitle(tr(R.string.sessions_title)); Words(tr(R.string.sessions_first)) }
    val days = days(sessions.map { it.at })
    fun place(i: Int) = i.toFloat() / (sessions.size - 1)
    val right = sessions.mapIndexed { i, s -> ChartPoint(place(i), s.share.value * 100, days[i], tr(R.string.sessions_one, days[i], (s.share.value * 100).roundToInt())) }
    val time = sessions.mapIndexed { i, s -> ChartPoint(place(i), s.seconds, days[i], tr(R.string.sessions_one_time, days[i], clockText(s.seconds.roundToInt().toLong()))) }
    val top = remember(sessions) { val most = sessions.maxOf { it.seconds }.coerceAtLeast(4.0); val two = timeSteps(most)[1] * 2; ceil(most / two - 1e-9) * two } // so that the line in the middle has a round time too
    val table = ChartTable(listOf(tr(R.string.sessions_day), tr(R.string.course_right), tr(R.string.course_time)), sessions.mapIndexed { i, s -> listOf(days[i], tr(R.string.kinds_right, s.share.right, s.share.all), clockText(s.seconds.roundToInt().toLong())) })
    ChartCard(tr(R.string.sessions_title), tr(R.string.sessions_spoken, sessions.size), table, note, drawn = true) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Words(tr(R.string.sessions_right), weight = FontWeight.SemiBold); LineChart(right, 0.0, 100.0, height = 120.dp) { "${it.roundToInt()}%" }
            Words(tr(R.string.sessions_time), weight = FontWeight.SemiBold); LineChart(time, 0.0, top, height = 120.dp) { clockText(it.roundToInt().toLong()) }
        }
    }
}
