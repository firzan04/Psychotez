package com.assessforge.proedge.feature.practice

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.aboveAndroidsButtons
import com.assessforge.proedge.ui.clockText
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Questions of one section, one by one, with the answer after each. The end is the page of this sitting, which shows all that it has to teach. */
@HiltViewModel
class SectionPracticeModel @Inject constructor(private val saved: SavedStateHandle, private val dao: LibraryDao, private val questions: QuestionStore, private val log: FreePractice, val pictures: ContentPictures) : ViewModel() {
    data class State(val loaded: Boolean = false, val at: Int = 0, val total: Int = 0, val question: StoredQuestion? = null, val answer: Answer? = null, val checked: Double? = null, val millis: Long = 0, val given: Int = 0)

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var ids: List<String> = emptyList(); private var lang: Lang? = null
    val bank: String = checkNotNull(saved["bank"]); val section: String? = saved["section"]
    /** Names this sitting in the history. */
    private val sitting: String = saved["sitting"] ?: UUID.randomUUID().toString().also { saved["sitting"] = it }
    private var saving: Job? = null

    // Only the time in the app counts. It goes on where it was when Android has ended the app in the meantime.
    private var since = SystemClock.elapsedRealtime(); private var away = false
    private var active: Long get() = saved["active"] ?: 0; set(v) { saved["active"] = v }
    private fun millis() = active + if (away) 0 else SystemClock.elapsedRealtime() - since
    fun left() { if (!away) { active = millis(); away = true } }
    fun back() { away = false; since = SystemClock.elapsedRealtime() }

    fun start(lang: Lang) {
        if (this.lang == lang) return
        this.lang = lang
        viewModelScope.launch {
            if (ids.isEmpty()) ids = saved.get<Array<String>>("ids")?.toList() ?: dao.ready(bank, section).shuffled().take(MOST).also { saved["ids"] = it.toTypedArray() }
            mutableState.update { it.copy(total = ids.size, loaded = true, given = saved["given"] ?: 0) }
            show(saved["at"] ?: 0, keep = true)
        }
    }

    private suspend fun show(at: Int, keep: Boolean = false) {
        saved["at"] = at
        val question = ids.getOrNull(at)?.let { questions.load(it, lang!!) }
        if (!keep) { active = 0; since = SystemClock.elapsedRealtime() }
        mutableState.update { it.copy(at = at, question = question, answer = it.answer.takeIf { keep } ?: question?.body?.response?.emptyAnswer(), checked = it.checked.takeIf { keep }) }
    }

    fun answer(answer: Answer) = mutableState.update { if (it.checked != null) it else it.copy(answer = answer) }
    fun check() {
        val s = state.value; val question = s.question ?: return; val key = question.key ?: return; val answer = s.answer ?: return; if (s.checked != null) return
        val part = score(question.body, key, answer); val right = isRight(part, key); val millis = millis()
        mutableState.update { it.copy(checked = part, millis = millis, given = it.given + 1) }; saved["given"] = state.value.given
        saving = viewModelScope.launch { withContext(NonCancellable) { log.answered(sitting, s.at, question.id, answer, right, millis, lang!!) } }
    }
    /** After the last question comes the page of this sitting. */
    fun next(onOver: (String) -> Unit) { if (state.value.at + 1 >= ids.size) over(onOver) else viewModelScope.launch { show(state.value.at + 1) } }
    /** The page opens when the last answer is saved. */
    fun over(onOver: (String) -> Unit) { viewModelScope.launch { saving?.join(); onOver(sitting) } }

    private companion object { const val MOST = 40 }
}

/** @param onOver opens the page of the sitting that has just ended */
@Composable
fun SectionPracticeScreen(onBack: () -> Unit, onOver: (sitting: String, bank: String, section: String?) -> Unit, model: SectionPracticeModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val lang = langOf()
    LaunchedEffect(lang) { model.start(lang) }; WhileAway(model::left, model::back)
    val question = state.question; val answer = state.answer; val over = { sitting: String -> onOver(sitting, model.bank, model.section) }
    // Whoever has answered something and leaves sees what it says, and goes back from there.
    val leave = { if (state.given > 0) model.over(over) else onBack() }; BackHandler(state.given > 0) { leave() }
    ScreenFrame(if (question == null) tr(R.string.practice_title) else tr(R.string.practice_place, state.at + 1, state.total), leave, actions = { if (state.given > 0 && question != null) TextButton(leave) { Words(tr(R.string.practice_finish), weight = FontWeight.SemiBold) } }, bottom = {
        if (question != null && answer != null) Surface(color = App.colors.surface) {
            Row(Modifier.fillMaxWidth().aboveAndroidsButtons().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.checked == null) MainButton(tr(UiR.string.answer_check), Modifier.weight(1f), enabled = question.body.response.isComplete(answer), onClick = model::check)
                else MainButton(tr(if (state.at + 1 < state.total) UiR.string.answer_next else R.string.practice_over), Modifier.weight(1f)) { model.next(over) }
            }
        }
    }) { modifier ->
        CompositionLocalProvider(LocalFigures provides model.pictures) {
            CardList(modifier) {
                if (!state.loaded) { item { CircularProgressIndicator() }; return@CardList }
                if (question == null || answer == null) { item { InfoCard { Muted(tr(R.string.practice_none)); SideButton(tr(UiR.string.back), Modifier.fillMaxWidth(), onClick = onBack) } }; return@CardList }
                item(key = "bar") { LinearProgressIndicator({ state.at.toFloat() / state.total }, Modifier.fillMaxWidth()) }
                item(key = question.id) { QuestionPane(question.shared, question.body, question.item.type, answer, mode = if (state.checked == null) RenderMode.ANSWER else RenderMode.REVIEW, key = question.key.takeIf { state.checked != null }, task = question.task, onAnswer = model::answer) }
                state.checked?.let { part -> item(key = "why") {
                    InfoCard {
                        val good = question.key?.let { isRight(part, it) } == true
                        StatusLine(if (good) UiR.drawable.ic_tick else UiR.drawable.ic_close, if (good) tr(UiR.string.answer_right) else if (part > 0) tr(UiR.string.answer_partly, (part * 100).toInt()) else tr(UiR.string.answer_wrong), if (good) App.colors.good else App.colors.bad)
                        question.item.targetSeconds.takeIf { it > 0 }?.let { t -> Muted(tr(R.string.practice_time, clockText(state.millis / 1000), clockText(t.toLong()))) }
                        if (question.explanation.isNotEmpty()) BlockView(question.explanation, style = MaterialTheme.typography.bodyLarge) else Words(tr(UiR.string.answer_no_why))
                        question.hint?.let { HintPart(it) }
                    }
                } }
                if (state.checked != null) item(key = "model") { remember(question, answer, lang) { question.asQuestion().askWhy(answer, lang) }?.let { AskModel(it) } }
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
