package com.assessforge.proedge.feature.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.SkillCard
import com.assessforge.proedge.core.engine.Standing
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RangeBar
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clusterName
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Band
import id.psychotez.engine.Readiness
import id.psychotez.engine.Stage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ResultsModel @Inject constructor(private val engine: EngineStore) : ViewModel() {
    /** @property can the fields that could be measured today */
    data class State(val standing: Standing, val can: List<AbilityDomain>, val skills: List<SkillCard>, val day: LocalDate)
    val state = combine(engine.today, engine.finishedChecks) { t, _ -> State(engine.standing(), engine.checkable(), engine.skills(), t.day) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Set when a result could not be taken, because nothing was measured around its day. */
    val refused = MutableStateFlow(false)
    fun refresh() = engine.refresh()
    fun add(test: String, day: LocalDate, band: Band) { viewModelScope.launch { refused.value = !engine.addResult(test, day, band) } }
    fun drop(id: String) { viewModelScope.launch { engine.dropResult(id) } }
}

@Composable
fun ResultsScreen(go: ResultsNavigation, language: @Composable RowScope.() -> Unit, snackbar: SnackbarHostState, model: ResultsModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val refused by model.refused.collectAsStateWithLifecycle(); var adding by rememberSaveable { mutableStateOf(false) }; var dropping by rememberSaveable { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    ScreenFrame(tr(R.string.results_title), actions = language, snackbar = snackbar) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "ready") { ReadyCard(s.standing, go) }
            item(key = "domains") { SectionTitle(tr(R.string.domains_title)) }
            item(key = "scale") { Muted(tr(R.string.scale_note)) }
            for (d in AbilityDomain.entries.filter { it.measured }) item(key = d.name) { DomainCard(d, s, go) }
            item(key = "skills") { InfoCard(onClick = { go.skills(null) }) {
                CardTitle(tr(R.string.skills_title)); val n = s.skills.groupingBy { it.state?.stage ?: Stage.NEW }.eachCount()
                Words(if (s.skills.all { it.state == null }) tr(R.string.skills_none) else Stage.entries.reversed().filter { (n[it] ?: 0) > 0 }.map { "${tr(it.label)}: ${n[it]}" }.dotted())
            } }
            item(key = "trends") { InfoCard(onClick = go::trends) { CardTitle(tr(R.string.trends_title)); Muted(tr(R.string.trends_text)) } }
            item(key = "mistakes") { InfoCard(onClick = go::mistakes) { CardTitle(tr(UiR.string.mistakes_title)); Muted(tr(R.string.mistakes_text)) } }
            item(key = "history") { InfoCard(onClick = { go.history(null) }) { CardTitle(tr(R.string.history_title)); Muted(tr(R.string.history_text)) } }
            item(key = "real") { InfoCard {
                CardTitle(tr(R.string.real_title)); Muted(tr(R.string.real_text))
                for (r in s.standing.results) Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Words(r.testName, weight = FontWeight.Medium); Muted(listOf(tr(r.band.label), LocalDate.parse(r.takenOn).shown()).dotted()) }; IconAction(UiR.drawable.ic_clear, tr(R.string.real_drop, r.testName)) { dropping = r.resultId } }
                SideButton(tr(R.string.real_add), Modifier.fillMaxWidth(), enabled = s.standing.target != null) { adding = true }; if (s.standing.target == null) Muted(tr(R.string.real_needs_target))
            } }
            item(key = "engine") { InfoCard(onClick = go::engine) { CardTitle(tr(R.string.engine_title)); Muted(tr(R.string.engine_text)) } }
        }
        if (adding) AddResult(s.day, { adding = false }) { test, day, band -> adding = false; model.add(test, day, band) }
        if (refused) AlertDialog({ model.refused.value = false }, { TextButton({ model.refused.value = false }) { Words(tr(UiR.string.got_it)) } }, title = { Words(tr(R.string.real_refused)) }, text = { Words(tr(R.string.real_refused_text)) })
        dropping?.let { id -> AskDialog(tr(R.string.real_drop_ask), tr(R.string.real_drop_text), tr(R.string.real_drop_yes), onDismiss = { dropping = null }) { dropping = null; model.drop(id) } }
    }
}

internal val Band.label: Int get() = when (this) { Band.FAR_BELOW -> R.string.band_1; Band.BELOW -> R.string.band_2; Band.AVERAGE -> R.string.band_3; Band.ABOVE -> R.string.band_4; Band.FAR_ABOVE -> R.string.band_5 }

@Composable
private fun ReadyCard(s: Standing, go: ResultsNavigation) = InfoCard(border = App.colors.accent) {
    val t = s.target; val r = s.readiness
    CardTitle(t?.cluster?.let { clusterName(it) } ?: t?.layout?.name ?: tr(R.string.position_none))
    if (t == null || r == null) { Muted(tr(R.string.position_why)); MainButton(tr(R.string.position_choose), Modifier.fillMaxWidth(), onClick = go::position) } else {
        val (icon, word, color) = when (r.label) {
            Readiness.Label.ABOVE -> Triple(UiR.drawable.ic_up, R.string.ready_above, App.colors.good); Readiness.Label.CLOSE -> Triple(UiR.drawable.ic_dash, R.string.ready_close, App.colors.accent)
            Readiness.Label.BELOW -> Triple(UiR.drawable.ic_down, R.string.ready_below, App.colors.warn); Readiness.Label.NOT_ENOUGH -> Triple(UiR.drawable.ic_target, R.string.ready_unknown, App.colors.inkSoft)
        }
        StatusLine(icon, tr(word), color); Muted(tr(R.string.ready_bar, tr(t.bar.label)))
        if (r.missing.isNotEmpty()) { Words(tr(R.string.ready_missing, r.missing.map { tr(it.label) }.joinToString(", "))) }
        s.best?.let { d -> Words(tr(R.string.ready_best, tr(d.label))) }
        Muted(tr(R.string.ready_note)); SideButton(tr(R.string.position_change), Modifier.fillMaxWidth(), onClick = go::position)
    }
}

@Composable
private fun DomainCard(d: AbilityDomain, s: ResultsModel.State, go: ResultsNavigation) = InfoCard(onClick = { go.skills(d) }) {
    val a = s.standing.abilities[d]
    if (a == null) { CardTitle(tr(d.label)); Muted(tr(R.string.domain_unknown)) }
    else { val x = Shown(a.mean, a.variance); MeasureRow(tr(d.label), x.text()) { RangeBar(x.value, x.from, x.to); Muted(tr(R.string.domain_measured, a.day.shown())) } }
    if (d in s.can) SideButton(tr(UiR.string.check_begin), Modifier.fillMaxWidth()) { go.check(d, false) } else Muted(if (a != null && a.day.plusDays(AGAIN) > s.day) tr(R.string.domain_wait, a.day.plusDays(AGAIN).shown()) else tr(R.string.domain_no_questions))
}
private val AGAIN = id.psychotez.engine.EngineParams.current.check.domainGapDays.toLong()

/** The band of a real test. It is the only thing that tells whether the scale of this app is too easy or too hard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddResult(today: LocalDate, onDismiss: () -> Unit, onAdd: (String, LocalDate, Band) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var day by rememberSaveable { mutableStateOf(today.toString()) }; var band by rememberSaveable { mutableStateOf<Band?>(null) }; var pick by rememberSaveable { mutableStateOf(false) }
    AlertDialog(onDismiss, { TextButton({ onAdd(name, LocalDate.parse(day), band!!) }, enabled = band != null && name.isNotBlank()) { Words(tr(R.string.real_save)) } }, dismissButton = { TextButton(onDismiss) { Words(tr(UiR.string.not_now)) } }, title = { Words(tr(R.string.real_add)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.real_name)) }, singleLine = true); SideButton(LocalDate.parse(day).shown(), Modifier.fillMaxWidth()) { pick = true }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (b in Band.entries) Chip(tr(b.label), b == band) { band = b } }
        }
    })
    if (pick) { val state = rememberDatePickerState(LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()); DatePickerDialog({ pick = false }, { TextButton({ state.selectedDateMillis?.let { ms -> day = minOf(today, Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()).toString() }; pick = false }) { Words(tr(UiR.string.got_it)) } }) { DatePicker(state) } }
}
