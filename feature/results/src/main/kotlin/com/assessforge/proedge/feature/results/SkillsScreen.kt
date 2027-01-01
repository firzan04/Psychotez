package com.assessforge.proedge.feature.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.SkillCard
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.EngineParams
import id.psychotez.engine.Stage
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class SkillsModel @Inject constructor(saved: SavedStateHandle, engine: EngineStore, book: MistakeBook) : ViewModel() {
    val first: AbilityDomain? = saved.get<String>("domain")?.let(AbilityDomain::valueOf)
    /** @property noted how many notes the user has about each kind */
    data class State(val skills: List<SkillCard>, val day: LocalDate, val noted: Map<String, Int>)
    val state = combine(engine.today, book.noted) { t, noted -> State(engine.skills(), t.day, noted.associate { it.skillId to it.n }) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Every kind of question that the books have, with what the app knows about it. */
@Composable
fun SkillsScreen(go: ResultsNavigation, model: SkillsModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var domain by rememberSaveable { mutableStateOf(model.first) }; var noted by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(tr(R.string.skills_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "domain") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip(tr(R.string.skills_all), domain == null && !noted) { domain = null; noted = false }; if (s.noted.isNotEmpty()) Chip(tr(R.string.skills_noted), noted) { noted = !noted; domain = null }; for (d in s.skills.map { it.domain }.distinct()) Chip(tr(d.label), domain == d) { domain = d; noted = false } } }
            val shown = s.skills.filter { (domain == null || it.domain == domain) && (!noted || it.id in s.noted) }; if (shown.isEmpty()) item(key = "none") { InfoCard { Muted(tr(R.string.skills_no_questions)); SideButton(tr(R.string.skills_books), Modifier.fillMaxWidth(), onClick = go::library) } }
            for (k in shown) item(key = k.id) { SkillView(k, s.day, s.noted[k.id] ?: 0, go) }
        }
    }
}

@Composable
private fun SkillView(k: SkillCard, today: LocalDate, notes: Int, go: ResultsNavigation) = InfoCard(onClick = { go.skill(k.id) }) {
    SkillFacts(k, today, skillLabel(k.id)); if (notes > 0) Muted(trCount(R.plurals.skills_notes, notes))
    if (k.active >= LEAST) SideButton(tr(R.string.skills_practise), Modifier.fillMaxWidth()) { go.practise(k.id) }
}

/** What the app knows about one kind of question. */
@Composable
internal fun SkillFacts(k: SkillCard, today: LocalDate, name: CharSequence) {
    val x = k.state; val stage = x?.stage ?: Stage.NEW
    MeasureRow(name, tr(if (k.domain == AbilityDomain.SPEED) k.domain.label else stage.label)) {
        Muted(listOfNotNull(trCount(R.plurals.skills_questions, k.active), if (k.unseen > 0 && k.unseen < k.active) tr(R.string.skills_unseen, k.unseen) else null).dotted())
        if (stage != Stage.NEW) k.due?.let { Muted(if (it <= today) tr(R.string.skills_due_now) else tr(R.string.skills_due, it.shown())) }
        // The index is a logarithm: 0 is exactly the time that a question should take.
        if (x != null && x.speedCount >= EngineParams.current.speed.minCount) Muted(tr(R.string.skills_pace, (exp(x.speed) * 100).roundToInt()))
    }
    if (k.slow > 0 && stage != Stage.NEW) StatusLine(UiR.drawable.ic_clock, trCount(R.plurals.skills_slow, k.slow), App.colors.warn)
}
/** Fewer questions are no practice. */
internal const val LEAST = 5
