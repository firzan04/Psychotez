package com.assessforge.proedge.feature.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.pack.Back
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Changes a copy of a pack. The packs of the app itself stay as they are. */
@HiltViewModel
class PackEditorModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    private val mutablePack = MutableStateFlow<Pack?>(null); val pack = mutablePack.asStateFlow()
    init { viewModelScope.launch { mutablePack.value = store.pack(checkNotNull(saved["pack"])) } }
    fun change(f: (Pack) -> Pack) { mutablePack.value = mutablePack.value?.let(f) }
    fun save(onDone: () -> Unit) { viewModelScope.launch { mutablePack.value?.let { store.saveOwn(it) }; onDone() } }
}

@Composable
fun PackEditorScreen(onBack: () -> Unit, onSaved: (String) -> Unit, model: PackEditorModel = hiltViewModel()) {
    val pack by model.pack.collectAsStateWithLifecycle(); val p = pack; val lang = langOf()
    if (p == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    val name = p.title.of(lang)
    ScreenFrame(tr(R.string.edit_title), onBack, bottom = { RunButtons { MainButton(tr(R.string.edit_save), Modifier.weight(1f), enabled = name.isNotBlank()) { model.save { onSaved(p.id) } } } }) { modifier ->
        CardList(modifier) {
            item(key = "name") { InfoCard { OutlinedTextField(name, { t -> model.change { it.copy(title = Both(t, t)) } }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.edit_name)) }, singleLine = true); Muted(tr(R.string.edit_note)) } }
            item(key = "clock") {
                InfoCard {
                    CardTitle(tr(R.string.edit_clock))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, t) in listOf(ClockKind.TOTAL to R.string.edit_clock_total, ClockKind.SECTION to R.string.edit_clock_section, ClockKind.ITEM to R.string.edit_clock_item, ClockKind.NONE to UiR.string.no_time_limit)) Chip(tr(t), p.clock == k) { model.change { it.clocked(k) } } }
                    if (p.clock == ClockKind.TOTAL) Stepper(tr(R.string.edit_total), p.seconds ?: 600, 60, 60..10_800, ::clockText) { s -> model.change { it.copy(seconds = s) } }
                    SwitchRow(tr(R.string.edit_back), p.back != Back.NO) { on -> model.change { it.copy(back = if (!on) Back.NO else if (it.clock == ClockKind.SECTION) Back.SECTION else Back.YES) } }
                    SwitchRow(tr(UiCalculator), p.calculator) { on -> model.change { it.copy(calculator = on) } }
                    SwitchRow(tr(R.string.edit_penalty), p.wrongPoints < 0) { on -> model.change { it.copy(wrongPoints = if (on) -1 else 0) } }
                }
            }
            p.sections.forEachIndexed { i, s -> item(key = "part$i") { InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) { CardTitle(s.title.of(lang), Modifier.weight(1f)); if (p.sections.size > 1) IconAction(UiR.drawable.ic_clear, tr(R.string.edit_remove_part, s.title.of(lang))) { model.change { it.copy(sections = it.sections.filterIndexed { k, _ -> k != i }) } } }
                fun part(f: (id.psychotez.pack.PackSection) -> id.psychotez.pack.PackSection) = model.change { it.copy(sections = it.sections.mapIndexed { k, x -> if (k == i) f(x) else x }) }
                s.count?.let { n -> Stepper(tr(R.string.edit_count), n, 1, 1..200) { v -> part { it.copy(count = v) } } } ?: Muted(tr(R.string.run_until_time))
                if (p.clock == ClockKind.SECTION) Stepper(tr(R.string.edit_part_clock), s.seconds ?: 600, 60, 60..7_200, ::clockText) { v -> part { it.copy(seconds = v) } }
                if (p.clock == ClockKind.ITEM) Stepper(tr(R.string.edit_item_clock), s.secondsNext ?: s.secondsFirst ?: 60, 5, 5..600, ::clockText) { v -> part { it.copy(secondsFirst = v, secondsNext = v) } }
            } } }
        }
    }
}
private val UiCalculator = R.string.run_calculator
private fun clockText(seconds: Int) = clockText(seconds.toLong())

/** Gives every part the seconds that the new kind of clock needs. */
internal fun Pack.clocked(kind: ClockKind): Pack {
    val each = { s: id.psychotez.pack.PackSection -> s.secondsNext ?: s.secondsFirst ?: s.count?.let { n -> (s.seconds ?: seconds?.div(sections.size))?.div(n) } ?: 60 }
    val new = when (kind) { ClockKind.SECTION -> sections.map { it.copy(seconds = it.seconds ?: (each(it) * (it.count ?: 10))) }; ClockKind.ITEM -> sections.map { it.copy(secondsFirst = each(it), secondsNext = each(it)) }; else -> sections }
    return copy(clock = kind, sections = new, seconds = if (kind == ClockKind.TOTAL) totalSeconds ?: seconds ?: 600 else seconds, back = if (back == Back.NO) back else if (kind == ClockKind.SECTION) Back.SECTION else if (kind == ClockKind.ITEM) Back.NO else Back.YES)
}

@Composable
internal fun Stepper(name: CharSequence, value: Int, step: Int, range: IntRange, show: (Int) -> String = { "$it" }, onValue: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(name, Modifier.weight(1f))
    SideButton("\u2212", enabled = value > range.first) { onValue((value - step).coerceIn(range)) }
    Words(show(value), Modifier.widthIn(min = 56.dp), weight = FontWeight.SemiBold, align = TextAlign.Center, style = MaterialTheme.typography.bodyLarge.tabular())
    SideButton("+", enabled = value < range.last) { onValue((value + step).coerceIn(range)) }
}
