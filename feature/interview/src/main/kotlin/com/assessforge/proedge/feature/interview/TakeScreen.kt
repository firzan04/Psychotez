package com.assessforge.proedge.feature.interview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.database.MediaFileRow
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.core.media.Transcripts
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.events
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.facts
import com.assessforge.proedge.feature.interview.InterviewStore.Companion.transcript
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.AskModel
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.AiAsk
import id.psychotez.ai.Evidence
import id.psychotez.ai.SpokenAnswer
import id.psychotez.interview.AnswerFacts
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.MarkKind
import id.psychotez.interview.Point
import id.psychotez.interview.PromptKind
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.TimeMark
import id.psychotez.interview.marks
import id.psychotez.progress.InterviewMode
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.TranscriptState
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class TakeModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore, private val transcripts: Transcripts, private val ears: Ears) : ViewModel() {
    private val takeId: String = checkNotNull(saved["take"])
    class About(val run: Interview, val prompt: InterviewPrompt?, val file: MediaFileRow?, val others: List<InterviewTakeRow>, val before: List<AnswerFacts>, val writer: Recogniser)
    data class State(val take: InterviewTakeRow, val about: About, val points: Map<Point, Int>, val share: Float?) {
        val question: String? get() = take.question(about.prompt, about.run)
        /** A few words give a model nothing to read. The user's own points come first on the page, so that they are not copied from it. */
        val spoken: SpokenAnswer? get() = take.transcript?.takeIf { take.transcriptState == TranscriptState.DONE && Evidence.words(it.text).size >= FEWEST_WORDS }?.let { t -> question?.let { SpokenAnswer(it, t.text, about.prompt?.kind == PromptKind.TECHNICAL) } }
        private companion object { const val FEWEST_WORDS = 20 }
    }
    private val about = MutableStateFlow<About?>(null); val gone = MutableStateFlow(false)
    val state = combine(store.take(takeId), about, store.ratings(takeId), transcripts.now) { t, a, p, n -> if (t == null || a == null) null else State(t, a, p, n?.takeIf { it.takeId == takeId }?.share) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val mutableSaid = MutableStateFlow<Int?>(null); val said = mutableSaid.asStateFlow()
    val learned = MutableStateFlow<Pair<String, String>?>(null)
    fun saidSeen() { mutableSaid.value = null }

    init { viewModelScope.launch {
        val t = store.take(takeId).first(); val run = t?.let { store.run(it.runId).first() }; if (run == null) { gone.value = true; return@launch }
        val all = store.runs.first().filter { it.lang == run.lang }.flatMap { it.takes }; val pack = ears.carefulPack(run.lang)
        about.value = About(run, store.prompt(t.promptId, run.lang), t.mediaId?.let { store.media.find(it) }, store.takesOf(t.promptId).filter { it.takeId != takeId }, all.filter { it.createdAt < t.createdAt && it.transcriptState == TranscriptState.DONE }.takeLast(5).mapNotNull { it.facts }, Recogniser(pack, pack?.let(ears::pace)))
    } }
    fun uri(file: MediaFileRow) = store.media.uri(file)
    fun isBook(id: String) = store.isBook(id)
    fun mark(kind: MarkKind, at: Long, text: String = "") { viewModelScope.launch { store.mark(takeId, TimeMark(kind, at, at, text)) } }
    fun unmark(m: TimeMark) { viewModelScope.launch { store.unmark(takeId, m) } }
    fun note(text: String) { viewModelScope.launch { store.note(takeId, text) } }
    fun rate(points: Map<Point, Int>, p: Point, n: Int) { viewModelScope.launch { store.rate(takeId, if (points[p] == n) points - p else points + (p to n)) } }
    fun correct(place: Int, text: String) { viewModelScope.launch { learned.value = store.correct(takeId, place, text) } }
    fun write() { viewModelScope.launch { store.readAgain(takeId) } }
    fun watched(ms: Long) = store.watched(takeId, (ms / 1000).toInt())
    fun toGallery(file: MediaFileRow, name: String) { viewModelScope.launch { mutableSaid.value = try { store.media.toGallery(file, name); R.string.iv_saved_to_gallery } catch (_: IOException) { R.string.iv_not_saved } } }
    fun delete() { viewModelScope.launch { state.value?.take?.let { store.deleteTake(it) }; gone.value = true } }
}

/** One answer: the recording, what was said, and facts that can be counted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TakeScreen(go: InterviewNavigation, model: TakeModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val gone by model.gone.collectAsStateWithLifecycle(); val said by model.said.collectAsStateWithLifecycle(); val learned by model.learned.collectAsStateWithLifecycle(); val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(gone) { if (gone) go.back() }
    val word = said?.let { tr(it).toString() }; LaunchedEffect(word) { word?.let { snackbar.showSnackbar(it); model.saidSeen() } }
    val rule = learned?.let { tr(R.string.iv_learned, it.first, it.second).toString() }; LaunchedEffect(rule) { rule?.let { snackbar.showSnackbar(it); model.learned.value = null } }
    var delete by rememberSaveable { mutableStateOf(false) }; var edit by rememberSaveable { mutableStateOf<Int?>(null) }; var writing by rememberSaveable { mutableStateOf<Long?>(null) }
    val s = loaded; val file = s?.about?.file; val clip = rememberClip(remember(file) { file?.let(model::uri) }, model::watched); s?.about?.prompt?.let { NoScreenshots(model.isBook(it.id)) }
    ScreenFrame(tr(R.string.iv_take_title), go::back, snackbar = snackbar) { modifier ->
        if (s == null) return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        val t = s.take; val transcript = t.transcript; val all = remember(t) { marks(transcript, transcript?.speech.orEmpty(), t.events) }; val prompt = s.about.prompt
        CardList(modifier) {
            item(key = "question") { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Words(s.question ?: tr(R.string.iv_prompt_gone), weight = FontWeight.SemiBold); if (s.question != null && transcript?.asked != null) Muted(tr(R.string.iv_asked_by_model)); Muted(tr(R.string.iv_take_line, t.takeNo, date(t.createdAt))) } }
            if (t.end != TakeEnd.GOOD) t.end?.let { e -> item(key = "end") { StatusLine(UiR.drawable.ic_warning, tr(e.label), App.colors.warn) } }
            item(key = "player") { if (clip == null) InfoCard { Words(tr(R.string.iv_not_here)) } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ClipPicture(clip); if (clip.problem == null) ClipControls(clip, all) } }
            if (clip != null) item(key = "add") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.iv_add_filler)) { model.mark(MarkKind.FILLER, clip.at) }; SideButton(tr(R.string.iv_add_note)) { clip.pause(); writing = clip.at } } }
            writing?.let { at -> item(key = "writing") { InfoCard(border = App.colors.accent) { Write(tr(R.string.iv_note_title, clock(at)), null, "", { writing = null }) { writing = null; if (it.isNotBlank()) model.mark(MarkKind.NOTE, at, it.trim()) } } } }
            item(key = "text") { Text(s, clip?.at, { clip?.seek(it) }, edit, { edit = it }, model, go) }
            t.facts?.let { f -> item(key = "facts") { Facts(f, t.events.count { it.kind == MarkKind.FILLER }, s.about.before) } }
            if (all.any { it.kind != MarkKind.PAUSE && it.kind != MarkKind.FILLER } || t.events.isNotEmpty()) item(key = "marks") { Marks(all.filter { it.kind.noticed || it.kind == MarkKind.NOTE || it in t.events }, clip, t.events, model::unmark) }
            if (prompt != null) item(key = "rate") { Rate(prompt.points, s.points) { p, n -> model.rate(s.points, p, n) } }
            s.spoken?.let { a -> item(key = "model") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { val lang = langOf(); AskModel(AiAsk.RateAnswer(t.takeId, a, lang)); AskModel(AiAsk.FollowUp(t.takeId, a, s.about.run.lang)) } } }
            item(key = "note") { NoteCard(t.notes, model::note) }
            if (s.about.others.isNotEmpty()) item(key = "others") { InfoCard { CardTitle(tr(R.string.iv_compare)); for (o in s.about.others.takeLast(4)) SideButton(tr(R.string.iv_compare_with, date(o.createdAt)), Modifier.fillMaxWidth()) { go.compare(o.takeId, t.takeId) } } }
            item(key = "file") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file != null) { val name = "Interview ${t.createdAt / 1000}"; SideButton(tr(if (s.about.run.row.mode == InterviewMode.VIDEO) R.string.iv_to_gallery else R.string.iv_to_music)) { model.toGallery(file, name) } }; SideButton(tr(R.string.iv_delete_take)) { delete = true }
            } }
        }
    }
    if (delete) AskDialog(tr(R.string.iv_delete_take_ask), tr(R.string.iv_delete_take_text), tr(UiR.string.delete), onDismiss = { delete = false }) { model.delete() }
}

/** A place to write, in the page itself, so that the text above stays readable while the keyboard is open. */
@Composable
private fun Write(title: CharSequence, text: CharSequence?, old: String, onClose: () -> Unit, onDone: (String) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    var now by rememberSaveable(old) { mutableStateOf(old) }; Words(title, weight = FontWeight.SemiBold); if (text != null) Muted(text)
    OutlinedTextField(now, { now = it }, Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr(R.string.iv_save)) { onDone(now) }; SideButton(tr(UiR.string.cancel), onClick = onClose) }
}

/** What was said, sentence by sentence. A tap jumps there. */
@Composable
private fun Text(s: TakeModel.State, at: Long?, onSeek: (Long) -> Unit, edit: Int?, onEdit: (Int?) -> Unit, model: TakeModel, go: InterviewNavigation) = InfoCard {
    val t = s.take; val w = s.about.writer; CardTitle(tr(R.string.iv_what_said))
    // Without the recording nothing can be written any more, for example after a move to a new phone.
    if (s.about.file == null && t.transcriptState != TranscriptState.DONE) { Muted(tr(R.string.iv_not_here)); return@InfoCard }
    when (t.transcriptState) {
        TranscriptState.DONE -> { val said = t.transcript?.said.orEmpty()
            if (said.isEmpty()) Words(tr(R.string.iv_nothing_heard)) else Muted(tr(R.string.iv_text_hint))
            said.forEachIndexed { i, line -> val now = at != null && at >= line.start && at < (said.getOrNull(i + 1)?.start ?: line.end)
                if (i == edit) Write(tr(R.string.iv_edit_title), tr(R.string.iv_edit_text), line.text, { onEdit(null) }) { onEdit(null); model.correct(i, it) }
                else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Words(line.text, Modifier.weight(1f).clickable(role = Role.Button) { onSeek(line.start) }.defaultMinSize(minHeight = 40.dp).padding(vertical = 6.dp).semantics { selected = now }, color = if (now) App.colors.accent else App.colors.ink, weight = if (now) FontWeight.SemiBold else null)
                    IconAction(UiR.drawable.ic_edit, tr(R.string.iv_edit_line, i + 1)) { onEdit(i) }
                }
            }
        }
        TranscriptState.WAITING, TranscriptState.RUNNING -> { StatusLine(UiR.drawable.ic_clock, tr(R.string.iv_writing), App.colors.accent); LinearProgressIndicator({ s.share ?: 0f }, Modifier.fillMaxWidth()); w.pace?.let { Muted(tr(R.string.iv_writing_wait, clock(t.answerMs * it / 1000))) } ?: if (w.pack != null) Muted(tr(R.string.iv_writing_first)) else Unit }
        TranscriptState.FACTS -> if (w.pack == null) { Words(tr(R.string.iv_text_none)); SideButton(tr(R.string.iv_text_get), Modifier.fillMaxWidth(), onClick = go::packs) } else MainButton(tr(R.string.iv_write_now), Modifier.fillMaxWidth(), onClick = model::write)
        TranscriptState.FAILED -> { StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_write_failed), App.colors.warn); SideButton(tr(R.string.iv_write_again), Modifier.fillMaxWidth(), onClick = model::write) }
        TranscriptState.NONE -> Muted(tr(R.string.iv_not_here))
    }
}

@Composable
internal fun Facts(f: AnswerFacts, marked: Int, before: List<AnswerFacts>) = InfoCard {
    CardTitle(tr(R.string.iv_facts)); fun mean(pick: (AnswerFacts) -> Int?) = before.mapNotNull(pick).takeIf { it.size >= 2 }?.average()?.toInt()
    Fact(tr(R.string.iv_fact_time), clock(f.lengthMs), tr(R.string.iv_fact_time_note, f.used))
    f.startMs?.let { Fact(tr(R.string.iv_fact_start), tr(R.string.iv_seconds_one, "%.1f".format(it / 1000.0))) }
    f.pace?.let { p -> Fact(tr(R.string.iv_fact_pace), tr(R.string.iv_fact_pace_value, p), mean { it.pace }?.let { tr(R.string.iv_fact_before, before.size, it) }) }
    Fact(tr(R.string.iv_fact_pauses), "${f.pauses}", if (f.pauses > 0) tr(R.string.iv_fact_pauses_note, "%.1f".format(f.longestPauseMs / 1000.0)) else null)
    f.fillerCount?.let { n -> Fact(tr(R.string.iv_fact_fillers), tr(R.string.iv_at_least, n + marked), (f.fillers.orEmpty().entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}×" }).ifEmpty { null }) }
    f.repeats?.let { Fact(tr(R.string.iv_fact_repeats), "$it") }
    f.good?.let { Fact(tr(R.string.iv_fact_loud), tr(R.string.iv_percent, it), tr(R.string.iv_fact_loud_note)) }
    Muted(tr(R.string.iv_facts_note))
}

@Composable
private fun Marks(all: List<TimeMark>, clip: Clip?, own: List<TimeMark>, onRemove: (TimeMark) -> Unit) = InfoCard {
    CardTitle(tr(R.string.iv_marks))
    for (m in all) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MarkSign(m.kind); Words(clock(m.start) + "  " + (m.text.ifEmpty { tr(m.kind.label).toString() }), Modifier.weight(1f).clickable(enabled = clip != null, role = Role.Button) { clip?.seek((m.start - 500).coerceAtLeast(0)) }.padding(vertical = 8.dp))
        if (m in own && !m.kind.noticed) IconAction(UiR.drawable.ic_close, tr(R.string.iv_mark_remove)) { onRemove(m) }
    }
    if (all.any { it.kind.noticed }) Muted(tr(R.string.iv_marks_note))
}

/** The five points side by side, and never a total. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Rate(points: List<Point>, chosen: Map<Point, Int>, onRate: (Point, Int) -> Unit) = InfoCard {
    var open by rememberSaveable { mutableStateOf<Point?>(null) }; CardTitle(tr(R.string.iv_rate)); Muted(tr(R.string.iv_rate_text))
    for (p in points) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) { Words(tr(p.label), weight = FontWeight.SemiBold); TextButton({ open = if (open == p) null else p }) { Words(tr(if (open == p) R.string.iv_rate_hide else R.string.iv_rate_show)) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (n in 1..5) Chip("$n", chosen[p] == n) { onRate(p, n) } }
        if (open == p) p.scale.forEachIndexed { i, t -> Muted("${i * 2 + 1}: " + tr(t)) }
    }
}
