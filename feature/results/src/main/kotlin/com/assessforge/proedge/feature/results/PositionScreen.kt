package com.assessforge.proedge.feature.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.PickDialog
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clusterName
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.Pick
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Bar
import id.psychotez.engine.EngineParams
import id.psychotez.engine.LayoutPart
import id.psychotez.engine.Positions
import id.psychotez.engine.Target
import id.psychotez.engine.TestLayout
import id.psychotez.engine.Tier
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the person prepares for. Both screens change it at once; the plan follows from the next day on. */
@HiltViewModel
class PositionModel @Inject constructor(private val engine: EngineStore) : ViewModel() {
    /** @property uncovered kinds of question of the layout that the books do not have. @property forecast how many of them each tier opens in time */
    data class State(val target: Target, val uncovered: List<String>, val forecast: Map<Tier, Int>, val kinds: List<String>)
    private val mutableState = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = mutableState.asStateFlow()
    /** Another screen may have changed the layout or the day of the test meanwhile. */
    fun refresh() { viewModelScope.launch { mutableState.value = load(engine.standing().target ?: EMPTY) } }

    private suspend fun load(t: Target) = State(t, t.layout?.let { engine.uncovered(it) }.orEmpty(), if (t.exam != null && t.tested.isNotEmpty()) engine.forecast(t) else emptyMap(), engine.skills().map { it.id })
    /** @param then runs when everything is saved, so that a screen may close */
    fun change(t: Target, then: () -> Unit = {}) { mutableState.value = mutableState.value?.copy(target = t); viewModelScope.launch { engine.aim(t); mutableState.value = load(t); then() } }
    fun cluster(code: String?) { val t = state.value?.target ?: return; change(t.copy(cluster = code, weights = Positions.cluster(code)?.weights.orEmpty())) }
    /** The others give way in proportion, so the weights always add up to one. */
    fun weight(d: AbilityDomain, to: Double) { val t = state.value?.target ?: return; val rest = t.weights.filterKeys { it != d }; val sum = rest.values.sum(); change(t.copy(weights = rest.mapValues { (_, w) -> if (sum > 0) w * (1 - to) / sum else (1 - to) / rest.size } + (d to to))) }
    private companion object { val EMPTY = Target(null, emptyMap(), null, Bar.ABOVE, true, null) }
}

@Composable
fun PositionScreen(go: ResultsNavigation, model: PositionModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var pick by rememberSaveable { mutableStateOf(false) }; var open by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    ScreenFrame(tr(R.string.position_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val t = s.target
        CardList(modifier) {
            item(key = "why") { Muted(tr(R.string.position_about)) }
            item(key = "cluster") { InfoCard {
                CardTitle(tr(R.string.position_field)); SideButton(t.cluster?.let { clusterName(it) } ?: tr(R.string.position_none), Modifier.fillMaxWidth()) { pick = true }
                if (t.cluster != null && t.layout?.weights() == null) { SideButton(tr(if (open) R.string.weights_close else R.string.weights_open), Modifier.fillMaxWidth()) { open = !open }; if (open) Weights(t, model) } else if (t.layout?.weights() != null) Muted(tr(R.string.weights_from_layout))
            } }
            item(key = "bar") { InfoCard {
                CardTitle(tr(R.string.bar_title)); for (b in Bar.entries) Pick(b == t.bar, Mark.of(b == t.bar, null), several = false, open = true, onClick = { model.change(t.copy(bar = b)) }) { Words(tr(b.label), Modifier.weight(1f)) }
                Muted(tr(R.string.bar_text)); SwitchRow(tr(R.string.time_scored), t.timeScored, text = tr(R.string.time_scored_text)) { model.change(t.copy(timeScored = it)) }
            } }
            item(key = "layout") { InfoCard {
                CardTitle(tr(R.string.layout_title)); Muted(tr(R.string.layout_text)); t.layout?.let { l -> Words(l.name, weight = FontWeight.Medium); for (p in l.parts) MeasureRow(p.name, trCount(R.plurals.layout_questions, p.questions)) }
                SideButton(tr(if (t.layout == null) R.string.layout_add else R.string.layout_change), Modifier.fillMaxWidth(), onClick = go::layout)
                if (s.uncovered.isNotEmpty()) { StatusLine(UiR.drawable.ic_warning, tr(R.string.layout_uncovered), App.colors.warn); for (k in s.uncovered) Words("• ${skillLabel(k)}") }
            } }
            item(key = "exam") { InfoCard {
                CardTitle(tr(R.string.test_day)); Words(t.exam?.shown() ?: tr(R.string.test_day_none)); SideButton(tr(R.string.test_day_change), Modifier.fillMaxWidth(), onClick = go::exam)
                if (s.forecast.isNotEmpty()) { Muted(tr(R.string.forecast_text, t.tested.size)); for ((tier, n) in s.forecast) MeasureRow(tr(tier.label), "$n") }
            } }
            if (t.cluster != null || t.layout != null) item(key = "clear") { SideButton(tr(R.string.position_clear), Modifier.fillMaxWidth()) { model.change(t.copy(cluster = null, weights = emptyMap(), layout = null)) } }
        }
        if (pick) PickDialog(tr(R.string.position_field), listOf(null to tr(R.string.position_none)) + Positions.clusters.map { it.code to clusterName(it.code) }.sortedBy { it.second.toString() }, t.cluster, { pick = false }) { pick = false; model.cluster(it) }
    }
}

@Composable
private fun Weights(t: Target, model: PositionModel) {
    Muted(tr(R.string.weights_text))
    for (d in AbilityDomain.CORE) Percent(tr(d.label), t.weights[d] ?: 0.0) { model.weight(d, it) }
    SideButton(tr(R.string.weights_reset), Modifier.fillMaxWidth()) { model.cluster(t.cluster) }
}

/** A share from 0 to 100 percent in steps of five. */
@Composable
private fun Percent(name: CharSequence, value: Double, onChange: (Double) -> Unit) = Column {
    var at by remember(value) { mutableFloatStateOf(value.toFloat()) }; val shown = "${(at * 100).roundToInt()}%"
    Words("$name: $shown"); Slider(at, { at = it }, Modifier.semantics { contentDescription = name.toString(); stateDescription = shown }, steps = 19, onValueChangeFinished = { onChange(at.toDouble()) })
}

/** The parts of the test, as its invitation lists them. */
@Composable
fun LayoutScreen(go: ResultsNavigation, model: PositionModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var draft by rememberSaveable { mutableStateOf<String?>(null) }; var ask by rememberSaveable { mutableStateOf<String?>(null) }; val newName = tr(R.string.layout_new).toString(); val s = loaded
    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    val l = (draft ?: s?.target?.layout?.write())?.let { TestLayout.read(it) }
    fun set(new: TestLayout) { draft = new.write() }
    fun part(i: Int, p: LayoutPart) { l?.let { set(it.copy(parts = it.parts.toMutableList().also { all -> all[i] = p })) } }
    ScreenFrame(tr(R.string.layout_title), go::back, actions = { if (s?.target?.layout != null) IconAction(UiR.drawable.ic_clear, tr(R.string.layout_remove)) { ask = "remove" } }, bottom = {
        if (s != null && l != null) RunButtons { MainButton(tr(R.string.layout_save), Modifier.weight(1f), enabled = l.parts.isNotEmpty() && l.parts.all { it.questions > 0 && it.name.isNotBlank() }) { model.change(s.target.copy(layout = l.copy(name = l.name.ifBlank { newName }, parts = l.parts.map { p -> p.shares.values.sum().let { sum -> if (sum > 0) p.copy(shares = p.shares.filterValues { it > 0 }.mapValues { it.value / sum }) else p.copy(shares = emptyMap()) } })), then = go::back) } }
    }) { modifier ->
        if (s == null) return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            if (l == null) {
                for (p in Positions.layouts) item(key = p.name) { InfoCard { CardTitle(p.name); Muted(tr(R.string.layout_preset)); MainButton(tr(R.string.layout_take), Modifier.fillMaxWidth()) { set(p) } } }
                item(key = "own") { SideButton(tr(R.string.layout_own), Modifier.fillMaxWidth()) { set(TestLayout(newName, listOf(LayoutPart("", 15)))) } }
                return@CardList
            }
            item(key = "name") { InfoCard { OutlinedTextField(l.name, { set(l.copy(name = it.take(60))) }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.layout_name)) }, singleLine = true); Muted(tr(R.string.layout_check)) } }
            l.parts.forEachIndexed { i, p -> item(key = "part$i") { InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(p.name, { part(i, p.copy(name = it.take(60))) }, Modifier.weight(1f), label = { Words(tr(R.string.layout_part, i + 1)) }, singleLine = true); IconAction(UiR.drawable.ic_clear, tr(R.string.layout_part_remove, i + 1)) { set(l.copy(parts = l.parts.filterIndexed { n, _ -> n != i })) } }
                Row(verticalAlignment = Alignment.CenterVertically) { IconAction(UiR.drawable.ic_dash, tr(R.string.layout_fewer), p.questions > 1) { part(i, p.copy(questions = p.questions - 1)) }; Words(trCount(R.plurals.layout_questions, p.questions)); IconAction(UiR.drawable.ic_add, tr(R.string.layout_more), p.questions < 200) { part(i, p.copy(questions = p.questions + 1)) } }
                Muted(tr(R.string.layout_shares)); for (d in AbilityDomain.CORE) Percent(tr(d.label), p.shares[d] ?: 0.0) { part(i, p.copy(shares = p.shares + (d to it))) }
                for (k in p.skills) Row(verticalAlignment = Alignment.CenterVertically) { Words(skillLabel(k), Modifier.weight(1f)); IconAction(UiR.drawable.ic_close, tr(R.string.layout_skill_remove, skillLabel(k))) { part(i, p.copy(skills = p.skills - k)) } }
                SideButton(tr(R.string.layout_skill_add), Modifier.fillMaxWidth()) { ask = "skill$i" }
            } } }
            item(key = "add") { SideButton(tr(R.string.layout_part_add), Modifier.fillMaxWidth(), enabled = l.parts.size < 12) { set(l.copy(parts = l.parts + LayoutPart("", 15))) } }
        }
        val close = { ask = null }; val now = ask
        if (now == "remove") AskDialog(tr(R.string.layout_remove_ask), tr(R.string.layout_remove_text), tr(R.string.layout_remove), onDismiss = close) { ask = null; model.change(s.target.copy(layout = null), then = go::back) }
        else if (now != null && l != null) { val i = now.removePrefix("skill").toInt(); val p = l.parts.getOrNull(i); val known = EngineParams.current.let { e -> s.kinds.filter { k -> e.domainOf(k) != null && k !in p?.skills.orEmpty() } }; PickDialog(tr(R.string.layout_skill_add), known.map { it to skillLabel(it) }.sortedBy { it.second }, null, close) { k -> ask = null; if (k != null && p != null) part(i, p.copy(skills = p.skills + k)) } }
    }
}
