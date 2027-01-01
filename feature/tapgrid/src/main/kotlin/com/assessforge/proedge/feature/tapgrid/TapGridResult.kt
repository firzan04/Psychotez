package com.assessforge.proedge.feature.tapgrid

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SoloResult
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NamedBars
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.ResultCard
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.SaveRun
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.progress.EndState
import id.psychotez.tapgrid.COLS
import id.psychotez.tapgrid.ROWS
import id.psychotez.tapgrid.SessionScore
import id.psychotez.tapgrid.TARGETS
import id.psychotez.tapgrid.Trend
import id.psychotez.tapgrid.fitGrid
import id.psychotez.tapgrid.scoreSession
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything here is worked out from the saved sheets, never read from a saved score. */
class GridResult(val run: SoloResult) {
    val sheets = run.items.map(TapGridModel::sheet)
    val score: SessionScore = scoreSession(sheets.map { it.result() }, run.pack.seconds?.let { s -> run.session.timeFactor?.let { (s * 1000L * it).toLong() } } ?: sheets.maxOfOrNull { it.closedMs ?: 0 }?.coerceAtLeast(1) ?: 1)
    val closed = sheets.count { it.submitted }
}

@HiltViewModel
class TapGridResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val mutableResult = MutableStateFlow<GridResult?>(null); val result = mutableResult.asStateFlow()
    init { viewModelScope.launch { mutableResult.value = withContext(Dispatchers.Default) { store.soloResult(runId)?.let(::GridResult) } } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
}

@Composable
fun TapGridResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, model: TapGridResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf<Int?>(null) }; val r = result; val at = open
    if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    if (at != null && at in r.sheets.indices) { BackHandler { open = null }; SheetReview(r, at, { open = it }) { open = null } } else Summary(r, onBack, onAgain, { open = it }, model::note)
}

@Composable
private fun Summary(r: GridResult, onBack: () -> Unit, onAgain: (String) -> Unit, onOpen: (Int) -> Unit, onNote: (String) -> Unit) = ScreenFrame(tr(R.string.grid_title), onBack, bottom = { RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { onAgain(r.run.pack.id) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) } }) { modifier ->
    val percent = remember { NumberFormat.getPercentInstance() }; val one = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val s = r.score
    CardList(modifier) {
        item(key = "score") {
            ResultCard {
                RunFacts(r.run.session.endState == EndState.INTERRUPTED, r.run.session.timeFactor)
                Words(tr(R.string.grid_net_value, s.net, r.closed * TARGETS), style = MaterialTheme.typography.headlineSmall.tabular(), weight = FontWeight.Bold); Muted(tr(R.string.grid_net_note))
                Fact(tr(R.string.grid_hits), "${s.hits}"); Fact(tr(R.string.grid_misses), "${s.misses}"); Fact(tr(R.string.grid_false), "${s.falseTaps}")
                s.precision?.let { Fact(tr(R.string.grid_accuracy), percent.format(it), tr(R.string.grid_accuracy_note)) }; s.recall?.let { Fact(tr(R.string.grid_found), percent.format(it), tr(R.string.grid_found_note)) }
                Fact(tr(R.string.grid_speed), one.format(s.sheetsPerMinute))
            }
        }
        item(key = "pattern") {
            InfoCard {
                CardTitle(tr(R.string.grid_pattern)); Muted(tr(R.string.grid_pattern_note))
                NamedBars(listOf(R.string.grid_third_1, R.string.grid_third_2, R.string.grid_third_3).mapIndexed { i, n -> Triple(tr(n), s.phaseNetPerMinute[i].coerceAtLeast(0.0), one.format(s.phaseNetPerMinute[i])) })
                Words(when (s.trend) { Trend.RISING -> tr(R.string.grid_trend_up); Trend.STEADY -> tr(R.string.grid_trend_flat); Trend.FALLING -> tr(R.string.grid_trend_down); null -> tr(R.string.grid_no_trend) }, weight = FontWeight.SemiBold)
                s.variation?.let { Fact(tr(R.string.grid_variation), percent.format(it), tr(R.string.grid_variation_note)) }
            }
        }
        item(key = "away") { AwayCard(r.run.away.map { null to it.second }) }
        item(key = "note") { NoteCard(r.run.run.note.orEmpty(), onNote) }
        item(key = "files") { SaveRun(r.run.run.runId) }
        item(key = "sheets") { InfoCard { CardTitle(tr(R.string.grid_sheets)); r.sheets.forEachIndexed { i, sheet -> val x = sheet.result(); SideButton(tr(R.string.grid_sheet_line, i + 1, x.hits, x.misses, x.falseTaps), Modifier.fillMaxWidth()) { onOpen(i) } } } }
    }
}

@Composable
private fun SheetReview(r: GridResult, at: Int, onOpen: (Int) -> Unit, onClose: () -> Unit) = ScreenFrame(tr(R.string.grid_sheet, at + 1, r.sheets.size), onClose, bottom = {
    RunButtons { SideButton(tr(R.string.grid_before), Modifier.weight(1f), enabled = at > 0) { onOpen(at - 1) }; MainButton(tr(R.string.grid_next), Modifier.weight(1f), enabled = at < r.sheets.lastIndex) { onOpen(at + 1) } }
}) { modifier ->
    val sheet = r.sheets[at]; val x = sheet.result()
    CardList(modifier) { item(key = at) { Column {
        Words(tr(R.string.grid_checked, x.hits, x.misses, x.falseTaps), Modifier.padding(bottom = 8.dp)); Muted(tr(R.string.grid_signs))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) { val d = LocalDensity.current; val fit = fitGrid(constraints.maxWidth, constraints.maxWidth * ROWS / COLS + with(d) { 8.dp.roundToPx() }, d.density); Grid(sheet.numbers, fit, { it in sheet.selected }, review = true) { _, _, _ -> } }
    } } }
}
