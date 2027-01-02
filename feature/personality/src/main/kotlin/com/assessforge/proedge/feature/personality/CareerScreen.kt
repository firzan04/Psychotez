package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.ui.aboveAndroidsButtons
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clusterName
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.Bar as Goal
import id.psychotez.engine.Positions
import id.psychotez.engine.Target
import id.psychotez.personality.Career
import id.psychotez.personality.CareerState
import id.psychotez.personality.ClusterFit
import id.psychotez.personality.Instrument
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class CareerModel @Inject constructor(store: PersonalityStore, private val engine: EngineStore) : ViewModel() {
    data class State(val career: Career, val target: String?)
    private val target = MutableStateFlow<String?>(null)
    val state = combine(store.attempts, target) { a, t -> State(store.career(a), t) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun refresh() { viewModelScope.launch { target.value = engine.standing().target?.cluster } }
    /** The only way from personality to practice. It changes no score. */
    fun aim(cluster: String) { viewModelScope.launch { engine.aim((engine.standing().target ?: Target(null, emptyMap(), null, Goal.ABOVE, true, null)).copy(cluster = cluster, weights = Positions.cluster(cluster)?.weights.orEmpty())); target.value = cluster } }
}

/** A rule of thumb about thirty fields of work. It can refuse, and its notice never goes away. */
@Composable
fun CareerScreen(go: PersonalityNavigation, model: CareerModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var all by rememberSaveable { mutableStateOf(false) }; LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    val ranked = loaded?.career?.ranking.orEmpty().isNotEmpty()
    // With large letters the bar would cover the screen, so the notice then follows the first card.
    val bar = ranked && LocalDensity.current.fontScale <= 1.3f
    ScreenFrame(tr(R.string.per_career_title), go::back, bottom = { if (bar) Surface(color = App.colors.surface, tonalElevation = 2.dp) { Words(tr(R.string.per_heuristic), Modifier.fillMaxWidth().aboveAndroidsButtons().padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium) } }) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val c = s.career
        CardList(modifier) {
            item(key = "state") { InfoCard {
                if (ranked && !c.full) Muted(tr(R.string.per_partial, c.complete.size))
                when (c.state) {
                    CareerState.REPEAT -> Words(tr(R.string.per_state_repeat, c.repeat.size, c.repeat.map { it.label() }.joinToString()), weight = FontWeight.Medium)
                    CareerState.TOO_FEW -> { Words(tr(R.string.per_state_too_few, c.selfReports), weight = FontWeight.Medium); Muted(tr(R.string.per_missing_parts, Instrument.entries.filter { it.selfReport && it !in c.complete }.map { it.label() }.joinToString())) }
                    CareerState.WEAK -> Words(tr(R.string.per_state_weak), weight = FontWeight.Medium)
                    CareerState.CLEAR -> Words(tr(R.string.per_state_clear), weight = FontWeight.Medium)
                }
                if (c.state == CareerState.REPEAT) for (i in c.repeat) SideButton(tr(R.string.per_repeat).toString() + ": " + i.label(), Modifier.fillMaxWidth()) { go.instrument(i) }
            } }
            if (!ranked) return@CardList
            if (!bar) item(key = "notice") { Words(tr(R.string.per_heuristic)) }
            item(key = "top") { SectionTitle(tr(R.string.per_top_title)) }
            c.top.forEachIndexed { n, f -> item(key = f.cluster) { Field(f, c, c.top.getOrNull(n + 1)?.takeIf { it.total == f.total }, s.target) { model.aim(f.cluster) } } }
            if (c.positions.isNotEmpty()) item(key = "positions") { InfoCard {
                CardTitle(tr(R.string.per_positions))
                for ((cluster, list) in c.positions) { Words(clusterName(cluster), weight = FontWeight.SemiBold); for (p in list) Words(tr(R.string.per_position_line, p.position.name, tenths(p.tenths))) }
            } }
            item(key = "norm") { Muted(tr(R.string.per_no_norm)) }
            item(key = "chance") { Muted(tr(R.string.per_chance)) }
            item(key = "all") { SideButton(tr(if (all) R.string.per_show_less else R.string.per_all_totals), Modifier.fillMaxWidth()) { all = !all } }
            if (all) item(key = "totals") { InfoCard {
                CardTitle(tr(R.string.per_all_totals_title))
                for (f in c.ranking) { Words(tr(R.string.per_fit_line, clusterName(f.cluster), f.total, f.max).let { if (f.cluster == s.target) "$it (${tr(R.string.per_your_target)})" else it }, weight = if (f.cluster == s.target) FontWeight.Bold else null); Bar(f.total, f.max) }
            } }
        }
    }
}

@Composable
private fun Field(f: ClusterFit, c: Career, tied: ClusterFit?, target: String?, onAim: () -> Unit) = InfoCard {
    CardTitle(tr(R.string.per_fit_line, clusterName(f.cluster), f.total, f.max)); Bar(f.total, f.max)
    c.band(f)?.let { Words(tr(listOf(R.string.per_fit_band_0, R.string.per_fit_band_1, R.string.per_fit_band_2)[it]), weight = FontWeight.Medium) }
    tied?.let { Muted(tr(R.string.per_fit_tie, clusterName(f.cluster), clusterName(it.cluster))) }
    val yes = f.fits.filterValues { it == 2 }.keys; val no = f.fits.filterValues { it == 0 }.keys
    if (yes.isNotEmpty()) Words(tr(R.string.per_fit_yes, yes.map { it.label() }.joinToString())); if (no.isNotEmpty()) Words(tr(R.string.per_fit_no, no.map { it.label() }.joinToString()))
    f.lowered?.let { Muted(tr(R.string.per_fit_watch, scaleName(Instrument.P5, it))) }
    if (f.cluster == target) StatusLine(UiR.drawable.ic_target, tr(R.string.per_target_is), App.colors.good) else { SideButton(tr(R.string.per_target_set), Modifier.fillMaxWidth(), onClick = onAim); Muted(tr(R.string.per_target_note)) }
}
