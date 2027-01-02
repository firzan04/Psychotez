package com.assessforge.proedge.feature.results

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.engine.EngineParams
import id.psychotez.engine.Honesty
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class EngineModel @Inject constructor(@param:ApplicationContext private val context: Context, private val engine: EngineStore) : ViewModel() {
    data class State(val honesty: Honesty, val suspects: List<String>)
    val state = engine.today.map { State(engine.honesty(), engine.suspects()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun export(to: Uri) { viewModelScope.launch { val text = engine.log(); withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(to, "wt")?.use { it.write(text.toByteArray()) } } } } }
}

/** Whether the app's own predictions hold. Nothing here changes by itself. */
@Composable
fun EngineScreen(go: ResultsNavigation, model: EngineModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val locale = LocalConfiguration.current.locales[0]; val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(model::export) }
    ScreenFrame(tr(R.string.engine_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val h = s.honesty
        CardList(modifier) {
            item(key = "honest") { InfoCard {
                CardTitle(tr(R.string.honest_title)); Muted(tr(R.string.honest_text))
                if (h.count < ENOUGH) Words(trCount(R.plurals.honest_few, h.count)) else {
                    StatusLine(if (h.alarm) UiR.drawable.ic_warning else UiR.drawable.ic_tick, tr(if (h.alarm) R.string.honest_off else R.string.honest_fine), if (h.alarm) App.colors.warn else App.colors.good)
                    MeasureRow(tr(R.string.honest_gap), String.format(locale, "%.2f", h.error)); MeasureRow(tr(R.string.honest_brier), String.format(locale, "%.2f", h.brier)); MeasureRow(tr(R.string.honest_count), "${h.count}")
                    for ((expected, real, n) in h.bins) MeasureRow(tr(R.string.honest_bin, (expected * 100).roundToInt()), tr(R.string.honest_real, (real * 100).roundToInt(), n))
                }
                Muted(tr(R.string.honest_version, EngineParams.current.version)); SideButton(tr(R.string.honest_export), Modifier.fillMaxWidth()) { save.launch("practice-log.csv") }; Muted(tr(R.string.honest_export_text))
            } }
            item(key = "suspects") { InfoCard {
                CardTitle(tr(R.string.suspects_title)); Muted(tr(R.string.suspects_text)); if (s.suspects.isEmpty()) Words(tr(R.string.suspects_none))
                for (id in s.suspects.take(MOST)) SideButton(id, Modifier.fillMaxWidth()) { go.question(id) }
            } }
        }
    }
}
private const val ENOUGH = 20; private const val MOST = 30
