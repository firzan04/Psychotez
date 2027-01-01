package com.assessforge.proedge.feature.practice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.PastWork
import com.assessforge.proedge.core.session.Place
import com.assessforge.proedge.core.session.QuestionResult
import com.assessforge.proedge.core.session.RunResult
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.ui.AfterAnswer
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.CompareCard
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.LocalModelHelp
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.MistakesCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ResultCard
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.SaveRun
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.WrongAgainCard
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.insightCards
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.question.Why
import com.assessforge.proedge.ui.runName
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.Cause
import id.psychotez.ai.askWhy
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.pack.Both
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Score
import id.psychotez.progress.EndState
import id.psychotez.review.Change
import id.psychotez.review.Insight
import id.psychotez.review.Mistake
import id.psychotez.review.Share
import id.psychotez.review.Tag
import id.psychotez.review.compare
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore, private val past: PastWork, private val book: MistakeBook, private val reviews: ReviewStore, val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>) : ViewModel() {
    /** @property at when the run before this one was */
    class Before(val at: Long, val number: Int, val change: Change, val now: Share)
    private val runId: String = checkNotNull(saved["run"]); val boards = views.associateBy { it.kind }
    private val mutableResult = MutableStateFlow<RunResult?>(null); val result: StateFlow<RunResult?> = mutableResult.asStateFlow()
    private val mutableBefore = MutableStateFlow<Before?>(null); val before: StateFlow<Before?> = mutableBefore.asStateFlow()
    private val mutableInsight = MutableStateFlow<Insight?>(null); val insight: StateFlow<Insight?> = mutableInsight.asStateFlow()
    private val mutableReported = MutableStateFlow(emptySet<String>()); val reported: StateFlow<Set<String>> = mutableReported.asStateFlow()
    @OptIn(ExperimentalCoroutinesApi::class)
    val tags: StateFlow<Map<Place, List<Tag>>> = mutableResult.filterNotNull().flatMapLatest { r -> book.tags(r.questions.map(r::session).distinct()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    init { viewModelScope.launch(Dispatchers.Default) {
        val r = store.result(runId); mutableResult.value = r
        if (r != null) { mutableInsight.value = past.of(r); book.look(r.run.startedAt); store.before(r)?.let { old -> compare(old.share, r.share, old.pace, r.pace)?.let { mutableBefore.value = Before(old.run.startedAt, old.run.runNo, it, r.share) } } }
    } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
    fun tap(at: Place, code: Mistake) { viewModelScope.launch { book.tap(at, code) } }
    fun suggest(at: Place, cause: Cause) { viewModelScope.launch { book.suggest(at, cause) } }
    /** A few questions of one kind, straight away. */
    fun practise(skill: String, lang: Lang, onNone: () -> Unit, onRun: (String) -> Unit) { viewModelScope.launch { store.drill(listOf(skill), lang, KIND)?.let(onRun) ?: onNone() } }
    fun report(id: String) { viewModelScope.launch { reviews.report(id); mutableReported.update { it + id } } }
    /** Questions of this run once more, without a clock. */
    fun again(wrongOnly: Boolean, lang: Lang, onRun: (String) -> Unit) { viewModelScope.launch {
        val r = mutableResult.value ?: return@launch; val refs = if (wrongOnly) r.missed else r.questions.filter { it.question != null }.map { it.ref }; val t = r.pack.title
        if (refs.isNotEmpty()) onRun(store.again(r.pack.id, if (r.loose) t else Both("Ulangan: ${t.id}", "Again: ${t.en}"), refs, lang))
    } }
    private companion object { const val KIND = 10 }
}

/** @param onSkill opens the page of one kind of question. @param onAgain opens the page of a pack. @param onRun opens a run that has just begun. @param onTrick opens the notes about a kind of question, with the answer that they are about */
@Composable
fun ResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, onRun: (String) -> Unit, onTrick: (skill: String, session: String, position: Int) -> Unit, onSkill: (String) -> Unit, model: ResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf<Int?>(null) }; val r = result
    if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards) {
        val at = open
        if (at != null && at in r.questions.indices) Review(r, at, model, onTrick, { open = it }) { open = null }
        else Summary(r, model, onBack, { if (r.loose) model.again(false, r.lang, onRun) else onAgain(r.pack.id) }, { model.again(true, r.lang, onRun) }, onSkill, onRun) { open = it }
    }
}

@Composable
private fun Summary(r: RunResult, model: ResultModel, onBack: () -> Unit, onAgain: () -> Unit, onWrongAgain: () -> Unit, onSkill: (String) -> Unit, onRun: (String) -> Unit, onOpen: (Int) -> Unit) = ScreenFrame(runName(r.pack.title.of(langOf()), r.run.runNo), onBack, bottom = {
    RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f), onClick = onAgain); MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) }
}) { modifier ->
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val lang = langOf(); val total = r.total; val before by model.before.collectAsStateWithLifecycle(); val tags by model.tags.collectAsStateWithLifecycle(); val insight by model.insight.collectAsStateWithLifecycle()
    CardList(modifier) {
        item(key = "total") {
            ResultCard {
                RunFacts(r.run.endState == EndState.INTERRUPTED, r.factor)
                if (total.all > 0) {
                    Words(tr(R.string.brief_points, format.format(total.points), total.all), style = MaterialTheme.typography.headlineSmall.tabular(), weight = FontWeight.Bold)
                    if (r.pack.wrongPoints < 0) Words(tr(R.string.result_plain, format.format(total.plain)))
                    Counts(total)
                }
                if (total.unscored > 0) Words(tr(R.string.result_unscored, total.unscored))
                val seen = r.questions.count { it.slot.seen }; if (seen > 0) Muted(tr(R.string.result_time, clockText(total.activeMs / 1000), clockText(total.activeMs / 1000 / seen)))
                if (r.remarked > 0) StatusLine(UiR.drawable.ic_edit, trCount(UiR.plurals.result_remarked, r.remarked), App.colors.accent)
            }
        }
        insightCards(insight, r.timed, onOpen, onSkill, { skill, none -> model.practise(skill, r.lang, none, onRun) }) {
            if (r.missed.isNotEmpty()) item(key = "wrong") { WrongAgainCard(onWrongAgain) }
            before?.let { b -> item(key = "before") { CompareCard(b.change, b.now, listOf(tr(UiR.string.run_name, r.pack.title.of(lang), b.number), dayText(b.at)).dotted()) } }
            if (r.pack.sections.size > 1) item(key = "parts") { InfoCard { CardTitle(tr(R.string.result_parts)); r.pack.sections.forEachIndexed { i, s -> val score = r.score(i); Column { Words(s.title.of(lang), weight = FontWeight.Medium); if (score.all > 0) Counts(score); if (score.unscored > 0) Muted(tr(R.string.result_unscored, score.unscored)) } } } }
        }
        if (tags.isNotEmpty()) item(key = "mistakes") { MistakesCard(tags.values.flatten()) }
        if (r.away.isNotEmpty()) item(key = "away") { AwayCard(r.away.map { it.position + 1 to it.ms }) }
        item(key = "prepare") { remember(r, lang) { r.questions.mapNotNull { q -> q.question?.askWhy(q.answer, lang) } }.let { LocalModelHelp.current?.Prepare(it) } }
        item(key = "note") { NoteCard(r.run.note.orEmpty(), model::note) }
        item(key = "files") { SaveRun(r.run.runId) }
        item(key = "list") {
            InfoCard {
                CardTitle(tr(R.string.result_list)); Muted(tr(R.string.result_questions_text))
                r.questions.forEachIndexed { i, q -> Line(i, q, r.pack.sections.size > 1) { onOpen(i) } }
            }
        }
    }
}
@Composable
private fun dayText(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))

@Composable
private fun Counts(s: Score) = Muted(tr(R.string.result_counts, s.right, s.wrong, s.empty))

@Composable
private fun Line(i: Int, q: QuestionResult, parts: Boolean, onOpen: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    val (icon, word, color) = look(q)
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
    Words((if (parts) "${q.part + 1}." else "") + "${(if (parts) q.position else i) + 1}", weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.tabular())
    Words(tr(word), Modifier.weight(1f), color = color)
    if (q.slot.flagged) Icon(painterResource(UiR.drawable.ic_flag_on), tr(R.string.run_with_flag).toString(), Modifier.size(18.dp), tint = App.colors.warn)
    Words(clockText(q.mark.activeMs / 1000), color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium.tabular())
}

@Composable
private fun look(q: QuestionResult) = when {
    q.question == null -> Triple(UiR.drawable.ic_dash, R.string.result_gone, App.colors.inkSoft)
    q.mark.fraction == null -> Triple(if (q.mark.empty) UiR.drawable.ic_dash else UiR.drawable.ic_check, if (q.mark.empty) R.string.result_empty else R.string.run_answered, App.colors.inkSoft)
    q.mark.empty -> Triple(UiR.drawable.ic_dash, R.string.result_empty, App.colors.inkSoft)
    q.mark.right -> Triple(UiR.drawable.ic_tick, R.string.result_right, App.colors.good)
    (q.mark.fraction ?: 0.0) > 0 -> Triple(UiR.drawable.ic_dash, R.string.result_partly, App.colors.warn)
    else -> Triple(UiR.drawable.ic_close, R.string.result_wrong, App.colors.bad)
}

@Composable
private fun Review(r: RunResult, at: Int, model: ResultModel, onTrick: (String, String, Int) -> Unit, onOpen: (Int) -> Unit, onClose: () -> Unit) {
    val tags by model.tags.collectAsStateWithLifecycle(); val reported by model.reported.collectAsStateWithLifecycle()
    val q = r.questions[at]; val place = Place(r.session(q), q.position); BackHandler(onBack = onClose); NoScreenshots(q.question?.imported == true)
    ScreenFrame(tr(R.string.practice_place, at + 1, r.questions.size), onClose, bottom = { RunButtons { SideButton(tr(R.string.run_previous), Modifier.weight(1f), enabled = at > 0) { onOpen(at - 1) }; MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), enabled = at < r.questions.lastIndex) { onOpen(at + 1) } } }) { modifier ->
        androidx.compose.runtime.key(at) { CardList(modifier) {
            item(key = "q$at") {
                val question = q.question
                if (question == null) InfoCard { Words(tr(R.string.run_book_gone)) } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val (icon, word, color) = look(q); StatusLine(icon, tr(word).toString() + " · " + clockText(q.mark.activeMs / 1000) + if (q.slot.timedOut) " · " + tr(R.string.result_timed_out) else "", color)
                    QuestionPane(question.shared, question.body, question.type, q.answer ?: question.body.response.emptyAnswer(), mode = RenderMode.REVIEW, key = question.key, task = question.task)
                    Why(question, q.answer) { model.suggest(place, it) }
                    val id = (q.ref as? QuestionRef.Book)?.id
                    AfterAnswer(q.mark.fraction != null && !q.mark.right, tags[place].orEmpty(), { model.tap(place, it) }, { onTrick(q.ref.skill, place.session, place.position) }, id in reported, id?.let { { model.report(it) } })
                }
            }
        } }
    }
}
