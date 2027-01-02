package com.assessforge.proedge.feature.tapgrid

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.PausedPanel
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.Upright
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.TextAtMost
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.tapgrid.fitGrid

/** Sheets of 60 numbers. Every number whose two digits add up to an even number has to be tapped. */
@Composable
fun TapGridScreen(onLeave: () -> Unit, onResult: (String) -> Unit, model: TapGridModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }; val g = state.grid
    LaunchedEffect(state.saved) { if (state.saved) onResult(model.runId) }
    WhileAway(model::left, model::back); BackHandler { leaving = true }; KeepAwake(); Upright()
    if (leaving) LeaveDialog(tr(if (state.training) UiR.string.leave_training else UiR.string.leave_simulation), { leaving = false }, { leaving = false; model.left(); onLeave() }) { leaving = false; model.end() }
    if (g == null || state.over) { Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        RunBar(tr(R.string.grid_sheet, g.sheet.index + 1, g.of), { leaving = true }, progress = g.sheet.index.toFloat() / g.of, clock = model::remaining.takeIf { g.timer.limitMs != null }, actions = { if (state.training && !g.paused && !g.checked) IconAction(UiR.drawable.ic_pause, tr(UiR.string.paused_button), onClick = model::pause) })
        if (g.paused) PausedPanel(Modifier.weight(1f).fillMaxWidth(), model::resume) else {
            // The tiles cannot get smaller, so the letters do. The rule stands in full size on the screen before.
            TextAtMost(1.3f) { Words(tr(R.string.grid_rule), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), align = TextAlign.Center, weight = FontWeight.Medium) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), contentAlignment = Alignment.TopCenter) {
                val fit = fitGrid(constraints.maxWidth, constraints.maxHeight, LocalDensity.current.density)
                LaunchedEffect(fit.fits) { if (fit.fits) model.begin() }
                if (!fit.fits) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WarningLine(tr(R.string.grid_too_small)) }
                else Grid(g.sheet.numbers, fit, { model.tiles[it] }, review = g.checked, onCancel = model::cancelled, onToggle = model::toggle)
            }
        }
        RunButtons {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                if (g.checked) { val r = g.sheet.result(); Words(tr(R.string.grid_checked, r.hits, r.misses, r.falseTaps), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium) }
                else Words(tr(R.string.grid_selected, g.sheet.selected.size), weight = FontWeight.Medium)
            }
            MainButton(tr(if (g.sheets.size == g.of && (g.checked || !state.training)) R.string.grid_finish else if (state.training && !g.checked) R.string.grid_check else R.string.grid_next), enabled = g.begun && !g.paused, onClick = model::next)
        }
    }
}
