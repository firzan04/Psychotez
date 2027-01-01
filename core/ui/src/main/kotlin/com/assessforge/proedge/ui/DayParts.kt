package com.assessforge.proedge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Bar
import id.psychotez.engine.DayState
import id.psychotez.engine.Positions
import id.psychotez.engine.Stage
import id.psychotez.engine.Tier

// Parts that Today, Results and the calendar share.

val AbilityDomain.label: Int get() = when (this) {
    AbilityDomain.IND -> R.string.domain_ind; AbilityDomain.SPA -> R.string.domain_spa; AbilityDomain.NUM -> R.string.domain_num; AbilityDomain.DED -> R.string.domain_ded; AbilityDomain.VER -> R.string.domain_ver
    AbilityDomain.MEM -> R.string.domain_mem; AbilityDomain.SPEED -> R.string.domain_speed; AbilityDomain.TECH -> R.string.domain_tech; AbilityDomain.ENG -> R.string.domain_eng
}
val Tier.label: Int get() = when (this) { Tier.LIGHT -> R.string.tier_light_name; Tier.MEDIUM -> R.string.tier_medium_name; Tier.BOLD -> R.string.tier_bold_name }
val Tier.about: Int get() = when (this) { Tier.LIGHT -> R.string.tier_light; Tier.MEDIUM -> R.string.tier_medium; Tier.BOLD -> R.string.tier_bold }
/** One letter for the calendar. The names start with different letters in both languages. */
val Tier.letter: String get() = name.take(1)
val Stage.label: Int get() = when (this) { Stage.NEW -> R.string.stage_new; Stage.LEARN -> R.string.stage_learn; Stage.PRACTISE -> R.string.stage_practise; Stage.MAINTAIN -> R.string.stage_maintain }
val Bar.label: Int get() = when (this) { Bar.CUT -> R.string.bar_cut; Bar.ABOVE -> R.string.bar_above; Bar.TOP -> R.string.bar_top }

@Composable
fun clusterName(code: String): CharSequence = Positions.cluster(code)?.let { if (langOf() == id.psychotez.content.model.Lang.ID) it.id else it.en } ?: code

/** How much of the day is done. [content] stands in the middle. */
@Composable
fun Ring(share: Float, done: Boolean, modifier: Modifier = Modifier, size: Dp = 96.dp, content: @Composable () -> Unit) {
    val ground = App.colors.outline.copy(alpha = 0.3f); val front = if (done) App.colors.good else App.colors.accent
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val thick = this.size.minDimension * 0.1f; val corner = Offset(thick / 2, thick / 2); val box = Size(this.size.width - thick, this.size.height - thick)
            drawArc(ground, 0f, 360f, false, corner, box, style = Stroke(thick)); if (share > 0) drawArc(front, -90f, 360f * share, false, corner, box, style = Stroke(thick, cap = StrokeCap.Round))
        }
        content()
    }
}

/** One day as a sign and, for the screen reader, a word. @param tier the tier that was reached */
@Composable
fun DayMark(state: DayState?, tier: Tier?, modifier: Modifier = Modifier, size: Dp = 32.dp, dot: Boolean = false) {
    val c = App.colors; val word = dayWord(state, tier)
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = word.toString() }, contentAlignment = Alignment.Center) {
        val full = tier != null
        Canvas(Modifier.fillMaxSize()) { if (full) drawCircle(c.good) else if (state == DayState.MISSED || state == DayState.PENDING) drawCircle(if (state == DayState.PENDING) c.accent else c.outline, style = Stroke(2.dp.toPx()), radius = this.size.minDimension / 2 - 1.dp.toPx()) else if (dot && state == null) drawCircle(c.outline, radius = 2.dp.toPx()) }
        when {
            full -> TextAtMost(1.3f) { Words(tier!!.letter, color = c.background, weight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
            state == DayState.REST -> Icon(painterResource(R.drawable.ic_dash), null, Modifier.size(size * 0.6f), tint = c.inkSoft)
            state == DayState.FROZEN -> Icon(painterResource(R.drawable.ic_snow), null, Modifier.size(size * 0.75f), tint = c.accent)
        }
    }
}
@Composable
fun dayWord(state: DayState?, tier: Tier?): CharSequence = when {
    tier != null -> tr(R.string.day_reached, tr(tier.label)); state == DayState.REST -> tr(R.string.day_rest); state == DayState.FROZEN -> tr(R.string.day_frozen); state == DayState.MISSED -> tr(R.string.day_missed)
    state == DayState.PENDING -> tr(R.string.day_pending); state == DayState.DONE -> tr(R.string.day_done_word); else -> tr(R.string.day_none)
}

/** A value from 0 to 100 with the range that it probably lies in. */
@Composable
fun RangeBar(value: Double, from: Double, to: Double, modifier: Modifier = Modifier) {
    val c = App.colors
    Canvas(modifier.fillMaxWidth().height(20.dp)) {
        val y = size.height / 2; val pad = 6.dp.toPx(); val w = size.width - 2 * pad; fun x(v: Double) = pad + (w * v / 100).toFloat()
        drawLine(c.outline.copy(alpha = 0.4f), Offset(pad, y), Offset(pad + w, y), 2.dp.toPx(), StrokeCap.Round)
        drawRoundRect(c.accent.copy(alpha = 0.35f), Offset(x(from), y - 5.dp.toPx()), Size((x(to) - x(from)).coerceAtLeast(2f), 10.dp.toPx()), CornerRadius(5.dp.toPx()))
        drawCircle(c.accent, 6.dp.toPx(), Offset(x(value), y))
    }
}

/** A short line of parts, such as "4 reviews · 14 questions". */
fun List<CharSequence>.dotted() = joinToString(" · ")

/** A word with its value to the right, for small lists of facts. */
@Composable
fun MeasureRow(name: CharSequence, value: CharSequence, modifier: Modifier = Modifier, below: @Composable () -> Unit = {}) = Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Words(name, Modifier.weight(1f), weight = FontWeight.Medium); Words(value, weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.tabular()) }
    below()
}

/** A list to choose from that is too long for chips. Null is the choice of none. */
@Composable
fun <T> PickDialog(title: CharSequence, all: List<Pair<T?, CharSequence>>, chosen: T?, onDismiss: () -> Unit, onPick: (T?) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Words(title) }, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Words(tr(R.string.not_now)) } },
    text = { LazyColumn(Modifier.heightIn(max = 440.dp).selectableGroup()) { items(all) { (value, name) ->
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).selectable(value == chosen, role = Role.RadioButton) { onPick(value) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { RadioButton(value == chosen, null); Words(name, Modifier.weight(1f)) }
    } } },
)
