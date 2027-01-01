package com.assessforge.proedge.feature.interview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.database.MediaFileRow
import com.assessforge.proedge.core.media.Transcripts
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.events
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.facts
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.transcript
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.ChartCard
import com.assessforge.proedge.ui.ChartTable
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.Outcome
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunValue
import com.assessforge.proedge.ui.RunsLine
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.TimeBar
import com.assessforge.proedge.ui.TimeChart
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.MarkKind
import id.psychotez.interview.Point
import id.psychotez.progress.EndState
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.TranscriptState
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The question or the follow-up that a take belongs to. */
internal fun InterviewTakeRow.question(p: InterviewPrompt?, run: Interview): String? = transcript?.asked ?: p?.asked(run.lang, place, followUp)

@HiltViewModel
class RunModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val prompts = MutableStateFlow<Map<String, InterviewPrompt>?>(null); val gone = MutableStateFlow(false)
    val state = combine(store.run(runId), prompts) { r, p -> if (r == null || p == null) null else r to p }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    init { viewModelScope.launch { val r = store.run(runId).first(); if (r == null) gone.value = true else { prompts.value = r.promptIds.mapNotNull { store.prompt(it, r.lang) }.associateBy { it.id }; store.startReading() } } }
    /** Interviews in the same language, this one and those before it, the oldest first. */
    val together = store.runs.map { all -> val now = all.find { it.row.runId == runId } ?: return@map emptyList(); all.filter { it.lang == now.lang && it.row.startedAt <= now.row.startedAt && it.kept.isNotEmpty() }.sortedBy { it.row.startedAt }.takeLast(12) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val rated = store.run(runId).map { r -> r?.let { store.ownRatings(it.kept.map { t -> t.takeId }) }.orEmpty() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun isBook(id: String) = store.isBook(id)
    fun delete() { viewModelScope.launch { store.deleteRun(runId); gone.value = true } }
}

/** What was recorded in one interview. */
@Composable
fun InterviewRunScreen(go: InterviewNavigation, model: RunModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val gone by model.gone.collectAsStateWithLifecycle(); var ask by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(gone) { if (gone) go.back() }
    val together by model.together.collectAsStateWithLifecycle(); val rated by model.rated.collectAsStateWithLifecycle()
    ScreenFrame(tr(R.string.iv_run_title), go::back) { modifier ->
        val (run, prompts) = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        NoScreenshots(run.promptIds.any(model::isBook))
        CardList(modifier) {
            item(key = "about") { InfoCard { CardTitle(run.format.label()); Muted(date(run.row.startedAt)); if (run.row.endState == EndState.INTERRUPTED) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_run_cut), App.colors.warn); Muted(tr(R.string.iv_run_hint)) } }
            val kept = run.kept.sortedWith(compareBy({ it.place }, { it.followUp }, { it.takeNo }))
            if (kept.isNotEmpty()) rated?.let { item(key = "work") { WorkOn(it) } }
            if (kept.size >= 2) item(key = "lengths") { Lengths(kept) { go.take(it.takeId) } }
            if (kept.isNotEmpty() && together.isNotEmpty()) item(key = "together") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Together(together) } }
            for (t in kept) item(key = t.takeId) { InfoCard(onClick = { go.take(t.takeId) }) {
                Muted(tr(R.string.iv_run_place, t.place + 1, t.takeNo)); Words(t.question(prompts[t.promptId], run) ?: tr(R.string.iv_prompt_gone), weight = FontWeight.SemiBold)
                Muted(listOfNotNull(clock(t.answerMs), t.facts?.pace?.let { tr(R.string.iv_fact_pace_value, it).toString() }, t.facts?.let { trCount(R.plurals.iv_pauses, it.pauses).toString() }).joinToString(" · "))
                if (t.transcriptState == TranscriptState.WAITING || t.transcriptState == TranscriptState.RUNNING) StatusLine(UiR.drawable.ic_clock, tr(R.string.iv_writing), App.colors.accent)
                if (t.events.any { it.kind.noticed }) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_run_marks), App.colors.warn)
            } }
            if (run.kept.isEmpty()) item(key = "none") { Words(tr(R.string.iv_run_empty)) }
            item(key = "delete") { SideButton(tr(R.string.iv_delete_run), Modifier.fillMaxWidth()) { ask = true } }
        }
    }
    if (ask) AskDialog(tr(R.string.iv_delete_run_ask), tr(R.string.iv_delete_take_text), tr(UiR.string.delete), onDismiss = { ask = false }) { model.delete() }
}

/** What to work on comes from the user's own rating. The app counts words and seconds, and no number of them is right or wrong. */
@Composable
private fun WorkOn(rated: Map<Point, List<Int>>) = InfoCard(border = App.colors.accent) {
    CardTitle(tr(UiR.string.insight_title)); val low = rated.mapValues { it.value.average() }.minByOrNull { it.value }; val one = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }
    if (low == null) Words(tr(R.string.iv_work_none)) else if (low.value >= 4) Words(tr(R.string.iv_work_good)) else { StatusLine(UiR.drawable.ic_target, tr(R.string.iv_work_low, tr(low.key.label), one.format(low.value)), App.colors.accent); Words(tr(R.string.iv_work_do)) }
}
/** How long each answer was, with the time that it could have. */
@Composable
private fun Lengths(takes: List<InterviewTakeRow>, onOpen: (InterviewTakeRow) -> Unit) {
    val bars = takes.mapIndexed { i, t -> TimeBar(i + 1, t.answerMs / 1000.0, (t.answerLimitMs / 1000).toInt().takeIf { it > 0 }, Outcome.NONE, if (t.answerLimitMs > 0) tr(R.string.iv_length_one, t.place + 1, clock(t.answerMs), clock(t.answerLimitMs)) else tr(R.string.iv_length_open, t.place + 1, clock(t.answerMs))) }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    ChartCard(tr(R.string.iv_lengths), tr(R.string.iv_lengths_spoken, takes.size), ChartTable(listOf(tr(UiR.string.time_question), tr(UiR.string.time_used), tr(R.string.iv_limit)), takes.map { t -> listOf("${t.place + 1}", clock(t.answerMs), if (t.answerLimitMs > 0) clock(t.answerLimitMs) else "–") }), tr(R.string.iv_lengths_text), drawn = true, below = {
        takes.getOrNull(picked)?.let { t -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Words(bars[picked].spoken, Modifier.weight(1f)); SideButton(tr(UiR.string.open_short)) { onOpen(t) } } }
    }) { TimeChart(bars, picked) { picked = it } }
}
/** Pauses, filler words and pace, next to the user's own earlier interviews. */
@Composable
private fun Together(runs: List<Interview>) {
    val one = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; fun minutes(r: Interview) = r.kept.sumOf { it.answerMs } / 60_000.0
    val pauses = runs.mapNotNull { r -> val f = r.kept.mapNotNull { it.facts }; val m = minutes(r); if (f.isEmpty() || m <= 0) null else (f.sumOf { it.pauses } / m).let { RunValue(r.row.startedAt, it, one.format(it)) } }
    val fillers = runs.mapNotNull { r -> val f = r.kept.filter { it.facts?.fillerCount != null }; val m = f.sumOf { it.answerMs } / 60_000.0; if (m <= 0) null else (f.sumOf { it.facts!!.fillerCount!! } / m).let { RunValue(r.row.startedAt, it, one.format(it)) } }
    val pace = runs.mapNotNull { r -> r.kept.mapNotNull { it.facts?.pace }.takeIf { it.isNotEmpty() }?.average()?.let { RunValue(r.row.startedAt, it, "${it.roundToInt()}") } }
    val lines = listOf(R.string.iv_together_pauses to pauses, R.string.iv_together_fillers to fillers, R.string.iv_together_pace to pace).filter { it.second.size >= 2 }
    if (lines.isEmpty()) return InfoCard { CardTitle(tr(R.string.iv_together)); Words(tr(R.string.iv_together_first)) }
    InfoCard { CardTitle(tr(R.string.iv_together)); Muted(tr(R.string.iv_facts_note)); for ((name, values) in lines) { Column(Modifier.clearAndSetSemantics { contentDescription = values.joinToString(", ") { it.text } }) { RunsLine(values, tr(name)) } } }
}

// ---------- two takes ----------
@HiltViewModel
class CompareModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore) : ViewModel() {
    class Side(val take: InterviewTakeRow, val file: MediaFileRow?)
    class State(val first: Side, val second: Side, val prompt: String?, val book: Boolean)
    val state = MutableStateFlow<State?>(null); val gone = MutableStateFlow(false)
    init { viewModelScope.launch {
        val a = store.take(checkNotNull(saved["first"])).first(); val b = store.take(checkNotNull(saved["second"])).first(); val run = b?.let { store.run(it.runId).first() }; if (a == null || b == null || run == null) { gone.value = true; return@launch }
        suspend fun side(t: InterviewTakeRow) = Side(t, t.mediaId?.let { store.media.find(it) })
        state.value = State(side(a), side(b), b.question(store.prompt(b.promptId, run.lang), run), store.isBook(b.promptId))
    } }
    fun uri(file: MediaFileRow) = store.media.uri(file)
}

/** Plays the earlier answer and then the later one, with their facts below each other. */
@Composable
fun CompareScreen(go: InterviewNavigation, model: CompareModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val gone by model.gone.collectAsStateWithLifecycle(); LaunchedEffect(gone) { if (gone) go.back() }
    var second by rememberSaveable { mutableStateOf(false) }; val s = loaded; val side = s?.let { if (second) it.second else it.first }; val clip = rememberClip(remember(side) { side?.file?.let(model::uri) }); if (s != null) NoScreenshots(s.book)
    // After the first one the second starts by itself.
    LaunchedEffect(clip, clip?.playing) { if (clip != null && !second && !clip.playing && clip.length > 0 && clip.at >= clip.length - 300 && clip.watched > 0) second = true }
    LaunchedEffect(clip) { if (second) clip?.toggle() }
    ScreenFrame(tr(R.string.iv_compare), go::back) { modifier ->
        if (s == null) return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            s.prompt?.let { item(key = "question") { Words(it, weight = FontWeight.SemiBold) } }
            item(key = "player") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SideOrMain(tr(R.string.iv_compare_first), !second, Modifier.weight(1f)) { second = false }; SideOrMain(tr(R.string.iv_compare_second), second, Modifier.weight(1f)) { second = true } }
                if (clip == null) Words(tr(R.string.iv_not_here)) else { ClipPicture(clip); if (clip.problem == null) ClipControls(clip) }
            } }
            item(key = "facts") { Side(s.first, s.second) }
        }
    }
}
@Composable
private fun SideOrMain(text: CharSequence, on: Boolean, modifier: Modifier, onClick: () -> Unit) = if (on) MainButton(text, modifier, onClick = onClick) else SideButton(text, modifier, onClick = onClick)
@Composable
private fun Side(a: CompareModel.Side, b: CompareModel.Side) = InfoCard {
    CardTitle(tr(R.string.iv_facts)); val x = a.take.facts; val y = b.take.facts; val none = "–"
    @Composable fun line(name: Int, one: CharSequence?, two: CharSequence?) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) { Muted(tr(name)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Words(one ?: none, Modifier.weight(1f), weight = FontWeight.SemiBold); Words(two ?: none, Modifier.weight(1f), weight = FontWeight.SemiBold) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Muted(date(a.take.createdAt), Modifier.weight(1f)); Muted(date(b.take.createdAt), Modifier.weight(1f)) }
    line(R.string.iv_fact_time, clock(a.take.answerMs), clock(b.take.answerMs))
    line(R.string.iv_fact_pace, x?.pace?.let { tr(R.string.iv_fact_pace_value, it) }, y?.pace?.let { tr(R.string.iv_fact_pace_value, it) })
    line(R.string.iv_fact_pauses, x?.let { "${it.pauses}" }, y?.let { "${it.pauses}" })
    fun own(t: InterviewTakeRow) = t.events.count { it.kind == MarkKind.FILLER }
    line(R.string.iv_fact_fillers, x?.fillerCount?.let { tr(R.string.iv_at_least, it + own(a.take)) }, y?.fillerCount?.let { tr(R.string.iv_at_least, it + own(b.take)) })
    line(R.string.iv_fact_loud, x?.good?.let { tr(R.string.iv_percent, it) }, y?.good?.let { tr(R.string.iv_percent, it) }); Muted(tr(R.string.iv_facts_note))
}

// ---------- everything that was recorded ----------
@HiltViewModel
class RecordingsModel @Inject constructor(private val store: InterviewStore, transcripts: Transcripts) : ViewModel() {
    class State(val runs: List<Interview>, val files: List<MediaFileRow>, val free: Long, val old: List<MediaFileRow>, val words: List<Pair<String, String?>>, val waiting: Int) { val bytes get() = files.sumOf { it.sizeBytes } }
    val state = combine(store.runs, store.media.all, store.words, transcripts.waiting) { r, f, w, n -> State(r, f, store.media.free(), f.old(store.now()), w.map { it.word to it.replacement }, n) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Only the recordings go. Text, facts and notes stay. */
    fun deleteFiles(files: List<MediaFileRow>) { viewModelScope.launch { for (f in files) store.media.delete(f.mediaId) } }
    fun dropWord(w: String) { viewModelScope.launch { store.dropWord(w) } }
}

@Composable
fun RecordingsScreen(go: InterviewNavigation, model: RecordingsModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var chosen by rememberSaveable { mutableStateOf(emptySet<String>()) }; var ask by rememberSaveable { mutableStateOf(false) }; var choosing by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(tr(R.string.iv_recordings_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val files = s.files.associateBy { it.mediaId }
        CardList(modifier) {
            item(key = "space") { InfoCard { CardTitle(tr(R.string.iv_space_title)); Words(tr(R.string.iv_space_used, fileSize(s.bytes), fileSize(s.free)))
                if (s.old.isNotEmpty()) { Words(trCount(R.plurals.iv_space_old, s.old.size, s.old.size, fileSize(s.old.sumOf { it.sizeBytes }))); SideButton(tr(R.string.iv_space_choose_old), Modifier.fillMaxWidth()) { chosen = s.old.map { it.mediaId }.toSet(); choosing = true } }
                if (s.files.isNotEmpty() && !choosing) SideButton(tr(R.string.iv_space_choose), Modifier.fillMaxWidth()) { choosing = true }
                if (choosing) { MainButton(trCount(R.plurals.iv_space_delete, chosen.size), Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()) { ask = true }; Muted(tr(R.string.iv_space_keeps)) }
            } }
            if (s.runs.isEmpty()) item(key = "none") { Words(tr(R.string.iv_recordings_none)) }
            for (r in s.runs) {
                item(key = r.row.runId) { RunTile(r) { go.run(r.row.runId, finished = false) } }
                if (choosing) for (t in r.kept) files[t.mediaId]?.let { f -> item(key = f.mediaId) { Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).toggleable(f.mediaId in chosen, role = Role.Checkbox) { on -> chosen = if (on) chosen + f.mediaId else chosen - f.mediaId }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(f.mediaId in chosen, null); Words("${tr(R.string.iv_run_place, t.place + 1, t.takeNo)} · ${clock(f.durationMs)} · ${fileSize(f.sizeBytes)}", Modifier.weight(1f))
                } } }
            }
            if (s.words.isNotEmpty()) { item(key = "words") { SectionTitle(tr(R.string.iv_words_title)) }; item(key = "words-text") { Muted(tr(R.string.iv_words_text)) }; for ((w, right) in s.words) item(key = "w:$w") { Row(verticalAlignment = Alignment.CenterVertically) { Words("$w → ${right.orEmpty()}", Modifier.weight(1f)); IconAction(UiR.drawable.ic_close, tr(R.string.iv_word_remove, w)) { model.dropWord(w) } } } }
        }
        if (ask) AskDialog(trCount(R.plurals.iv_space_delete, chosen.size), tr(R.string.iv_space_keeps), tr(UiR.string.delete), onDismiss = { ask = false }) { model.deleteFiles(chosen.mapNotNull(files::get)); chosen = emptySet(); choosing = false }
    }
}
