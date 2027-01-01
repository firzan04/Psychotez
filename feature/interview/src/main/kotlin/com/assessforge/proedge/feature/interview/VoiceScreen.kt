package com.assessforge.proedge.feature.interview

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.MediaKind
import com.assessforge.proedge.core.media.CaptionKind
import com.assessforge.proedge.core.media.VoiceAnswer
import com.assessforge.proedge.core.media.VoiceLevel
import com.assessforge.proedge.core.media.VoiceLink
import com.assessforge.proedge.core.media.WavFile
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.Story
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.Volume
import id.psychotez.interview.volume
import id.psychotez.progress.EndState
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

enum class VoicePart { READY, ASKING, LISTENING, PAUSED }
/** @property followUp 0 for the question itself, 1 for the one after the answer */
data class VoiceState(val run: Interview, val at: Int, val followUp: Int = 0, val prompt: InterviewPrompt? = null, val part: VoicePart = VoicePart.READY, val lost: Boolean = false, val over: Boolean = false) {
    val question: String? get() = prompt?.let { p -> if (followUp == 0) p.prompt.of(run.lang) else p.followUps.getOrNull((followUp + at) % p.followUps.size.coerceAtLeast(1))?.of(run.lang) }
}

/** Asks, listens, asks once more, and goes on. The person can speak at any time, also while the app still talks. */
@HiltViewModel
class VoiceModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore, private val audio: UnifiedAudioEngine, private val link: VoiceLink) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val mutableState = MutableStateFlow<VoiceState?>(null); val state = mutableState.asStateFlow()
    val level = link.level; val caption = link.caption; val captions = link.captions
    private var talk: Job? = null; private var again = false; private val taken = HashMap<Pair<Int, Int>, Int>()

    init { viewModelScope.launch {
        store.tidy(); val run = store.run(runId).first() ?: return@launch; val done = run.kept.map { it.place }.toSet(); val at = run.promptIds.indices.firstOrNull { it !in done } ?: run.promptIds.lastIndex
        mutableState.value = VoiceState(run, at, prompt = store.prompt(run.promptIds[at], run.lang))
    } }

    fun start() {
        if (talk?.isActive == true) return
        talk = viewModelScope.launch {
            mutableState.update { it?.copy(lost = false) }
            try { conversation() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "the microphone is lost", e); mutableState.update { it?.copy(part = VoicePart.PAUSED, lost = true) } }
        }
    }

    private suspend fun conversation() = coroutineScope {
        val s = mutableState.value!!; val microphone = launch { link.run(s.run.lang) }
        // Looking for a voice can take seconds on a phone without one. The question is there to read from the start.
        mutableState.update { it?.copy(part = VoicePart.ASKING) }; val speaks = audio.canSpeak(voiceOf(s.run.lang))
        for (at in s.at until s.run.promptIds.size) {
            val prompt = store.prompt(s.run.promptIds[at], s.run.lang); val from = if (at == s.at) s.followUp else 0
            for (followUp in from..if (prompt == null || prompt.followUps.isEmpty()) 0 else 1) {
                do {
                    again = false; mutableState.update { it?.copy(at = at, followUp = followUp, prompt = prompt, part = VoicePart.ASKING) }
                    val early = ask(mutableState.value?.question ?: break, speaks)
                    mutableState.update { it?.copy(part = VoicePart.LISTENING) }; listen(at, followUp, early, microphone)
                } while (again)
            }
        }
        withContext(NonCancellable) { store.end(runId, EndState.FINISHED); mutableState.update { it?.copy(over = true) } }; microphone.cancel()
    }

    /** @return true when the person began to speak before the end */
    private suspend fun ask(text: String, speaks: Boolean): Boolean {
        val early = coroutineScope {
            val voice = async { if (speaks) runCatching { audio.speak(text, voiceOf(mutableState.value!!.run.lang)) }.onFailure { if (it is CancellationException) throw it; delay(Story.readingMillis(text)) } else delay(Story.readingMillis(text)) }; val person = async { link.interrupted() }
            select { voice.onAwait { false }; person.onAwait { audio.hush(); true } }.also { voice.cancel(); person.cancel() }
        }
        if (!early) delay(ECHO_MS) // the last word of the app is still in the room
        return early
    }

    private suspend fun listen(place: Int, followUp: Int, early: Boolean, microphone: Job) {
        val run = mutableState.value!!.run; val take = store.newTake(run, place, followUp, taken.merge(place to followUp, 1, Int::plus)!!, 0, run.format.answerSeconds * 1000L, ""); val file = store.file(take, MediaKind.INTERVIEW_VOICE); store.opened(take); var answer: VoiceAnswer? = null
        try { answer = link.answer(file, take.answerLimitMs, run.format.patienceMs, early) } finally {
            withContext(NonCancellable) {
                val a = answer; if (a == null) microphone.cancelAndJoin(); val ms = a?.durationMs ?: WavFile.lengthMs(file)
                val end = when { again || (a != null && !a.spoke) -> TakeEnd.NO_SOUND; a == null -> if (ms < 1_500) TakeEnd.BROKEN else TakeEnd.INTERRUPTED; else -> TakeEnd.GOOD }
                if (end.kept) store.closed(take, MediaKind.INTERVIEW_VOICE, end, ms, emptyList()) else { file.delete(); store.deleteEmpty(take) }
                if (a == null) store.startReading()
            }
        }
    }
    fun finish() = link.finish()
    fun repeat() { again = true; link.finish() }

    fun pause() { if (talk?.isActive == true) { talk?.cancel(); audio.stop(); mutableState.update { it?.copy(part = VoicePart.PAUSED) } } }
    fun end() { viewModelScope.launch { withContext(NonCancellable) { talk?.cancelAndJoin(); audio.stop(); store.end(runId, EndState.INTERRUPTED); mutableState.update { it?.copy(over = true) } } } }
    override fun onCleared() { audio.stop() }
    private companion object { const val TAG = "VoiceInterview"; const val ECHO_MS = 350L }
}

@Composable
fun VoiceScreen(go: InterviewNavigation, model: VoiceModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }
    val s = loaded ?: return Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    LaunchedEffect(s.over) { if (s.over) go.run(s.run.row.runId, finished = true) }
    val close = { if (s.part == VoicePart.READY && s.run.takes.isEmpty()) model.end() else { model.pause(); leaving = true } }; BackHandler(onBack = close); WhileAway(model::pause) {}
    Scaffold(containerColor = App.colors.background, topBar = { RunBar(tr(R.string.iv_question_of, s.at + 1, s.run.promptIds.size), close, s.at.toFloat() / s.run.promptIds.size) }) { padding ->
        Allowed(camera = false, microphone = true, Modifier.fillMaxSize().padding(padding)) {
            KeepAwake(); NoScreenshots(s.prompt?.id?.startsWith("int-own") == false)
            Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (s.part == VoicePart.READY) { Words(tr(R.string.iv_voice_how)); Muted(tr(R.string.iv_headphones)) } else {
                        if (s.followUp > 0) Muted(tr(R.string.iv_follow_up)); Words(s.question ?: tr(R.string.iv_prompt_gone), style = MaterialTheme.typography.titleLarge)
                        Now(s, model)
                    }
                }
                RunButtons { when (s.part) {
                    VoicePart.READY -> MainButton(tr(R.string.iv_start), Modifier.weight(1f), onClick = model::start)
                    VoicePart.PAUSED -> MainButton(tr(R.string.iv_go_on), Modifier.weight(1f), onClick = model::start)
                    else -> { SideButton(tr(R.string.iv_ask_again), Modifier.weight(1f), enabled = s.part == VoicePart.LISTENING, onClick = model::repeat); MainButton(tr(R.string.iv_done_talking), Modifier.weight(1f), enabled = s.part == VoicePart.LISTENING, onClick = model::finish) }
                } }
            }
        }
    }
    if (leaving) LeaveDialog(tr(R.string.iv_leave_text), { leaving = false }, { leaving = false; go.back() }, tr(R.string.iv_leave_title)) { leaving = false; model.end() }
}

@Composable
private fun Now(s: VoiceState, model: VoiceModel) {
    val level by model.level.collectAsStateWithLifecycle(); val caption by model.caption.collectAsStateWithLifecycle(); val kind by model.captions.collectAsStateWithLifecycle()
    when (s.part) {
        VoicePart.ASKING -> StatusLine(UiR.drawable.ic_sound, tr(R.string.iv_asking), App.colors.accent, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        VoicePart.LISTENING -> {
            StatusLine(R.drawable.iv_ic_mic, tr(R.string.iv_listening), App.colors.good, Modifier.semantics { liveRegion = LiveRegionMode.Polite }); LevelBar(level)
            InfoCard { if (caption.isNotEmpty()) Words(caption) else Muted(tr(when (kind) { CaptionKind.LIVE -> R.string.iv_caption_live; CaptionKind.BY_SENTENCE -> R.string.iv_caption_sentence; CaptionKind.NONE -> R.string.iv_caption_none })) }
            Muted(s.run.format.patienceMs?.let { tr(R.string.iv_ends_silence, "%.1f".format(it / 1000.0)) } ?: tr(R.string.iv_ends_button))
        }
        else -> if (s.lost) WarningLine(tr(R.string.iv_microphone_lost)) else Words(tr(R.string.iv_paused))
    }
}

/** Three zones, each with a word, so that the colour is not needed. */
@Composable
internal fun LevelBar(level: VoiceLevel) {
    val zone = volume(level.peakDb); val word = tr(when (zone) { Volume.QUIET -> R.string.iv_level_quiet; Volume.GOOD -> R.string.iv_level_good; Volume.LOUD -> R.string.iv_level_loud }); val c = App.colors; val name = tr(R.string.iv_level_name).toString()
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = name }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            fun x(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f) * size.width
            drawRoundRect(c.outline.copy(alpha = 0.25f), cornerRadius = CornerRadius(6.dp.toPx()))
            drawRoundRect(if (zone == Volume.GOOD) c.good else if (zone == Volume.LOUD) c.bad else c.warn, size = Size(x(level.peakDb), size.height), cornerRadius = CornerRadius(6.dp.toPx()))
            for (db in listOf(-24f, -6f)) drawLine(c.ink, Offset(x(db), 0f), Offset(x(db), size.height), 2.dp.toPx())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words(word, weight = FontWeight.SemiBold) }
    }
}
