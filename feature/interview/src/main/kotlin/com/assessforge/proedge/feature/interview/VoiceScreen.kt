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
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.AiEvent
import com.assessforge.proedge.core.ai.LiveEnd
import com.assessforge.proedge.core.ai.LiveKeeper
import com.assessforge.proedge.core.ai.LivePart
import com.assessforge.proedge.core.ai.LiveTalk
import com.assessforge.proedge.core.ai.LiveTurn
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.MediaKind
import com.assessforge.proedge.core.media.CaptionKind
import com.assessforge.proedge.core.media.InterviewJson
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
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.AiAsk
import id.psychotez.ai.AiResult
import id.psychotez.ai.Evidence
import id.psychotez.ai.LiveWire
import id.psychotez.ai.SpokenAnswer
import id.psychotez.content.model.Lang
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.Lead
import id.psychotez.interview.PromptKind
import id.psychotez.interview.Said
import id.psychotez.interview.Story
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.Transcript
import id.psychotez.interview.Volume
import id.psychotez.interview.volume
import id.psychotez.progress.EndState
import id.psychotez.progress.InterviewTakeRow
import java.io.File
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
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class VoicePart { READY, CONNECTING, ASKING, LISTENING, THINKING, PAUSED }
/**
 * @property followUp 0 for the question itself, 1 for the one after the answer
 * @property asked what a model asks instead of the prepared question
 * @property live Gemini leads the conversation at the moment
 * @property note something that the person should know about the model
 */
data class VoiceState(
    val run: Interview, val at: Int, val followUp: Int = 0, val prompt: InterviewPrompt? = null, val part: VoicePart = VoicePart.READY, val lost: Boolean = false, val over: Boolean = false,
    val asked: String? = null, val live: Boolean = false, val note: Int? = null,
) {
    val question: String? get() = asked ?: prompt?.asked(run.lang, at, followUp)
}
/** The prepared question for a place. The second ones take turns, so that the same one does not come after every answer. */
internal fun InterviewPrompt.asked(lang: Lang, at: Int, followUp: Int): String? = if (followUp == 0) prompt.of(lang) else followUps.getOrNull((followUp + at) % followUps.size.coerceAtLeast(1))?.of(lang)

/** Asks, listens, asks once more, and goes on. The person can speak at any time, also while the app still talks. */
@HiltViewModel
class VoiceModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore, private val audio: UnifiedAudioEngine, private val link: VoiceLink, private val desk: AiDesk, private val talkLive: LiveTalk) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val mutableState = MutableStateFlow<VoiceState?>(null); val state = mutableState.asStateFlow()
    val level = link.level; val caption = link.caption; val captions = link.captions; val live = talkLive.now
    private var talk: Job? = null; private var again = false; private val taken = HashMap<Pair<Int, Int>, Int>()
    /** The answer before the second question, for a model to ask about. */
    private var before: Heard? = null; private var thinking: Job? = null
    /** After a cut line the rest of the interview stays on the phone. */
    private var alone = false
    private class Heard(val takeId: String, val at: Int, val text: String)

    init { viewModelScope.launch {
        store.tidy(); val run = store.run(runId).first() ?: return@launch; val done = run.kept.map { it.place }.toSet(); val at = run.promptIds.indices.firstOrNull { it !in done } ?: run.promptIds.lastIndex
        mutableState.value = VoiceState(run, at, prompt = store.prompt(run.promptIds[at], run.lang))
    } }

    fun start() {
        if (talk?.isActive == true) return
        talk = viewModelScope.launch {
            mutableState.update { it?.copy(lost = false) }
            try { if (!(mutableState.value?.run?.format?.lead == Lead.LIVE && !alone && led())) conversation() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "the microphone is lost", e); mutableState.update { it?.copy(part = VoicePart.PAUSED, lost = true) } }
        }
    }

    private suspend fun conversation() = coroutineScope {
        val s = mutableState.value!!; val microphone = launch { link.run(s.run.lang) }
        // Looking for a voice can take seconds on a phone without one. The question is there to read from the start.
        mutableState.update { it?.copy(part = VoicePart.ASKING) }; val speaks = audio.canSpeak(voiceOf(s.run.lang))
        for (at in s.at until s.run.promptIds.size) {
            val prompt = store.prompt(s.run.promptIds[at], s.run.lang); val from = if (at == s.at) s.followUp else 0
            if (at != s.at) before = null
            for (followUp in from..if (prompt == null || prompt.followUps.isEmpty()) 0 else 1) {
                if (at != s.at || followUp != s.followUp) mutableState.update { it?.copy(asked = null, note = null) }
                if (followUp == 1 && s.run.format.lead == Lead.MODEL && mutableState.value?.asked == null) before?.takeIf { it.at == at }?.let { think(it, prompt!!) }
                do {
                    again = false; mutableState.update { it?.copy(at = at, followUp = followUp, prompt = prompt, part = VoicePart.ASKING) }
                    val early = ask(mutableState.value?.question ?: break, speaks)
                    mutableState.update { it?.copy(part = VoicePart.LISTENING) }; listen(at, followUp, early, microphone)
                } while (again)
            }
        }
        withContext(NonCancellable) { store.end(runId, EndState.FINISHED); mutableState.update { it?.copy(over = true) } }; microphone.cancel()
    }

    /** Lets the model ask about the answer. When it takes too long or says nothing useful, the prepared question comes, with a word about it. */
    private suspend fun think(h: Heard, prompt: InterviewPrompt) {
        if (Evidence.words(h.text).size < FEW_WORDS) { mutableState.update { it?.copy(note = R.string.iv_model_too_short) }; return }
        val run = mutableState.value!!.run; mutableState.update { it?.copy(followUp = 1, asked = null, part = VoicePart.THINKING) }; var question: String? = null
        coroutineScope {
            thinking = launch { withTimeoutOrNull(THINK_MS) { question = (desk.ask(AiAsk.FollowUp(h.takeId, SpokenAnswer(prompt.prompt.of(run.lang), h.text, prompt.kind == PromptKind.TECHNICAL), run.lang)).last() as? AiEvent.Done)?.answer?.let { (it.result as? AiResult.FollowUp)?.question } } }
        }
        mutableState.update { it?.copy(asked = question, note = if (question == null) R.string.iv_model_silent else null) }
    }
    /** The prepared question instead of waiting for the model. */
    fun doNotWait() { thinking?.cancel() }

    /** Gemini leads from here on. @return false when the line was cut, and the phone goes on with the next question */
    private suspend fun led(): Boolean {
        val s = mutableState.value!!; if (s.followUp > 0) return false; val left = s.run.promptIds.drop(s.at).mapNotNull { id -> store.prompt(id, s.run.lang) }; if (left.size < s.run.promptIds.size - s.at || talkLive.trouble() != null) { alone = true; mutableState.update { it?.copy(note = R.string.iv_live_not_now) }; return false }
        mutableState.update { it?.copy(part = VoicePart.CONNECTING, live = true, asked = null, note = null) }; var next = s.at to 0; var open: InterviewTakeRow? = null
        val end = try {
            coroutineScope {
                val shown = launch { talkLive.now.drop(1).collect { n -> mutableState.update { it?.copy(at = s.at + n.at, followUp = n.followUp.coerceAtMost(1), prompt = left.getOrNull(n.at), asked = n.asked.ifEmpty { null }, part = when (n.part) { LivePart.CONNECTING -> VoicePart.CONNECTING; LivePart.ASKING -> VoicePart.ASKING; LivePart.LISTENING -> VoicePart.LISTENING }) } } }
                talkLive.run(left.map { it.prompt.of(s.run.lang) }, s.run.lang, object : LiveKeeper {
                    override suspend fun open(at: Int, followUp: Int, asked: String): File { val take = take(s.at + at, followUp, LiveWire.LONGEST_MS, asked); open = take; store.opened(take); return store.file(take, MediaKind.INTERVIEW_VOICE) }
                    override suspend fun close(turn: LiveTurn) {
                        val take = open ?: return; open = null; val at = s.at + turn.at; if (!turn.spoke) { turn.sound.delete(); store.deleteEmpty(take); return }
                        next = if (turn.followUp == 0) at to 1 else at + 1 to 0
                        store.closed(if (turn.heard.isEmpty()) take else take.copy(transcriptJson = InterviewJson.encodeToString(Transcript.serializer(), Transcript(s.run.lang, Transcript.LIVE, listOf(Said(0, turn.durationMs, turn.heard)), asked = turn.asked))), MediaKind.INTERVIEW_VOICE, if (turn.whole) TakeEnd.GOOD else if (turn.durationMs < 1_500) TakeEnd.BROKEN else TakeEnd.INTERRUPTED, turn.durationMs, emptyList())
                    }
                }).also { shown.cancel() }
            }
        } finally {
            val (at, followUp) = next; val last = s.run.promptIds.lastIndex
            withContext(NonCancellable) { mutableState.update { it?.copy(live = false, at = at.coerceAtMost(last), followUp = if (at > last) 1 else followUp, prompt = store.prompt(s.run.promptIds[at.coerceAtMost(last)], s.run.lang), asked = null) } }
        }
        if (end == LiveEnd.OVER || next.first > s.run.promptIds.lastIndex) { withContext(NonCancellable) { store.end(runId, EndState.FINISHED); mutableState.update { it?.copy(over = true) } }; return true }
        alone = true; mutableState.update { it?.copy(note = R.string.iv_live_cut) }; return false
    }
    private fun take(place: Int, followUp: Int, limitMs: Long, asked: String?): InterviewTakeRow {
        val run = mutableState.value!!.run; val take = store.newTake(run, place, followUp, taken.merge(place to followUp, 1, Int::plus)!!, 0, limitMs, "")
        return if (asked == null) take else take.copy(transcriptJson = InterviewJson.encodeToString(Transcript.serializer(), Transcript(run.lang, "", emptyList(), asked = asked)))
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
        val run = mutableState.value!!.run; val take = take(place, followUp, run.format.answerSeconds * 1000L, mutableState.value!!.asked); val file = store.file(take, MediaKind.INTERVIEW_VOICE); store.opened(take); var answer: VoiceAnswer? = null
        try { answer = link.answer(file, take.answerLimitMs, run.format.patienceMs, early) } finally {
            withContext(NonCancellable) {
                val a = answer; if (a == null) microphone.cancelAndJoin(); val ms = a?.durationMs ?: WavFile.lengthMs(file)
                val end = when { again || (a != null && !a.spoke) -> TakeEnd.NO_SOUND; a == null -> if (ms < 1_500) TakeEnd.BROKEN else TakeEnd.INTERRUPTED; else -> TakeEnd.GOOD }
                if (end.kept) store.closed(take, MediaKind.INTERVIEW_VOICE, end, ms, emptyList()) else { file.delete(); store.deleteEmpty(take) }
                if (a == null) store.startReading()
            }
        }
        if (followUp == 0 && !again && run.format.lead == Lead.MODEL) before = Heard(take.takeId, place, link.heard())
    }
    fun finish() = link.finish()
    fun repeat() { again = true; link.finish() }

    fun pause() { if (talk?.isActive == true) { talk?.cancel(); audio.stop(); mutableState.update { it?.copy(part = VoicePart.PAUSED) } } }
    fun end() { viewModelScope.launch { withContext(NonCancellable) { talk?.cancelAndJoin(); audio.stop(); store.end(runId, EndState.INTERRUPTED); mutableState.update { it?.copy(over = true) } } } }
    override fun onCleared() { audio.stop() }
    private companion object { const val TAG = "VoiceInterview"; const val ECHO_MS = 350L
        /** Longer than this, nobody waits in an interview. */
        const val THINK_MS = 20_000L; const val FEW_WORDS = 8 }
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
                        if (s.followUp > 0) Muted(tr(R.string.iv_follow_up))
                        if (s.part != VoicePart.CONNECTING && s.part != VoicePart.THINKING) Words(s.question ?: tr(R.string.iv_prompt_gone), style = MaterialTheme.typography.titleLarge)
                        Now(s, model)
                    }
                }
                RunButtons { when (s.part) {
                    VoicePart.READY -> MainButton(tr(R.string.iv_start), Modifier.weight(1f), onClick = model::start)
                    VoicePart.PAUSED -> MainButton(tr(R.string.iv_go_on), Modifier.weight(1f), onClick = model::start)
                    VoicePart.THINKING -> SideButton(tr(R.string.iv_model_skip), Modifier.weight(1f), onClick = model::doNotWait)
                    VoicePart.CONNECTING -> SideButton(tr(R.string.iv_pause), Modifier.weight(1f), onClick = model::pause)
                    else -> if (s.live) SideButton(tr(R.string.iv_pause), Modifier.weight(1f), onClick = model::pause) else { SideButton(tr(R.string.iv_ask_again), Modifier.weight(1f), enabled = s.part == VoicePart.LISTENING, onClick = model::repeat); MainButton(tr(R.string.iv_done_talking), Modifier.weight(1f), enabled = s.part == VoicePart.LISTENING, onClick = model::finish) }
                } }
            }
        }
    }
    if (leaving) LeaveDialog(tr(R.string.iv_leave_text), { leaving = false }, { leaving = false; go.back() }, tr(R.string.iv_leave_title)) { leaving = false; model.end() }
}

@Composable
private fun Now(s: VoiceState, model: VoiceModel) {
    val onPhone by model.level.collectAsStateWithLifecycle(); val written by model.caption.collectAsStateWithLifecycle(); val kind by model.captions.collectAsStateWithLifecycle(); val live by model.live.collectAsStateWithLifecycle()
    val level = if (s.live) live.level else onPhone; val caption = if (s.live) live.heard else written
    if (s.part != VoicePart.PAUSED) s.note?.let { Muted(tr(it)) }
    when (s.part) {
        VoicePart.CONNECTING -> StatusLine(UiR.drawable.ic_clock, tr(R.string.iv_live_connecting), App.colors.accent, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        VoicePart.THINKING -> StatusLine(UiR.drawable.ic_edit, tr(R.string.iv_model_thinking), App.colors.accent, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        VoicePart.ASKING -> StatusLine(UiR.drawable.ic_sound, tr(R.string.iv_asking), App.colors.accent, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        VoicePart.LISTENING -> {
            StatusLine(R.drawable.iv_ic_mic, tr(R.string.iv_listening), App.colors.good, Modifier.semantics { liveRegion = LiveRegionMode.Polite }); LevelBar(level)
            InfoCard { if (caption.isNotEmpty()) Words(caption) else Muted(if (s.live) tr(R.string.iv_live_caption) else tr(when (kind) { CaptionKind.LIVE -> R.string.iv_caption_live; CaptionKind.BY_SENTENCE -> R.string.iv_caption_sentence; CaptionKind.NONE -> R.string.iv_caption_none })) }
            Muted(if (s.live) trCount(R.plurals.iv_live_left, ((live.leftMs + 30_000) / 60_000).toInt().coerceAtLeast(1)) else s.run.format.patienceMs?.let { tr(R.string.iv_ends_silence, "%.1f".format(it / 1000.0)) } ?: tr(R.string.iv_ends_button))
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
