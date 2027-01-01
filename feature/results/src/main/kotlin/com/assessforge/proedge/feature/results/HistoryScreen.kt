package com.assessforge.proedge.feature.results

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.HistoryKind
import com.assessforge.proedge.core.engine.HistoryLine
import com.assessforge.proedge.core.engine.PastAnswer
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionBody
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.pack.Question
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class HistoryModel @Inject constructor(saved: SavedStateHandle, private val engine: EngineStore) : ViewModel() {
    val day: LocalDate? = saved.get<String>("day")?.let(LocalDate::parse)
    private val mutableLines = MutableStateFlow<List<HistoryLine>?>(null)
    val lines: StateFlow<List<HistoryLine>?> = mutableLines.asStateFlow()
    fun load() { viewModelScope.launch { mutableLines.value = engine.history(day) } }
}

/** Everything that was done on one day, or ever. */
@Composable
fun HistoryScreen(go: ResultsNavigation, model: HistoryModel = hiltViewModel()) {
    val loaded by model.lines.collectAsStateWithLifecycle(); LifecycleResumeEffect(Unit) { model.load(); onPauseOrDispose { } }
    ScreenFrame(model.day?.shown() ?: tr(R.string.history_title), go::back) { modifier ->
        val lines = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val lang = langOf()
        CardList(modifier) {
            if (lines.isEmpty()) item { InfoCard { Words(tr(if (model.day == null) R.string.history_none else R.string.history_none_day)) } }
            for (l in lines) item(key = l.kind.name + l.id) { InfoCard(onClick = { if (l.pack != null) go.result(l.pack!!.runner, l.id) else if (l.kind == HistoryKind.CHECK) go.checkResult(l.id) else go.sitting(l.id) }) {
                CardTitle(when (l.kind) { HistoryKind.PACK -> l.pack?.title?.of(lang) ?: ""; HistoryKind.DAILY -> tr(R.string.history_daily); HistoryKind.FREE -> tr(R.string.history_free); HistoryKind.CHECK -> l.check?.let { tr(UiR.string.check_of, tr(it.domain.label)) } ?: tr(R.string.history_check) })
                // A Check is not a test to pass, so its share of right answers says nothing. The result page explains it.
                val share = l.points?.takeIf { l.max > 0 && l.kind != HistoryKind.CHECK }?.let { tr(R.string.history_right, (100 * it / l.max).roundToInt()) }
                Words(listOfNotNull(if (l.questions > 0) trCount(R.plurals.history_questions, l.questions) else null, share, if (l.seconds > 0) clockText(l.seconds.toLong()) else null, if (l.interrupted) tr(R.string.history_interrupted) else null).dotted()); Muted(dayAndTime(l.at))
            } }
        }
    }
}

@HiltViewModel
class SittingModel @Inject constructor(private val saved: SavedStateHandle, private val engine: EngineStore, val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>) : ViewModel() {
    val boards: Map<String, BoardView> = views.associateBy { it.kind }
    private val mutableAnswers = MutableStateFlow<List<PastAnswer>?>(null)
    val answers: StateFlow<List<PastAnswer>?> = mutableAnswers.asStateFlow()
    data class Open(val at: Int, val question: Question?)
    val open = MutableStateFlow<Open?>(null)
    init { viewModelScope.launch { mutableAnswers.value = engine.sitting(checkNotNull(saved["sitting"])) } }
    fun show(at: Int, lang: Lang) { viewModelScope.launch { open.value = mutableAnswers.value?.getOrNull(at)?.let { Open(at, engine.question(it.ref, lang)) } } }
}

/** The questions of one sitting with the answers that were given. */
@Composable
fun SittingScreen(go: ResultsNavigation, model: SittingModel = hiltViewModel()) {
    val loaded by model.answers.collectAsStateWithLifecycle(); val open by model.open.collectAsStateWithLifecycle(); var at by rememberSaveable { mutableIntStateOf(-1) }; val lang = langOf()
    LaunchedEffect(at, lang, loaded) { if (at >= 0) model.show(at, lang) else model.open.value = null }
    val size = loaded?.size ?: 0
    ScreenFrame(if (at >= 0) "${at + 1}/$size" else tr(R.string.sitting_title), { if (at >= 0) at = -1 else go.back() }, bottom = { if (at >= 0) RunButtons { SideButton(tr(UiR.string.back), Modifier.weight(1f)) { at-- }; MainButton(tr(UiR.string.answer_next), Modifier.weight(1f)) { at = if (at < size - 1) at + 1 else -1 } } }) { modifier ->
        val all = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        if (at >= 0) {
            androidx.activity.compose.BackHandler { at = -1 }; NoScreenshots(true); val o = open?.takeIf { it.at == at }
            Box(modifier) { when {
                o == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                o.question == null -> CardList { item { InfoCard { Words(tr(R.string.sitting_gone)) } } }
                else -> CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards) { val q = o.question; QuestionBody(q, all[at].answer ?: q.body.response.emptyAnswer(), true, remember(at) { ScrollState(0) }) {} }
            } }
        } else CardList(modifier) {
            if (all.isEmpty()) item { InfoCard { Words(tr(R.string.sitting_none)) } }
            else for (i in all.indices) item(key = i) { val a = all[i]; InfoCard(onClick = { at = i }) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val (icon, word, color) = when (a.right) { true -> Triple(UiR.drawable.ic_tick, UiR.string.answer_right, App.colors.good); false -> Triple(UiR.drawable.ic_close, UiR.string.answer_wrong, App.colors.bad); null -> Triple(UiR.drawable.ic_dash, R.string.sitting_void, App.colors.inkSoft) }
                val spoken = tr(word).toString(); Icon(painterResource(icon), null, Modifier.semantics { contentDescription = spoken }, tint = color)
                Column(Modifier.weight(1f)) { Words("${i + 1}. ${skillLabel(a.ref.skill)}", weight = FontWeight.Medium); Muted(listOf(tr(word), clockText(a.millis / 1000)).dotted()) }
            } } }
        }
    }
}
