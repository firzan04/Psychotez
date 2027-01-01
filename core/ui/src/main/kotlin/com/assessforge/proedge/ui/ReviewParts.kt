package com.assessforge.proedge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.dashed
import id.psychotez.review.Change
import id.psychotez.review.Mistake
import id.psychotez.review.Pace
import id.psychotez.review.Share
import id.psychotez.review.Tag
import id.psychotez.review.Timed
import java.text.NumberFormat
import kotlin.math.abs

// What every result says about itself: compared with the last time, where the time went, and what went wrong.

val Mistake.label: Int get() = when (this) {
    Mistake.EARLY_DOMINO_CARRYOVER -> R.string.mistake_early; Mistake.WRONG_ROW_OR_YEAR -> R.string.mistake_row; Mistake.IGNORED_FIRST_MATCH_RULE -> R.string.mistake_first; Mistake.FALSE_VS_CANNOT_SAY -> R.string.mistake_false
    Mistake.MIRROR_VS_ROTATION -> R.string.mistake_mirror; Mistake.PAPER_FOLD_AXIS_ERROR -> R.string.mistake_fold; Mistake.DIARY_OVERLAP_MISS -> R.string.mistake_diary; Mistake.REVERSE_ITEM_MISREAD -> R.string.mistake_reverse
    Mistake.ARITHMETIC_SLIP -> R.string.mistake_slip; Mistake.LOGIC_CONVERSE_FALLACY -> R.string.mistake_converse; Mistake.TIMEOUT_PER_QUESTION -> R.string.mistake_timeout; Mistake.AON_BLIND_GUESS_PENALTY -> R.string.mistake_guess; Mistake.OTHER -> R.string.mistake_other
}

/** The same test the time before. @param before when that was */
@Composable
fun CompareCard(change: Change, now: Share, before: CharSequence) = InfoCard {
    CardTitle(tr(R.string.compare_title)); Muted(before)
    val points = abs(change.points)
    val (icon, color) = if (change.points == 0) R.drawable.ic_dash to App.colors.inkSoft else if (!change.clear) (if (change.points > 0) R.drawable.ic_up else R.drawable.ic_down) to App.colors.inkSoft else if (change.points > 0) R.drawable.ic_up to App.colors.good else R.drawable.ic_down to App.colors.warn
    StatusLine(icon, if (points == 0) tr(R.string.compare_same) else trCount(if (change.points > 0) R.plurals.compare_better else R.plurals.compare_worse, points), color)
    if (points != 0) Words(if (change.clear) tr(R.string.compare_clear) else trCount(R.plurals.compare_chance, now.all))
    change.seconds?.let { s -> Muted(if (s == 0) tr(R.string.compare_time_same) else trCount(if (s < 0) R.plurals.compare_faster else R.plurals.compare_slower, abs(s))) }
}

/** Where the time went. @param onOpen opens one question of [timed] */
@Composable
fun TimeCard(timed: List<Timed>, onOpen: (Int) -> Unit) {
    val known = timed.filter { it.ratio != null }; if (known.isEmpty()) return
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val sinks = known.filter { it.sink }
    @Composable fun line(t: Timed) = tr(R.string.time_one, t.at + 1, clockText(t.millis / 1000), clockText(t.target!!.toLong()))
    val bars = known.map { t -> ChartBar(minOf(t.ratio!!, HIGHEST), if (t.at == 0 || (t.at + 1) % 5 == 0) "${t.at + 1}" else null, line(t), "${t.at + 1}".takeIf { t.sink }, t.sink) }
    val table = ChartTable(listOf(tr(R.string.time_question), tr(R.string.time_used), tr(R.string.time_target)), known.map { t -> listOf("${t.at + 1}", clockText(t.millis / 1000), clockText(t.target!!.toLong())) })
    ChartCard(tr(R.string.time_title), if (sinks.isEmpty()) tr(R.string.time_spoken_none) else trCount(R.plurals.time_spoken, sinks.size), table, tr(R.string.time_text)) { ColumnChart(bars, limit = 1.0 to tr(R.string.time_limit).toString(), axis = { "${format.format(it)}×" }) }
    InfoCard {
        if (sinks.isNotEmpty()) { StatusLine(R.drawable.ic_clock, tr(R.string.time_sinks), App.colors.warn); Numbers(sinks.map { it.at }, onOpen) }
        var open by rememberSaveable { mutableStateOf<Pace?>(null) }; val cells = known.groupBy { it.pace }
        for ((first, second) in listOf(Pace.SECURE to Pace.SLOW, Pace.HASTY to Pace.NOT_YET)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in listOf(first, second)) PaceCell(p, cells[p].orEmpty().size, p == open, Modifier.weight(1f).fillMaxHeight()) { open = p.takeIf { it != open } }
        }
        open?.let { p -> Words(tr(p.label), weight = FontWeight.SemiBold); Muted(tr(p.about)); Numbers(cells[p].orEmpty().map { it.at }, onOpen) }
    }
}
private const val HIGHEST = 4.0
private val Pace.label: Int get() = when (this) { Pace.SECURE -> R.string.pace_secure; Pace.SLOW -> R.string.pace_slow; Pace.HASTY -> R.string.pace_hasty; Pace.NOT_YET -> R.string.pace_not_yet }
private val Pace.about: Int get() = when (this) { Pace.SECURE -> R.string.pace_secure_text; Pace.SLOW -> R.string.pace_slow_text; Pace.HASTY -> R.string.pace_hasty_text; Pace.NOT_YET -> R.string.pace_not_yet_text }

@Composable
private fun PaceCell(p: Pace, n: Int, open: Boolean, modifier: Modifier, onTap: () -> Unit) = Surface(
    modifier.toggleable(open, n > 0, Role.Button) { onTap() }, RoundedCornerShape(12.dp), App.colors.background, App.colors.ink, border = BorderStroke(if (open) 2.dp else 1.dp, if (open) App.colors.accent else App.colors.outline.copy(alpha = 0.45f)),
) { Column(Modifier.defaultMinSize(minHeight = 64.dp).padding(12.dp)) {
    val (icon, color) = when (p) { Pace.SECURE -> R.drawable.ic_tick to App.colors.good; Pace.SLOW -> R.drawable.ic_clock to App.colors.warn; Pace.HASTY -> R.drawable.ic_warning to App.colors.warn; Pace.NOT_YET -> R.drawable.ic_close to App.colors.bad }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color); Words("$n", weight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge.tabular()) }
    Words(tr(p.label), style = MaterialTheme.typography.bodyMedium)
} }

/** The numbers of questions. A tap opens one. */
@Composable
private fun Numbers(at: List<Int>, onOpen: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (i in at) { val name = tr(R.string.time_open, i + 1).toString(); SideButton("${i + 1}", Modifier.semantics { contentDescription = name }) { onOpen(i) } }
}

/** What went wrong in one result, the most frequent first. */
@Composable
fun MistakesCard(tags: Collection<Tag>) {
    if (tags.isEmpty()) return
    InfoCard {
        CardTitle(tr(R.string.mistakes_title))
        for ((code, all) in tags.groupBy { it.code }.entries.sortedWith(compareBy({ -it.value.size }, { it.key }))) { val guessed = all.count { it.suggested }; Fact(tr(code.label), "${all.size}", if (guessed > 0) tr(R.string.mistakes_guessed, guessed) else null) }
    }
}

/** The kinds of mistakes of one wrong answer. The user always has the last word. */
@Composable
fun MistakeTags(tags: List<Tag>, onTap: (Mistake) -> Unit) = InfoCard {
    var more by rememberSaveable { mutableStateOf(false) }; CardTitle(tr(R.string.mistake_what)); if (tags.any { it.suggested }) Muted(tr(R.string.mistake_suggested_text)) else if (tags.isEmpty()) Muted(tr(R.string.mistake_none))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in tags) if (t.suggested) Suggested(tr(t.code.label)) { onTap(t.code) } else Chip(tr(t.code.label), true) { onTap(t.code) }
        if (more) for (m in Mistake.entries.filter { m -> !m.byClock && tags.none { it.code == m } }) Chip(tr(m.label), false) { onTap(m) }
    }
    SideButton(tr(if (more) R.string.mistake_less else R.string.mistake_more)) { more = !more }
}

/** A guess looks like one: a broken line and the word. A tap says that it is right. */
@Composable
private fun Suggested(text: CharSequence, onTap: () -> Unit) {
    Column(Modifier.clickable(role = Role.Button, onClick = onTap).dashed(App.colors.outline, 1.5.dp, 24.dp).defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
        Words(text); Words(tr(R.string.mistake_suggested), color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Says that something is wrong with a question of a book, after asking once. */
@Composable
fun ReportButton(onReport: () -> Unit) {
    var ask by rememberSaveable { mutableStateOf(false) }
    SideButton(tr(R.string.report), Modifier.fillMaxWidth()) { ask = true }
    if (ask) ReportDialog({ ask = false }, onReport)
}
@Composable
fun ReportDialog(onDismiss: () -> Unit, onReport: () -> Unit) = AskDialog(tr(R.string.report_ask), tr(R.string.report_text), tr(R.string.report_yes), onDismiss = onDismiss) { onDismiss(); onReport() }

/**
 * What can be done about one answer that is over.
 * @param onTrick writes a note about this kind of question. @param onReport null for a question that the app made itself
 */
@Composable
fun AfterAnswer(wrong: Boolean, tags: List<Tag>, onTag: (Mistake) -> Unit, onTrick: () -> Unit, reported: Boolean, onReport: (() -> Unit)?) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (wrong) { MistakeTags(tags, onTag); SideButton(tr(R.string.trick_write), Modifier.fillMaxWidth(), onClick = onTrick) }
    if (reported) StatusLine(R.drawable.ic_flag_on, tr(R.string.report_done), App.colors.inkSoft) else if (onReport != null) ReportButton(onReport)
}

/** The wrong ones once more. */
@Composable
fun WrongAgainCard(onAgain: () -> Unit) = InfoCard { MainButton(tr(R.string.result_wrong_again), Modifier.fillMaxWidth(), onClick = onAgain); Muted(tr(R.string.result_wrong_text)) }

/** The name of one run among all runs of its test. */
@Composable
fun runName(title: CharSequence, number: Int): CharSequence = if (number > 0) tr(R.string.run_name, title, number) else title
