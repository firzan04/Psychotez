package com.assessforge.proedge.feature.results

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.CheckWork
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.QuestionBody
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Answer
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.engine.AbilityDomain
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One Check: about sixteen questions in one field, each with its own clock and no word about right or wrong. */
@HiltViewModel
class CheckModel @Inject constructor(private val saved: SavedStateHandle, private val engine: EngineStore, private val clock: SessionClock, val pictures: ContentPictures) : ViewModel() {
    val domain: AbilityDomain? = saved.get<String>("domain")?.let(AbilityDomain::valueOf); val placement: Boolean = saved["placement"] ?: false
    /** @property over the Check has ended and its result can be shown. @property replaced the last question went, because the person was away */
    data class State(val work: CheckWork.Ask? = null, val answer: Answer? = null, val loaded: Boolean = false, val replaced: Boolean = false, val over: String? = null)

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var id: String? get() = saved["check"]; set(v) { saved["check"] = v }
    private var lang: Lang? = null; private var acting: Job? = null; private var since = clock.elapsed(); private var active = 0L; private var away = false; private var shownAt = 0L

    private fun millis() = active + if (away) 0 else clock.elapsed() - since
    fun remaining(): Long? = state.value.work?.let { it.closesAfterMs - millis() }

    init { viewModelScope.launch { while (true) { delay(100); if (!away && acting?.isActive != true && (remaining() ?: 1) <= 0) act { hand(false) } } } }

    fun open(lang: Lang) {
        val first = this.lang == null; val same = this.lang == lang; this.lang = lang
        val id = id ?: return mutableState.update { it.copy(loaded = true) }
        if (first) act { val long = engine.checkBack(id); show(id); if (long) replace() }
        else if (!same) viewModelScope.launch { state.value.work?.let { w -> engine.question(w.ref, lang)?.let { q -> mutableState.update { s -> s.copy(work = s.work?.let { CheckWork.Ask(it.checkId, it.domain, it.placement, it.number, it.ref, q, it.seconds, it.closesAfterMs) }) } } } }
    }
    fun start() = act { val d = domain ?: return@act; val new = engine.startCheck(d, placement, saved["slot"]); id = new; show(new) }

    private suspend fun show(id: String, replaced: Boolean = false) {
        engine.checkShown(id)
        when (val w = engine.checkWork(id, lang!!)) {
            is CheckWork.Ask -> {
                // The same question after a restart keeps its answer. Its clock starts again, because nobody knows how long the app was gone.
                val same = saved.get<String>("item") == w.ref.id; val answer = if (same) saved.get<String>("answer")?.let { ContentJson.decodeFromString(Answer.serializer(), it) } else null
                if (!same) { saved["item"] = w.ref.id; saved.remove<String>("answer"); saved["id"] = UUID.randomUUID().toString() }
                active = 0; since = clock.elapsed(); shownAt = since; mutableState.value = State(w, answer ?: w.question.body.response.emptyAnswer(), true, replaced)
            }
            is CheckWork.Done -> mutableState.value = State(loaded = true, over = id)
            null -> mutableState.value = State(loaded = true, over = "")
        }
    }
    fun onAnswer(answer: Answer) { if (state.value.work == null) return; saved["answer"] = ContentJson.encodeToString(Answer.serializer(), answer); mutableState.update { it.copy(answer = answer) } }
    fun next() { if (clock.elapsed() - shownAt >= GUARD_MS) act { hand(false) } }
    private suspend fun replace() = hand(true)
    private suspend fun hand(left: Boolean) {
        val w = state.value.work ?: return; val given = state.value.answer?.takeIf { !left && w.question.body.response.isComplete(it) }
        engine.answerCheck(w, given, millis(), left, lang!!, saved["id"]!!); show(w.checkId, left)
    }
    private fun act(step: suspend () -> Unit) { if (acting?.isActive == true) return; acting = viewModelScope.launch { step() } }

    fun left() { if (away) return; active = millis(); away = true; val id = id ?: return; viewModelScope.launch { withContext(NonCancellable) { engine.checkLeft(id) } } }
    fun back() { away = false; since = clock.elapsed(); val id = id ?: return; act { if (engine.checkBack(id)) replace() else if (engine.check(id)?.endSeq != null) show(id) } }
    fun end() { act { id?.let { engine.endCheck(it); show(it) } } }

    private companion object { const val GUARD_MS = 300L }
}

@Composable
fun CheckScreen(go: ResultsNavigation, model: CheckModel = hiltViewModel()) {
    val s by model.state.collectAsStateWithLifecycle(); val lang = langOf(); var leaving by rememberSaveable { mutableStateOf(false) }; val w = s.work
    LifecycleResumeEffect(lang) { model.open(lang); onPauseOrDispose { } }
    LaunchedEffect(s.over) { s.over?.let { if (it.isEmpty()) go.back() else go.checkOver(it) } }
    WhileAway(model::left, model::back); BackHandler(w != null) { leaving = true }; NoScreenshots(w != null); if (w != null) KeepAwake()
    if (leaving && w != null) LeaveDialog(tr(R.string.check_leave), { leaving = false }, { leaving = false; model.left(); go.back() }) { leaving = false; model.end() }
    val title = (w?.domain ?: model.domain)?.let { tr(UiR.string.check_of, tr(it.label)) } ?: ""
    CompositionLocalProvider(LocalFigures provides model.pictures) {
        Column(Modifier.fillMaxSize().background(App.colors.background)) {
            RunBar(if (w == null) title else if (w.placement) "${w.number}/$PLACEMENT" else tr(R.string.check_number, w.number), { if (w == null) go.back() else leaving = true }, clock = model::remaining.takeIf { w != null })
            val body = Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding()
            when {
                !s.loaded || s.over != null -> Box(body, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                w == null -> {
                    Column(body.verticalScroll(rememberScrollState()).padding(16.dp)) { InfoCard {
                        CardTitle(tr(if (model.placement) R.string.rules_placement else R.string.rules_check))
                        for (line in listOf(R.string.rules_1, R.string.rules_2, R.string.rules_3, R.string.rules_4)) StatusLine(UiR.drawable.ic_tick, tr(line), App.colors.accent)
                        Muted(tr(R.string.rules_honest))
                    } }
                    RunButtons { MainButton(tr(UiR.string.check_begin), Modifier.weight(1f), onClick = model::start) }
                }
                else -> {
                    Column(body, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (s.replaced) Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { StatusLine(UiR.drawable.ic_warning, tr(R.string.check_replaced), App.colors.warn) }
                        val scroll = remember(w.ref.id) { ScrollState(0) }; Box(Modifier.weight(1f)) { s.answer?.let { QuestionBody(w.question, it, false, scroll, onAnswer = model::onAnswer) } }
                    }
                    RunButtons { MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), enabled = s.answer?.let { w.question.body.response.isComplete(it) } == true, onClick = model::next) }
                }
            }
        }
    }
}

internal const val PLACEMENT = 6
