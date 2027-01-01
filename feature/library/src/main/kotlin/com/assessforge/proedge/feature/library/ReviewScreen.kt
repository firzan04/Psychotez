package com.assessforge.proedge.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.ui.aboveAndroidsButtons
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.question.AnswerArea
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.DuplicatePairEntity
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReviewRow
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.db.SourcePlace
import id.psychotez.content.db.StoredQuestion
import id.psychotez.content.db.Undo
import id.psychotez.content.model.Answer
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Usage
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.asKey
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.short
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ReviewViewModel @Inject constructor(saved: SavedStateHandle, private val dao: LibraryDao, private val questions: QuestionStore, private val review: ReviewStore, val pictures: ContentPictures) : ViewModel() {
    /** A question to look at. [other] is the one that looks the same, only in the group of repeats. */
    class Shown(val question: StoredQuestion, val reason: String?, val place: SourcePlace?, val other: StoredQuestion? = null, val pair: DuplicatePairEntity? = null)
    data class State(val loaded: Boolean = false, val at: Int = 0, val total: Int = 0, val shown: Shown? = null, val answer: Answer? = null, val undo: Undo? = null, val allAtOnce: Int = 0)

    val group: ReviewGroup = ReviewGroup.valueOf(checkNotNull(saved["group"]))
    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var rows: List<ReviewRow> = emptyList(); private var pairs: List<DuplicatePairEntity> = emptyList()
    private var lang = Lang.ID; private var started = false

    fun start(lang: Lang) {
        val again = started && lang == this.lang
        if (again) return
        this.lang = lang; started = true
        viewModelScope.launch { read(); show(state.value.at) }
    }

    private suspend fun read() {
        when (group) {
            ReviewGroup.CONFIRM -> rows = dao.toConfirm()
            ReviewGroup.NO_KEY -> rows = dao.withoutKey()
            ReviewGroup.TEXT -> rows = dao.toCheck()
            ReviewGroup.REPEATS -> pairs = dao.repeats()
        }
        val together = when (group) { ReviewGroup.CONFIRM -> rows.size; ReviewGroup.TEXT -> rows.count { it.reason == FIRST }; else -> 0 }
        mutableState.update { it.copy(total = if (group == ReviewGroup.REPEATS) pairs.size else rows.size, allAtOnce = together, loaded = true) }
    }

    private suspend fun show(at: Int) {
        val shown = if (group == ReviewGroup.REPEATS) pairs.getOrNull(at)?.let { p ->
            val a = questions.load(p.itemA, lang); val b = questions.load(p.itemB, lang)
            if (a == null || b == null) null else Shown(a, null, null, b, p)
        } else rows.getOrNull(at)?.let { row -> questions.load(row.itemId, lang)?.let { Shown(it, row.reason, dao.places(row.itemId).firstOrNull { p -> p.page > 0 }) } }
        val best = shown?.question?.keys?.let { keys -> keys.keys.minOrNull()?.let(keys::get) }
        mutableState.update { it.copy(at = at, shown = shown, answer = shown?.let { s -> best?.asAnswer() ?: s.question.body.response.emptyAnswer() }) }
    }

    fun answer(answer: Answer) = mutableState.update { it.copy(answer = answer) }
    fun skip() { viewModelScope.launch { show(state.value.at + 1) } }

    fun confirm() = decide { shown -> state.value.answer?.asKey(shown.question.body.response)?.let { review.useKey(shown.question.id, it) } }
    fun acceptText() = decide { review.acceptText(listOf(it.question.id)) }
    fun retire() = decide { review.retire(it.question.id) }
    fun decidePair(same: Boolean) = decide { shown -> shown.pair?.let { review.decide(it, same) } }

    fun confirmAll() { viewModelScope.launch {
        val undo = if (group == ReviewGroup.CONFIRM) review.confirmAll(rows.map { it.itemId }) else review.acceptText(rows.filter { it.reason == FIRST }.map { it.itemId })
        mutableState.update { it.copy(undo = undo) }; read(); show(0)
    } }

    fun undo() { viewModelScope.launch {
        val undo = state.value.undo ?: return@launch
        review.undo(undo); mutableState.update { it.copy(undo = null) }; read(); show(state.value.at.coerceAtMost((state.value.total - 1).coerceAtLeast(0)))
    } }

    /** The decided question leaves the list, so the next one moves to its place. */
    private fun decide(act: suspend (Shown) -> Undo?) { viewModelScope.launch {
        val undo = act(state.value.shown ?: return@launch) ?: return@launch
        mutableState.update { it.copy(undo = undo) }; read(); show(state.value.at)
    } }

    private companion object { const val FIRST = "FIRST_IMPORT" }
}

@Composable
fun ReviewScreen(onBack: () -> Unit, model: ReviewViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val lang = textLanguage()
    val snackbar = remember { SnackbarHostState() }; var askAll by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lang) { model.start(lang) }
    UndoBar(state.undo, snackbar, model::undo)
    val shown = state.shown
    ScreenFrame(tr(model.group.title), onBack, snackbar = snackbar, bottom = {
        if (shown != null) Surface(color = App.colors.surface) {
            FlowRow(Modifier.fillMaxWidth().aboveAndroidsButtons().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (model.group) {
                    ReviewGroup.CONFIRM, ReviewGroup.NO_KEY -> MainButton(tr(R.string.review_yes), enabled = state.answer?.asKey(shown.question.body.response) != null, onClick = model::confirm)
                    ReviewGroup.TEXT -> MainButton(tr(R.string.review_text_ok), onClick = model::acceptText)
                    ReviewGroup.REPEATS -> { MainButton(tr(R.string.review_same)) { model.decidePair(true) }; SideButton(tr(R.string.review_different)) { model.decidePair(false) } }
                }
                SideButton(tr(R.string.review_skip), onClick = model::skip)
                if (model.group != ReviewGroup.REPEATS) SideButton(tr(R.string.review_no_question), onClick = model::retire)
            }
        }
    }) { modifier ->
        CompositionLocalProvider(LocalFigures provides model.pictures) {
            CardList(modifier) {
                if (!state.loaded) { item { CircularProgressIndicator() }; return@CardList }
                if (shown == null) { item { InfoCard { StatusLine(UiR.drawable.ic_check, tr(if (state.total == 0) R.string.review_done else R.string.review_skipped, state.total), App.colors.good); MainButton(tr(UiR.string.back), onClick = onBack) } }; return@CardList }
                item {
                    Muted(tr(R.string.review_place, state.at + 1, state.total))
                    LinearProgressIndicator({ state.at.toFloat() / state.total.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                }
                if (state.allAtOnce > 1) item { SideButton(tr(if (model.group == ReviewGroup.CONFIRM) R.string.review_all_keys else R.string.review_all_texts, state.allAtOnce), Modifier.fillMaxWidth()) { askAll = true } }
                item { WhyLine(model.group, shown) }
                shown.place?.let { place -> item(key = "page${shown.question.id}") { InfoCard { Muted(tr(R.string.review_original, titleOf(place.name), place.page)); PagePicture(model.pictures, place.sourceSha256, place.page, shown.question.body.stem.firstWords(), Modifier.fillMaxWidth().height(300.dp)) } } }
                shown.question.conflict?.let { (printed, computed) -> item { WarningLine(tr(R.string.conflict_short, printed.short(shown.question.body), computed.short(shown.question.body))) } }
                questionToRead(shown.question, state.answer, model::answer)
                if (model.group == ReviewGroup.NO_KEY || model.group == ReviewGroup.CONFIRM) item(key = "second${shown.question.id}") { SecondSolution(shown.question, lang, null) { key -> key.asAnswer()?.let(model::answer) } }
                shown.other?.let { other -> item { CardTitle(tr(R.string.review_other)) }; questionToRead(other, null) {} }
            }
        }
    }
    if (askAll) AskDialog(
        tr(if (model.group == ReviewGroup.CONFIRM) R.string.review_all_keys else R.string.review_all_texts, state.allAtOnce), tr(if (model.group == ReviewGroup.CONFIRM) R.string.review_all_keys_text else R.string.review_all_texts_text),
        tr(R.string.review_yes), tr(UiR.string.cancel), { askAll = false }, model::confirmAll,
    )
}

private fun androidx.compose.foundation.lazy.LazyListScope.questionToRead(question: StoredQuestion, answer: Answer?, onAnswer: (Answer) -> Unit) {
    if (question.shared.isNotEmpty()) item { InfoCard { BlockView(question.shared) } }
    item(key = question.id) {
        InfoCard {
            Muted(question.id)
            BlockView(question.body.stem)
            if (question.item.usage == Usage.PRACTICE) AnswerArea(question.body, question.item.type, answer ?: question.key?.asAnswer() ?: question.body.response.emptyAnswer(), mode = if (answer == null) RenderMode.REVIEW else RenderMode.ANSWER, onAnswer = onAnswer)
        }
    }
}

@Composable
private fun WhyLine(group: ReviewGroup, shown: ReviewViewModel.Shown) = when (group) {
    ReviewGroup.CONFIRM -> Muted(tr(if (KeyOrigin.HIGHLIGHT in shown.question.keys) R.string.review_why_highlight else R.string.review_why_key))
    ReviewGroup.NO_KEY -> Muted(tr(R.string.review_why_no_key))
    ReviewGroup.REPEATS -> Muted(tr(R.string.review_why_repeat))
    ReviewGroup.TEXT -> Row { Muted(tr(issueText(shown.reason))) }
}
