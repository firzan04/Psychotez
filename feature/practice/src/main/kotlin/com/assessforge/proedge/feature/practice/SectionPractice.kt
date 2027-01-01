package com.assessforge.proedge.feature.practice

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.FreePractice
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskModel
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.aboveAndroidsButtons
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.askWhy
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.StoredQuestion
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isRight
import id.psychotez.content.model.score
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Questions of one section, one by one, with the answer after each. */
@HiltViewModel
class SectionPracticeModel @Inject constructor(private val saved: SavedStateHandle, private val dao: LibraryDao, private val questions: QuestionStore, private val log: FreePractice, val pictures: ContentPictures) : ViewModel() {
    data class State(val loaded: Boolean = false, val at: Int = 0, val total: Int = 0, val question: StoredQuestion? = null, val answer: Answer? = null, val checked: Double? = null, val right: Int = 0)

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var ids: List<String> = emptyList(); private var lang: Lang? = null
    /** Names this sitting in the history. Answers after "Once more" belong to a new one. */
    private var sitting: String = saved["sitting"] ?: newSitting()
    private var shownAt = 0L

    private fun newSitting() = UUID.randomUUID().toString().also { saved["sitting"] = it }

    fun start(lang: Lang) {
        if (this.lang == lang) return
        this.lang = lang
        viewModelScope.launch {
            if (ids.isEmpty()) ids = saved.get<Array<String>>("ids")?.toList() ?: dao.ready(checkNotNull(saved["bank"]), saved["section"]).shuffled().take(MOST).also { saved["ids"] = it.toTypedArray() }
            mutableState.update { it.copy(total = ids.size, loaded = true) }
            show(saved["at"] ?: 0, keep = true)
        }
    }

    private suspend fun show(at: Int, keep: Boolean = false) {
        saved["at"] = at
        val question = ids.getOrNull(at)?.let { questions.load(it, lang!!) }
        shownAt = SystemClock.elapsedRealtime()
        mutableState.update { it.copy(at = at, question = question, answer = it.answer.takeIf { keep } ?: question?.body?.response?.emptyAnswer(), checked = it.checked.takeIf { keep }) }
    }

    fun answer(answer: Answer) = mutableState.update { if (it.checked != null) it else it.copy(answer = answer) }
    fun check() {
        val s = state.value; val question = s.question ?: return; val key = question.key ?: return; val answer = s.answer ?: return; if (s.checked != null) return
        val part = score(question.body, key, answer); val right = isRight(part, key); val millis = SystemClock.elapsedRealtime() - shownAt; val run = sitting
        mutableState.update { it.copy(checked = part, right = it.right + if (right) 1 else 0) }
        viewModelScope.launch { withContext(NonCancellable) { log.answered(run, s.at, question.id, answer, right, millis, lang!!) } }
    }
    fun next() { viewModelScope.launch { show(state.value.at + 1) } }
    fun again() { viewModelScope.launch { sitting = newSitting(); ids = ids.shuffled(); saved["ids"] = ids.toTypedArray(); mutableState.update { it.copy(right = 0) }; show(0) } }

    private companion object { const val MOST = 40 }
}

@Composable
fun SectionPracticeScreen(onBack: () -> Unit, model: SectionPracticeModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val lang = if (LocalConfiguration.current.locales[0].language in setOf("in", "id")) Lang.ID else Lang.EN
    LaunchedEffect(lang) { model.start(lang) }
    val question = state.question; val answer = state.answer
    ScreenFrame(if (question == null) tr(R.string.practice_title) else tr(R.string.practice_place, state.at + 1, state.total), onBack, bottom = {
        if (question != null && answer != null) Surface(color = App.colors.surface) {
            Row(Modifier.fillMaxWidth().aboveAndroidsButtons().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.checked == null) MainButton(tr(UiR.string.answer_check), Modifier.weight(1f), enabled = question.body.response.isComplete(answer), onClick = model::check)
                else MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), onClick = model::next)
            }
        }
    }) { modifier ->
        CompositionLocalProvider(LocalFigures provides model.pictures) {
            CardList(modifier) {
                if (!state.loaded) { item { CircularProgressIndicator() }; return@CardList }
                if (question == null || answer == null) {
                    item {
                        InfoCard {
                            if (state.total == 0) Muted(tr(R.string.practice_none)) else {
                                CardTitle(tr(R.string.practice_result, state.right, state.total))
                                Muted(tr(R.string.practice_result_text))
                                MainButton(tr(R.string.practice_again), Modifier.fillMaxWidth(), onClick = model::again)
                            }
                            SideButton(tr(UiR.string.back), Modifier.fillMaxWidth(), onClick = onBack)
                        }
                    }
                    return@CardList
                }
                item(key = "bar") { LinearProgressIndicator({ state.at.toFloat() / state.total }, Modifier.fillMaxWidth()) }
                item(key = question.id) { QuestionPane(question.shared, question.body, question.item.type, answer, mode = if (state.checked == null) RenderMode.ANSWER else RenderMode.REVIEW, key = question.key.takeIf { state.checked != null }, task = question.task, onAnswer = model::answer) }
                state.checked?.let { part -> item(key = "why") {
                    InfoCard {
                        val good = question.key?.let { isRight(part, it) } == true
                        StatusLine(if (good) UiR.drawable.ic_tick else UiR.drawable.ic_close, if (good) tr(UiR.string.answer_right) else if (part > 0) tr(UiR.string.answer_partly, (part * 100).toInt()) else tr(UiR.string.answer_wrong), if (good) App.colors.good else App.colors.bad)
                        if (question.explanation.isNotEmpty()) BlockView(question.explanation, style = MaterialTheme.typography.bodyLarge) else Words(tr(UiR.string.answer_no_why))
                        question.hint?.let { HintPart(it) }
                    }
                } }
                if (state.checked != null) item(key = "model") { val lang = langOf(); remember(question, answer, lang) { question.asQuestion().askWhy(answer, lang) }?.let { AskModel(it) } }
            }
        }
    }
}

/** How to go about questions of this kind. Closed at first, because it is the same for the whole section. */
@Composable
private fun HintPart(hint: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    SideButton(tr(if (open) UiR.string.answer_hint_close else UiR.string.answer_hint)) { open = !open }
    if (open) Words(hint)
}
