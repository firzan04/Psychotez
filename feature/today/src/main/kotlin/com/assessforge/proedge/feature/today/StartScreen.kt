package com.assessforge.proedge.feature.today

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clusterName
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.model.Lang
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Bar
import id.psychotez.engine.Positions
import id.psychotez.engine.Target
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class StartModel @Inject constructor(private val engine: EngineStore, content: ContentDatabase) : ViewModel() {
    data class State(val cluster: String?, val exam: String?, val books: Int, val placement: List<AbilityDomain>)
    val state = combine(engine.today, content.library().books(), engine.exams) { t, books, exams -> State(t.target?.cluster, exams.lastOrNull()?.title, books.size, t.placement) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun refresh() = engine.refresh()
    fun goal(code: String?) { viewModelScope.launch { val old = engine.standing().target; engine.aim(Target(code, Positions.cluster(code)?.weights.orEmpty(), old?.layout, old?.bar ?: Bar.ABOVE, old?.timeScored ?: true, old?.exam)) } }
    fun finish(onDone: () -> Unit) { viewModelScope.launch { engine.settings.started(); onDone() } }
}

private const val STEPS = 6

/** The first steps. Each can be skipped, and nothing asks for a permission that is not needed right then. */
@Composable
fun StartScreen(go: TodayNavigation, onLanguage: (Lang) -> Unit, onDone: () -> Unit, model: StartModel = hiltViewModel(), training: TrainingModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }; var goals by rememberSaveable { mutableStateOf(false) }; val state by model.state.collectAsStateWithLifecycle(); val rule by training.rule.collectAsStateWithLifecycle()
    BackHandler(step > 0) { step-- }; LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    val finish = { model.finish(onDone) }
    ScreenFrame(tr(R.string.start_step, step + 1, STEPS), if (step > 0) ({ step-- }) else null, actions = { SideButton(tr(R.string.start_skip), onClick = finish) }, bottom = { RunButtons { MainButton(tr(if (step == STEPS - 1) R.string.start_done else UiR.string.answer_next), Modifier.weight(1f)) { if (step == STEPS - 1) finish() else step++ } } }) { modifier ->
        CardList(modifier) { item(key = step) { InfoCard { when (step) {
            0 -> { val lang = langOf(); CardTitle(tr(R.string.start_language)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Bahasa Indonesia", lang == Lang.ID) { onLanguage(Lang.ID) }; Chip("English", lang == Lang.EN) { onLanguage(Lang.EN) } }; Muted(tr(R.string.start_language_text)) }
            1 -> { CardTitle(tr(R.string.start_what)); for (line in listOf(R.string.start_what_1, R.string.start_what_2, R.string.start_what_3)) StatusLine(UiR.drawable.ic_tick, tr(line), App.colors.accent) }
            2 -> rule?.let { TierPart(it, training); RestPart(it, training); ReminderPart(training) }
            3 -> { CardTitle(tr(R.string.start_goal)); Muted(tr(R.string.start_goal_text)); SideButton(state?.cluster?.let { clusterName(it) } ?: tr(R.string.start_goal_pick), Modifier.fillMaxWidth()) { goals = true }; SideButton(state?.exam?.let { tr(R.string.start_exam_is, it) } ?: tr(R.string.start_exam), Modifier.fillMaxWidth(), onClick = go::exam) }
            4 -> { val n = state?.books ?: 0; CardTitle(tr(R.string.start_books)); Words(if (n == 0) tr(R.string.no_books) else tr(R.string.start_books_have, n)); Muted(tr(R.string.start_books_text)); SideButton(tr(R.string.books_add), Modifier.fillMaxWidth(), onClick = go::library) }
            else -> { val open = state?.placement.orEmpty(); CardTitle(tr(R.string.placement_title)); if (open.isEmpty()) Words(tr(R.string.start_level_none)) else { Words(tr(R.string.placement_text, open.size * 5, open.size)); SideButton(tr(R.string.placement_start, tr(open.first().label)), Modifier.fillMaxWidth()) { model.finish { onDone(); go.check(open.first(), true, null) } } }; Muted(tr(R.string.start_level_later)) }
        } } } }
        if (goals) GoalDialog(state?.cluster, { goals = false }) { goals = false; model.goal(it) }
    }
}
