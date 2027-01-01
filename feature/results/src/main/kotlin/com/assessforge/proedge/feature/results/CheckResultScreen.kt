package com.assessforge.proedge.feature.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.PastAnswer
import com.assessforge.proedge.core.session.PastWork
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RangeBar
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.insightCards
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.EngineParams
import id.psychotez.progress.CheckKind
import id.psychotez.progress.CheckRow
import id.psychotez.review.Basis
import id.psychotez.review.Insight
import id.psychotez.review.Timed
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class CheckResultModel @Inject constructor(saved: SavedStateHandle, engine: EngineStore, past: PastWork) : ViewModel() {
    val id: String = checkNotNull(saved["check"])
    /** Where the time went. Right and wrong say little in a Check, because it looks for questions of which half go wrong. */
    class Times(val answers: List<PastAnswer>, val timed: List<Timed>, val insight: Insight)
    private val mutableTimes = MutableStateFlow<Times?>(null); val times: StateFlow<Times?> = mutableTimes.asStateFlow()
    init { viewModelScope.launch { val s = engine.sitting(id); if (s.answers.isNotEmpty()) mutableTimes.value = Times(s.answers, s.timed, past.of(s.timed, Basis.MEASURED, s.at)) } }
    /** @property before the result in the same field that came before this one. @property next what is left to measure at the start */
    data class State(val check: CheckRow, val before: CheckRow?, val next: AbilityDomain?)
    val state = combine(engine.finishedChecks, engine.today) { all, today ->
        val c = all.find { it.checkId == id } ?: return@combine null
        State(c, all.filter { it.domain == c.domain && it.used && it.startSeq < c.startSeq }.maxByOrNull { it.startSeq }, today.placement.firstOrNull().takeIf { c.kind == CheckKind.PLACEMENT })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun CheckResultScreen(go: ResultsNavigation, model: CheckResultModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val times by model.times.collectAsStateWithLifecycle()
    ScreenFrame(tr(R.string.result_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val c = s.check; val shown = Shown.of(c).takeIf { c.used }
        CardList(modifier) {
            item(key = "score") { InfoCard {
                CardTitle(tr(UiR.string.check_of, tr(c.domain.label)))
                if (shown == null) StatusLine(UiR.drawable.ic_warning, if (c.lowEffort) tr(R.string.result_low_effort) else tr(R.string.result_too_few, EngineParams.current.check.min), App.colors.warn)
                else {
                    Words("${shown.value.roundToInt()}", style = MaterialTheme.typography.displaySmall, weight = FontWeight.SemiBold); RangeBar(shown.value, shown.from, shown.to); Words(tr(R.string.result_range, shown.from.roundToInt(), shown.to.roundToInt()))
                    if (c.kind == CheckKind.PLACEMENT) Muted(tr(R.string.result_first)); Muted(tr(R.string.scale_note))
                }
                Muted(trCount(R.plurals.result_questions, c.itemCount))
            } }
            val before = s.before?.let(Shown::of)
            if (shown != null && before != null) item(key = "before") { InfoCard { CardTitle(tr(R.string.result_before)); RangeBar(before.value, before.from, before.to); Words(before.text()); Words(tr(if (!shown.differs(before)) R.string.result_same else if (shown.value > before.value) R.string.result_up else R.string.result_down), weight = FontWeight.Medium) } }
            times?.let { t -> insightCards(t.insight, t.timed, { go.sitting(model.id, t.answers[it].position) }, go::skill) }
            item(key = "next") { InfoCard {
                s.next?.let { d -> MainButton(tr(R.string.result_next, tr(d.label)), Modifier.fillMaxWidth()) { go.check(d, true) } }
                SideButton(tr(R.string.result_answers), Modifier.fillMaxWidth()) { go.sitting(c.checkId) }; SideButton(tr(R.string.result_done), Modifier.fillMaxWidth(), onClick = go::back)
            } }
        }
    }
}
