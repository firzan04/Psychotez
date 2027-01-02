package com.assessforge.proedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

/** The same facts stand in every result: was it finished, with how much time, and that nothing is guessed. */
@Composable
fun RunFacts(interrupted: Boolean, factor: Double?) {
    if (interrupted) StatusLine(R.drawable.ic_warning, tr(R.string.result_interrupted), App.colors.warn)
    if (factor == null) Muted(tr(R.string.no_time_limit)) else if (factor != 1.0) Muted(tr(R.string.result_factor, NumberFormat.getNumberInstance().format(factor)))
}

/** Times outside the app. [away] holds the place in the test, when there is one, and the milliseconds. */
@Composable
fun AwayCard(away: List<Pair<Int?, Long>>) { if (away.isNotEmpty()) InfoCard {
    CardTitle(tr(R.string.result_away)); for ((at, ms) in away) Words(if (at != null) tr(R.string.result_away_at, at, clockText(ms / 1000)) else tr(R.string.result_away_for, clockText(ms / 1000))); Muted(tr(R.string.result_away_text))
} }

/** One number of a result, with a word of what it means. */
@Composable
fun Fact(name: CharSequence, value: CharSequence, note: CharSequence? = null) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Words(name, Modifier.weight(1f)); Words(value, weight = FontWeight.SemiBold, align = TextAlign.End, style = MaterialTheme.typography.bodyLarge.tabular()) }
    if (note != null) Muted(note)
}

/** Bars that lie, each with its name and its value in words. The longest fills the line. */
@Composable
fun NamedBars(bars: List<Triple<CharSequence, Double, CharSequence>>, modifier: Modifier = Modifier) {
    val most = bars.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1.0
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((name, value, shown) in bars) Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(name, Modifier.widthIn(min = 64.dp, max = 120.dp))
        Box(Modifier.weight(1f).height(18.dp)) { Box(Modifier.fillMaxHeight().fillMaxWidth((value / most).toFloat().coerceIn(0.01f, 1f)).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(App.colors.accent)) }
        Words(shown, Modifier.widthIn(min = 48.dp), align = TextAlign.End, style = MaterialTheme.typography.bodyMedium.tabular())
    } }
}

/** A note of the user's own below a result. */
@Composable
fun NoteCard(saved: String, onNote: (String) -> Unit) = InfoCard {
    var text by rememberSaveable { mutableStateOf(saved) }; var kept by rememberSaveable { mutableStateOf(saved) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.result_note)) }, minLines = 2)
    if (text != kept) SideButton(tr(R.string.result_note_save)) { kept = text; onNote(text) }
}

/** The card at the top of a result. */
@Composable
fun ResultCard(content: @Composable ColumnScope.() -> Unit) = InfoCard { content(); Muted(tr(R.string.result_honest)) }
