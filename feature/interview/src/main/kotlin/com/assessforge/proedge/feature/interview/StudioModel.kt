package com.assessforge.proedge.feature.interview

import android.content.Context
import android.os.PowerManager
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.SoundEffect
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.MediaKind
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.RecordEnd
import com.assessforge.proedge.core.media.Recorded
import com.assessforge.proedge.core.media.StudioCamera
import com.assessforge.proedge.core.media.TakeCheck
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.interview.FaceWatch
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.MarkKind
import id.psychotez.interview.Studio
import id.psychotez.interview.StudioPart
import id.psychotez.interview.TimeMark
import id.psychotez.interview.resumed
import id.psychotez.interview.spaceFor
import id.psychotez.interview.takeEnd
import id.psychotez.progress.EndState
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * @property prompt null when the book of the question is gone
 * @property missing bytes that the phone lacks for the longest possible answer
 * @property hot the phone is so warm that the next take is filmed with less detail
 * @property signal goes up at each of the three tones at the end, so that the screen can also vibrate
 */
data class StudioState(val run: Interview, val studio: Studio, val prompt: InterviewPrompt? = null, val notes: String = "", val recordedMs: Long = 0, val missing: Long? = null, val hot: Boolean = false, val signal: Int = 0, val over: Boolean = false)

/** Leads through the questions of a video interview. The phone's clock decides, also when the screen is drawn late. */
@HiltViewModel
class StudioModel @Inject constructor(
    @ApplicationContext context: Context, saved: SavedStateHandle,
    private val store: InterviewStore, private val check: TakeCheck, private val audio: UnifiedAudioEngine, val camera: StudioCamera,
) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val power = context.getSystemService(PowerManager::class.java)
    private val mutableState = MutableStateFlow<StudioState?>(null); val state: StateFlow<StudioState?> = mutableState.asStateFlow()
    private val now get() = mutableState.value!!
    private var countdown: Job? = null; private var endsAt: Long? = null; private var leftOver: Long? = null
    private var left: MarkKind? = null; private val events = ArrayList<TimeMark>(); private var away: Long? = null

    init { viewModelScope.launch {
        store.tidy(); val run = store.run(runId).first() ?: return@launch
        mutableState.value = StudioState(run, resumed(run.format, run.promptIds.size, run.kept.map { it.place }.toSet()) { place -> run.takes.count { it.place == place } }); show()
    } }

    private suspend fun show() { val s = now; val p = store.prompt(s.run.promptIds[s.studio.at], s.run.lang); mutableState.update { it?.copy(prompt = p) } }
    private fun step(next: (Studio) -> Studio) = mutableState.update { s -> s?.copy(studio = next(s.studio)) }

    fun start() { step(Studio::start); prepare() }
    fun again() { step(Studio::again); prepare() }
    fun next() {
        val done = now.studio.last; step(Studio::next); if (done) return end(EndState.FINISHED)
        viewModelScope.launch { mutableState.update { it?.copy(notes = "", prompt = null) }; show(); prepare() }
    }
    fun note(text: String) = mutableState.update { it?.copy(notes = text) }

    /** What is left of the time to prepare or to answer. Null without a limit. */
    fun remaining(): Long? = mutableState.value?.let { s -> when (s.studio.part) {
        StudioPart.PREPARE -> endsAt?.let { (it - store.elapsed()).coerceAtLeast(0) } ?: leftOver
        StudioPart.RECORDING -> (s.run.format.answerSeconds * 1000L - s.recordedMs).coerceAtLeast(0)
        else -> null
    } }

    private fun prepare() {
        if (now.studio.part != StudioPart.PREPARE) return
        val need = spaceFor(now.run.format.answerSeconds); val free = store.media.free(); val hot = now.hot || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        mutableState.update { it?.copy(recordedMs = 0, missing = (need - free).takeIf { m -> m > 0 }, hot = hot) }
        val seconds = now.run.format.prepareSeconds; began = store.elapsed(); if (seconds > 0) count(seconds * 1000L)
    }
    private var began = 0L
    private fun count(ms: Long) {
        countdown?.cancel(); leftOver = null; endsAt = store.elapsed() + ms
        countdown = viewModelScope.launch { while (true) { val rest = endsAt!! - store.elapsed(); if (rest <= 0) break; delay(rest.coerceAtMost(250)) }; endsAt = null; leftOver = 0; film() }
    }
    /** The user starts before the time is up, or there was no limit. */
    fun record() { countdown?.cancel(); endsAt = null; countdown = viewModelScope.launch { film() } }
    /** Looks again whether there is room now. */
    fun checkSpace() { if (now.studio.part == StudioPart.PREPARE) mutableState.update { it?.copy(missing = (spaceFor(it.run.format.answerSeconds) - store.media.free()).takeIf { m -> m > 0 }) } }

    private suspend fun film() {
        if (now.studio.part != StudioPart.PREPARE || now.missing != null) return
        camera.picture.first { it.state == CameraState.READY } // the mirror says what is wrong in the meantime
        val s = now; val format = s.run.format; val take = store.newTake(s.run, s.studio.at, 0, s.studio.take, store.elapsed() - began, format.answerSeconds * 1000L, s.notes); val file = store.file(take, MediaKind.INTERVIEW_VIDEO)
        // From here on nothing may get lost, also when the screen closes.
        withContext(NonCancellable) {
            store.opened(take); left = null; events.clear(); away = null; val faces = FaceWatch(); var tones = TONES.size; step(Studio::record)
            val watch = viewModelScope.launch { camera.picture.collect { p -> p.faces?.let { faces.push(now.recordedMs, it.size) } } }
            val result = try {
                camera.record(file, take.answerLimitMs) { ms ->
                    mutableState.update { it?.copy(recordedMs = ms) }
                    val rest = ((take.answerLimitMs - ms + 999) / 1000).toInt(); if (tones > 0 && rest <= TONES[TONES.size - tones]) { tones--; audio.play(SoundEffect.COUNTDOWN); mutableState.update { it?.copy(signal = it.signal + 1) } }
                }
            } catch (error: CancellationException) { throw error } catch (error: RuntimeException) { Log.w(TAG, "not recorded", error); Recorded(RecordEnd.FAILED, 0, silent = true) }
            watch.cancel(); step(Studio::stopped); val length = now.recordedMs.coerceAtLeast(result.durationMs)
            away?.let { events += TimeMark(MarkKind.APP_LEFT, it, length) }; left?.let { events += TimeMark(it, length) }
            if (result.detail != null) Log.i(TAG, "recording ended with ${result.detail}")
            val look = check.look(file); val end = takeEnd(result.end == RecordEnd.NO_SPACE, result.end == RecordEnd.FAILED, left != null, result.silent, look.picture, look.sound, look.durationMs)
            store.closed(take, MediaKind.INTERVIEW_VIDEO, end, look.durationMs, events + faces.end(length)); step { it.checked(end) }
            if (!viewModelScope.isActive) store.startReading() // the person has left the screen in the meantime
            if (result.end == RecordEnd.NO_SPACE) mutableState.update { it?.copy(missing = (spaceFor(format.answerSeconds) - store.media.free()).coerceAtLeast(1)) }
        }
    }
    fun finish() = camera.stop()

    /** The app goes to the back, a call comes in, or the screen goes dark. The recording ends and is kept. */
    fun left() {
        when (mutableState.value?.studio?.part) {
            StudioPart.RECORDING -> { left = if (power.isInteractive) MarkKind.APP_LEFT else MarkKind.SCREEN_OFF; camera.stop() }
            StudioPart.PREPARE -> endsAt?.let { leftOver = (it - store.elapsed()).coerceAtLeast(3_000); endsAt = null; countdown?.cancel() }
            else -> Unit
        }
    }
    fun back() { if (mutableState.value?.studio?.part == StudioPart.PREPARE) { checkSpace(); leftOver?.let(::count) } }
    /** Another window lies over the app, such as the notifications. */
    fun focus(on: Boolean) {
        if (mutableState.value?.studio?.part != StudioPart.RECORDING) return
        if (!on) { if (away == null) away = now.recordedMs } else { away?.let { events += TimeMark(MarkKind.APP_LEFT, it, now.recordedMs) }; away = null }
    }

    fun end(state: EndState) { countdown?.cancel(); viewModelScope.launch { withContext(NonCancellable) { camera.stop(); state().first { it?.studio?.part != StudioPart.RECORDING && it?.studio?.part != StudioPart.CHECKING }; store.end(runId, state) }; mutableState.update { it?.copy(over = true) } } }
    private fun state() = mutableState
    override fun onCleared() { camera.stop() }

    private companion object { const val TAG = "Studio"; /** Seconds before the end. */ val TONES = listOf(10, 5, 2) }
}
