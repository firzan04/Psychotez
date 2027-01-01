package com.assessforge.proedge.feature.games.sheet

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.RunTimer
import com.assessforge.proedge.core.session.SoloResult
import com.assessforge.proedge.core.session.SoloRun
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.progress.EndState
import id.psychotez.sheet.DigitStream
import id.psychotez.sheet.SheetForm
import id.psychotez.sheet.SheetScore
import id.psychotez.sheet.SheetState
import id.psychotez.sheet.Sum
import id.psychotez.sheet.scoreSheet
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val SheetJson = Json { ignoreUnknownKeys = true }
/** A long sheet holds a thousand sums. Three digits for each keep the saved state small: the two that were added and the one typed. */
internal fun List<Sum>.packed() = joinToString("") { "${it.a}${it.b}${it.typed}" }
internal fun String.sums(interval: Int) = chunked(3).map { Sum(it[0].digitToInt(), it[1].digitToInt(), it[2].digitToInt(), interval) }
@Serializable internal data class SavedSheet(val intervals: List<String>, val state: SheetState, val timer: RunTimer) {
    fun open() = state.copy(sums = intervals.flatMapIndexed { i, s -> s.sums(i) })
    companion object { fun of(s: SheetState, timer: RunTimer) = SavedSheet((0..s.interval).map { i -> s.sums.filter { it.interval == i }.packed() }, s.copy(sums = emptyList()), timer) }
}
@Serializable internal data class SavedInterval(val form: SheetForm, val seconds: Int)

@HiltViewModel
class SheetModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    val runId: String = checkNotNull(saved["run"])
    /** @property signal counts the signals, so that each one can be shown for a moment */
    data class Shown(val form: SheetForm = SheetForm.PAULI, val intervals: Int = 1, val sheet: SheetState? = null, val signal: Int = 0, val over: Boolean = false, val saved: Boolean = false)
    private val mutableState = MutableStateFlow(Shown()); val state: StateFlow<Shown> = mutableState.asStateFlow()
    private var run: SoloRun? = null; private var timer = RunTimer(null); private var eachMs = 1L
    lateinit var digits: DigitStream private set

    init { viewModelScope.launch {
        val solo = store.solo(runId); if (solo == null) { mutableState.value = Shown(over = true, saved = true); return@launch }
        val form = SheetForm.of(solo.pack.screen ?: "pauli"); val n = solo.pack.sizes.find { it.n == solo.session.level }?.n ?: form.columns; eachMs = solo.scaled(form.seconds * 1000L) ?: (form.seconds * 1000L); digits = DigitStream(solo.seed); run = solo
        val saved = solo.saved?.let { SheetJson.decodeFromString(SavedSheet.serializer(), it) }; timer = saved?.timer ?: RunTimer(n * eachMs); mutableState.value = Shown(form, n, saved?.open() ?: SheetState()); save()
        while (!mutableState.value.over) {
            val s = mutableState.value; val sheet = s.sheet ?: break; val now = timer.active(solo.now); val due = (now / eachMs).toInt()
            if (due >= s.intervals) { finish(EndState.FINISHED); break }
            if (due > sheet.interval) { var next = sheet; while (next.interval < due) next = next.signal(s.form); mutableState.update { it.copy(sheet = next, signal = it.signal + 1) }; solo.log("signal", due); save() }
            delay(((sheet.interval + 1) * eachMs - now).coerceIn(5, 100))
        }
    } }

    private fun save() { val s = mutableState.value.sheet ?: return; val t = timer; run?.save { SheetJson.encodeToString(SavedSheet.serializer(), SavedSheet.of(s, t)) } }
    fun remaining(): Long? = run?.let { timer.remaining(it.now) }
    /** A tap belongs to the interval in which the finger came down. */
    fun type(digit: Int, atMs: Long) {
        val solo = run ?: return; val s = mutableState.value; val sheet = s.sheet ?: return; if (s.over) return
        val interval = (timer.active(solo.at(atMs)) / eachMs).toInt().coerceIn(0, sheet.interval); mutableState.update { it.copy(sheet = sheet.type(s.form, digits, digit, interval)) }; save()
    }
    fun undo() { val s = mutableState.value; if (s.over) return; mutableState.update { it.copy(sheet = s.sheet?.undo(s.form)) }; save() }
    fun left() { run?.log(LiveRun.AWAY, mutableState.value.sheet?.interval ?: 0); save() }
    fun back() { run?.log(LiveRun.BACK, mutableState.value.sheet?.interval ?: 0) }
    fun finish(how: EndState) { viewModelScope.launch {
        val solo = run ?: return@launch; val s = mutableState.value; val sheet = s.sheet ?: return@launch; if (s.over) return@launch; mutableState.update { it.copy(over = true) }
        val ended = if (how == EndState.FINISHED) s.intervals else sheet.interval; val about = SheetJson.encodeToString(SavedInterval.serializer(), SavedInterval(s.form, s.form.seconds))
        solo.saveItems((0 until ended).map { i -> val own = sheet.sums.filter { it.interval == i }; solo.item(i, "interval-${i + 1}", SKILL, about, own.packed(), i * eachMs, (i + 1) * eachMs, points = own.count { it.right }.toDouble(), max = own.size.toDouble()) })
        solo.log("corrected", data = "${sheet.corrected}"); solo.saveItems(emptyList()); solo.finish(how); mutableState.update { it.copy(saved = true) }
    } }
    private companion object { const val SKILL = "spd.number_sheet" }
}

class SheetResult(val run: SoloResult) {
    val form = run.items.firstOrNull()?.let { SheetJson.decodeFromString(SavedInterval.serializer(), it.contentJson).form } ?: SheetForm.of(run.pack.screen ?: "pauli")
    val sums = run.items.flatMap { it.answerJson.orEmpty().sums(it.position) }; val right = sums.count { it.right }
    val score: SheetScore = scoreSheet(run.items.map { it.answerJson.orEmpty().length / 3 }, right, run.events.lastOrNull { it.name == "corrected" }?.dataJson?.toIntOrNull() ?: 0)
}

@HiltViewModel
class SheetResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"])
    /** @property before finished sheets of the same form, length and time, the newest first */
    data class Shown(val now: SheetResult, val before: List<SheetResult>)
    private val mutableResult = MutableStateFlow<Shown?>(null); val result = mutableResult.asStateFlow()
    init { viewModelScope.launch { mutableResult.value = withContext(Dispatchers.Default) { store.soloResult(runId)?.let { now -> Shown(SheetResult(now), store.soloBefore(now, 11).map(::SheetResult)) } } } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
}
