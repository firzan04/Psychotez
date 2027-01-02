package com.assessforge.proedge.feature.results

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.assessforge.proedge.core.engine.Sitting
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.PastWork
import com.assessforge.proedge.core.session.Place
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.AfterAnswer
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.MistakesCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.PickDialog
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.WrongAgainCard
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.insightCards
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionBody
import com.assessforge.proedge.ui.runName
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.Cause
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isEmpty
import id.psychotez.pack.Both
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Runner
import id.psychotez.review.Basis
import id.psychotez.review.Insight
import id.psychotez.review.Mistake
import id.psychotez.review.Span
import id.psychotez.review.Tag
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class HistoryModel @Inject constructor(saved: SavedStateHandle, private val engine: EngineStore, private val clock: SessionClock) : ViewModel() {
    val day: LocalDate? = saved.get<String>("day")?.let(LocalDate::parse)
    private val mutableLines = MutableStateFlow<List<HistoryLine>?>(null)
    val lines: StateFlow<List<HistoryLine>?> = mutableLines.asStateFlow()
    fun load() { viewModelScope.launch { mutableLines.value = engine.history(day) } }
    fun since(span: Span) = clock.wall() - span.days * 86_400_000L
}

private val HistoryKind.label get() = when (this) { HistoryKind.PACK -> R.string.filter_packs; HistoryKind.DAILY -> R.string.filter_daily; HistoryKind.CHECK -> R.string.filter_checks; HistoryKind.FREE -> R.string.filter_free }

/** Everything that was done on one day, or ever. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(go: ResultsNavigation, model: HistoryModel = hiltViewModel()) {
    val loaded by model.lines.collectAsStateWithLifecycle(); LifecycleResumeEffect(Unit) { model.load(); onPauseOrDispose { } }
    var kind by rememberSaveable { mutableStateOf<HistoryKind?>(null) }; var pack by rememberSaveable { mutableStateOf<String?>(null) }; var span by rememberSaveable { mutableStateOf<Span?>(null) }; var picking by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(model.day?.shown() ?: tr(R.string.history_title), go::back) { modifier ->
        val all = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val lang = langOf()
        val packs = all.mapNotNull { l -> l.pack?.let { it.id to it.title.of(lang) } }.distinctBy { it.first }.sortedBy { it.second }; val from = span?.let(model::since) ?: 0
        val lines = all.filter { (kind == null || it.kind == kind) && (pack == null || it.pack?.id == pack) && it.at >= from }
        CardList(modifier) {
            if (all.isEmpty()) item { InfoCard { Words(tr(if (model.day == null) R.string.history_none else R.string.history_none_day)) } }
            else if (model.day == null) item(key = "filters") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val kinds = HistoryKind.entries.filter { k -> all.any { it.kind == k } }
                if (kinds.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip(tr(R.string.filter_all), kind == null) { kind = null; pack = null }; for (k in kinds) Chip(tr(k.label), kind == k) { kind = k; if (k != HistoryKind.PACK) pack = null } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip(tr(R.string.filter_any_time), span == null) { span = null }; for (x in Span.entries) Chip(trCount(R.plurals.trends_days, x.days), span == x) { span = x } }
                if (packs.size > 1 && (kind == null || kind == HistoryKind.PACK)) SideButton(packs.find { it.first == pack }?.second ?: tr(R.string.filter_any_pack), Modifier.fillMaxWidth()) { picking = true }
            } }
            if (all.isNotEmpty() && lines.isEmpty()) item(key = "none") { Muted(tr(R.string.filter_none)) }
            for (l in lines) item(key = l.kind.name + l.id) { InfoCard(onClick = { if (l.pack != null) go.result(l.pack!!.runner, l.id) else if (l.kind == HistoryKind.CHECK) go.checkResult(l.id) else go.sitting(l.id) }) {
                CardTitle(when (l.kind) { HistoryKind.PACK -> runName(l.pack?.title?.of(lang) ?: "", l.number); HistoryKind.DAILY -> tr(R.string.history_daily); HistoryKind.FREE -> tr(R.string.history_free); HistoryKind.CHECK -> l.check?.let { tr(UiR.string.check_of, tr(it.domain.label)) } ?: tr(R.string.history_check) })
                // A Check is not a test to pass, so its share of right answers says nothing. The result page explains it.
                val share = l.points?.takeIf { l.max > 0 && l.kind != HistoryKind.CHECK }?.let { tr(R.string.history_right, (100 * it / l.max).roundToInt()) }
                Words(listOfNotNull(if (l.questions > 0) trCount(R.plurals.history_questions, l.questions) else null, share, if (l.seconds > 0) clockText(l.seconds.toLong()) else null, if (l.interrupted) tr(R.string.history_interrupted) else null).dotted()); Muted(dayAndTime(l.at))
            } }
        }
        if (picking) PickDialog(tr(R.string.filter_pack), listOf<Pair<String?, CharSequence>>(null to tr(R.string.filter_any_pack)) + packs, pack, { picking = false }) { pack = it; picking = false }
    }
}

@HiltViewModel
class SittingModel @Inject constructor(private val saved: SavedStateHandle, private val engine: EngineStore, private val runs: RunStore, private val past: PastWork, private val book: MistakeBook, private val reviews: ReviewStore, val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>) : ViewModel() {
    val boards: Map<String, BoardView> = views.associateBy { it.kind }; private val id: String = checkNotNull(saved["sitting"])
    /** The place of the question that somebody came for. */
    val first: Int? = saved.get<String>("at")?.toIntOrNull()
    /** Where the questions came from, when the practice has only just ended. It can then begin once more. */
    val source: Pair<String, String?>? = saved.get<String>("bank")?.let { it to saved.get<String>("section") }
    private val mutableInsight = MutableStateFlow<Insight?>(null); val insight: StateFlow<Insight?> = mutableInsight.asStateFlow()
    private val mutableSitting = MutableStateFlow<Sitting?>(null); val sitting: StateFlow<Sitting?> = mutableSitting.asStateFlow()
    private val mutableReported = MutableStateFlow(emptySet<String>()); val reported: StateFlow<Set<String>> = mutableReported.asStateFlow()
    val tags: StateFlow<Map<Place, List<Tag>>> = book.tags(listOf(id)).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    data class Open(val at: Int, val question: Question?)
    val open = MutableStateFlow<Open?>(null)
    init { viewModelScope.launch { val s = engine.sitting(id); mutableSitting.value = s; mutableInsight.value = past.of(s.timed, s.basis, s.at); book.look(s.at) } }
    fun show(at: Int, lang: Lang) { viewModelScope.launch { open.value = mutableSitting.value?.answers?.getOrNull(at)?.let { Open(at, engine.question(it.ref, lang)) } } }
    fun place(a: PastAnswer) = Place(id, a.position)
    fun tap(at: Place, code: Mistake) { viewModelScope.launch { book.tap(at, code) } }
    fun suggest(at: Place, cause: Cause) { viewModelScope.launch { book.suggest(at, cause) } }
    /** A few questions of one kind, straight away. */
    fun practise(skill: String, lang: Lang, onNone: () -> Unit, onRun: (String) -> Unit) { viewModelScope.launch { runs.drill(listOf(skill), lang, KIND)?.let(onRun) ?: onNone() } }
    fun report(item: String) { viewModelScope.launch { reviews.report(item); mutableReported.update { it + item } } }
    fun again(title: Both, lang: Lang, onRun: (String) -> Unit) { viewModelScope.launch { mutableSitting.value?.wrong?.takeIf { it.isNotEmpty() }?.let { onRun(runs.again(id, title, it, lang)) } } }
    private companion object { const val KIND = 10 }
}
private val Sitting.wrong get() = answers.filter { it.right == false && it.there }.map { it.ref }
private val Sitting.basis get() = when (screen) { EngineStore.CHECK -> Basis.MEASURED; EngineStore.DAILY -> Basis.PLANNED; else -> Basis.FIXED }
private val AGAIN = Both("Ulangan dari latihan", "Again: from your practice")

/** The questions of one sitting with the answers that were given. */
@Composable
fun SittingScreen(go: ResultsNavigation, model: SittingModel = hiltViewModel()) {
    val loaded by model.sitting.collectAsStateWithLifecycle(); val open by model.open.collectAsStateWithLifecycle(); val tags by model.tags.collectAsStateWithLifecycle(); val reported by model.reported.collectAsStateWithLifecycle(); val insight by model.insight.collectAsStateWithLifecycle()
    var at by rememberSaveable { mutableIntStateOf(-1) }; var came by rememberSaveable { mutableStateOf(false) }; val lang = langOf()
    LaunchedEffect(at, lang, loaded) { if (at >= 0) model.show(at, lang) else model.open.value = null }
    LaunchedEffect(loaded) { val s = loaded; if (s != null && !came) { came = true; model.first?.let { f -> at = s.answers.indexOfFirst { it.position == f } } } }
    val size = loaded?.answers?.size ?: 0; val one = model.first != null; val close = { if (one) go.back() else at = -1 } // whoever came for one question goes back to where they were
    ScreenFrame(if (at >= 0) "${at + 1}/$size" else tr(R.string.sitting_title), { if (at >= 0) close() else go.back() }, bottom = { if (at >= 0 && !one) RunButtons { SideButton(tr(UiR.string.back), Modifier.weight(1f)) { at-- }; MainButton(tr(UiR.string.answer_next), Modifier.weight(1f)) { at = if (at < size - 1) at + 1 else -1 } } else if (at < 0) model.source?.let { (bank, section) -> RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { go.practiseAgain(bank, section) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = go::back) } } }) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val all = s.answers; if (one && !came) return@ScreenFrame
        if (at >= 0) {
            androidx.activity.compose.BackHandler(onBack = close); NoScreenshots(true); val o = open?.takeIf { it.at == at }
            Box(modifier) { when {
                o == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                o.question == null -> CardList { item { InfoCard { Words(tr(R.string.sitting_gone)) } } }
                else -> CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards) {
                    val q = o.question; val a = all[at]; val place = model.place(a); val id = (a.ref as? QuestionRef.Book)?.id
                    QuestionBody(q, a.answer ?: q.body.response.emptyAnswer(), true, remember(at) { ScrollState(0) }, onCause = { model.suggest(place, it) }, below = {
                        AfterAnswer(a.right == false, tags[place].orEmpty(), { model.tap(place, it) }, { go.skill(a.ref.skill, place.session, place.position) }, id in reported, id?.let { { model.report(it) } })
                    }) {}
                }
            } }
        } else CardList(modifier) {
            if (all.isEmpty()) return@CardList item { InfoCard { Words(tr(R.string.sitting_none)) } }
            item(key = "counts") { InfoCard {
                if (s.at > 0) Muted(dayAndTime(s.at)); Words(tr(R.string.sitting_counts, all.count { it.right == true }, all.count { it.right == false }, all.count { it.right == null }), weight = FontWeight.SemiBold)
                if (s.remarked > 0) StatusLine(UiR.drawable.ic_edit, trCount(UiR.plurals.result_remarked, s.remarked), App.colors.accent)
            } }
            insightCards(insight, s.timed, { at = it }, { go.skill(it) }, { skill, none -> model.practise(skill, lang, none) { go.run(Runner.QUESTIONS, it) } }) {
                if (s.wrong.isNotEmpty()) item(key = "wrong") { WrongAgainCard { model.again(AGAIN, lang) { go.run(Runner.QUESTIONS, it) } } }
            }
            if (tags.isNotEmpty()) item(key = "mistakes") { MistakesCard(tags.values.flatten()) }
            for (i in all.indices) item(key = i) { val a = all[i]; InfoCard(onClick = { at = i }) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val (icon, word, color) = when (a.right) { true -> Triple(UiR.drawable.ic_tick, UiR.string.answer_right, App.colors.good); false -> Triple(UiR.drawable.ic_close, UiR.string.answer_wrong, App.colors.bad); null -> Triple(UiR.drawable.ic_dash, R.string.sitting_void, App.colors.inkSoft) }
                val spoken = tr(word).toString(); Icon(painterResource(icon), null, Modifier.semantics { contentDescription = spoken }, tint = color)
                Column(Modifier.weight(1f)) { Words("${i + 1}. ${skillLabel(a.ref.skill)}", weight = FontWeight.Medium); Muted(listOf(tr(word), clockText(a.millis / 1000)).dotted()) }
            } } }
        }
    }
}
