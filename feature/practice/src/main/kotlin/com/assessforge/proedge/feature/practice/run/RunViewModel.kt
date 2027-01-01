package com.assessforge.proedge.feature.practice.run

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.Question
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.SpeechPlayer
import com.assessforge.proedge.ui.question.BoardView
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Response
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isEmpty
import id.psychotez.pack.Phase
import id.psychotez.pack.Run
import id.psychotez.pack.RunMode
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One running pack. All decisions are made by [Run]; this class only brings touches, the clock and the sound to it. */
@HiltViewModel
class RunViewModel @Inject constructor(
    private val saved: SavedStateHandle, private val store: RunStore, private val clock: SessionClock, private val audio: UnifiedAudioEngine,
    val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>,
) : ViewModel() {
    val runId: String = checkNotNull(saved["run"])
    val boards: Map<String, BoardView> = views.associateBy { it.kind }

    /** @property question belongs to the place [part], [at]. Null while it loads, or when its book is gone */
    data class State(val run: Run? = null, val part: Int = -1, val at: Int = -1, val question: Question? = null, val loaded: Boolean = false, val over: Boolean = false, val busy: Boolean = false)

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var live: LiveRun? = null
    /** Strokes on the scratchpad, by question. They are gone when the test ends. */
    val drawings = mutableStateMapOf<Pair<Int, Int>, List<Stroke>>()
    val openTab = mutableIntStateOf(0)
    private var shownAt = 0L

    init {
        viewModelScope.launch {
            val run = store.open(runId)
            if (run == null) { mutableState.value = State(loaded = true, over = true); return@launch }
            live = run
            launch { run.state.collect { r -> mutableState.value = mutableState.value.copy(run = r) } }
            launch { run.ended.first { it }; mutableState.value = mutableState.value.copy(over = true) }
            launch { run.state.map { Triple(it.part, it.at, it.parts[it.part].slots.size > it.at) }.distinctUntilChanged().collect { (part, at, there) -> if (there) show(run, part, at) } }
            launch { while (true) { val ms = run.remaining(); val r = run.state.value; if (r.phase == Phase.FINISHED) break; if (ms != null && ms <= 0 && (r.phase == Phase.RUNNING || r.phase == Phase.OVERVIEW)) { audio.stop(); run.timeUp() } else delay(ms?.coerceIn(10, 250) ?: 250) } }
        }
    }

    private suspend fun show(run: LiveRun, part: Int, at: Int) {
        val q = run.question(part, at); shownAt = clock.elapsed(); openTab.intValue = q?.tab ?: openTab.intValue
        // The user has to open the right tab alone, as in the real test. Only a new set of texts starts at the first tab.
        if (q != null && q.tab != null && run.state.value.mode == RunMode.SIMULATION) openTab.intValue = saved["tab"] ?: 0
        mutableState.value = mutableState.value.copy(part = part, at = at, question = q, loaded = true)
    }

    fun remaining(): Long? = live?.remaining()
    fun holdAge(): Long = live?.let { it.state.value.activeNow(it.now) } ?: 0

    val answer: Answer? get() = state.value.run?.slots?.getOrNull(state.value.at)?.answer ?: state.value.question?.body?.response?.emptyAnswer()
    fun isComplete(): Boolean { val s = state.value; return s.question?.body?.response?.let { r -> answer?.let(r::isComplete) } == true }
    /** One tap is the answer. Only where the clock leaves no time for a second button. */
    val quick: Boolean get() = state.value.run?.let { r -> r.mode == RunMode.SIMULATION && r.section.count == null && state.value.question?.type == ItemType.SINGLE_CHOICE } == true

    fun onAnswer(answer: Answer) {
        val run = live ?: return; val s = state.value; val q = s.question ?: return
        if (run.state.value.at != s.at || run.state.value.part != s.part) return              // a late touch on the question before
        run.answer(answer)
        if (quick) submit() else if (q.type == ItemType.LIKERT && run.state.value.mode == RunMode.SIMULATION) { val at = s.at; viewModelScope.launch { delay(LIKERT_MS); if (run.state.value.at == at && state.value.at == at) submit() } }
    }

    fun submit() = act { run ->
        // A second tap on the button must not hand in the next question.
        if (clock.elapsed() - shownAt < GUARD_MS) return@act
        val s = state.value; val play = s.question?.body?.response as? Response.Play
        if (play != null) { val before = (answer as? Answer.Play)?.state; val after = boards[play.kind]?.finish(play.task, before); if (after != null && after != before) run.answer(Answer.Play(after)) }
        if (s.question?.tab != null) run.log("answered_on_tab", """{"open":${openTab.intValue},"right":${s.question.tab}}""")
        audio.stop(); run.submit()
    }
    fun skip() = act { audio.stop(); it.skip() }
    /** Forward in a format that lets the user come back. */
    fun forward() { val r = state.value.run ?: return; if (isComplete()) submit() else act { run -> if (r.at < r.slots.lastIndex) run.goTo(r.at + 1) else run.overview() } }
    fun goTo(at: Int) = act { audio.stop(); it.goTo(at) }
    fun overview() = act { audio.stop(); it.overview() }
    fun next() = act { it.next() }
    fun begin() = act { saved["tab"] = 0; it.begin() }
    fun endPart() = act { it.endPart() }
    fun flag() = act { it.flag() }
    fun pause() = act { audio.stop(); it.pause() }
    fun resume() = act { it.resume() }
    fun end(onDone: () -> Unit) { act { audio.stop(); it.end(); onDone() } }
    fun left() { audio.stop(); val run = live ?: return; viewModelScope.launch { withContext(NonCancellable) { run.left() } } }
    fun back() { val run = live ?: return; viewModelScope.launch { run.back() } }
    fun onTab(tab: Int) { saved["tab"] = tab; live?.log("tab_opened", """{"tab":$tab}""") }

    private var acting: Job? = null
    private fun act(step: suspend (LiveRun) -> Unit) {
        val run = live ?: return; if (acting?.isActive == true) return
        acting = viewModelScope.launch { val slow = launch { delay(150); mutableState.value = mutableState.value.copy(busy = true) }; try { step(run) } finally { slow.cancel(); mutableState.value = mutableState.value.copy(busy = false) } }
    }

    /** In a simulation a dialogue is heard once, also by somebody who closes the app and comes back. */
    val speech = object : SpeechPlayer {
        override var speaking by mutableStateOf(false); private set
        private val played = mutableStateMapOf<Int, Unit>().apply { saved.get<IntArray>("played")?.forEach { put(it, Unit) } }
        private val training get() = state.value.run?.mode == RunMode.TRAINING
        private val now get() = state.value.question?.shared?.filterIsInstance<Block.Speech>()?.firstOrNull()?.hashCode()
        override val playsLeft get() = if (training) null else if (now in played) 0 else 1
        override val showWords get() = state.value.run?.phase == Phase.CHECKED
        override fun play(lines: List<Block.Line>, speed: Float) {
            if (speaking) return; now?.let { played[it] = Unit; saved["played"] = played.keys.toIntArray() }; speaking = true
            talk = viewModelScope.launch { try { for (line in lines) if (audio.speak(line.text, if (line.voice == "A") "en-US" else "en-GB", speed) is com.assessforge.proedge.core.audio.SpeechResult.Interrupted) break else delay(250) } finally { speaking = false } }
        }
        private var talk: Job? = null
        override fun stop() { talk?.cancel(); audio.stop() }
    }
    override fun onCleared() { audio.stop() }

    private companion object { const val GUARD_MS = 300L; const val LIKERT_MS = 250L }
}

/** Something that the question needs before the main button works. Null when nothing is missing. */
internal fun Answer?.touched() = this != null && !isEmpty()
