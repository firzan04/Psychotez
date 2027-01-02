package com.assessforge.proedge.feature.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.SkillCard
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.Place
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.ChartCard
import com.assessforge.proedge.ui.ChartPoint
import com.assessforge.proedge.ui.ChartTable
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LineChart
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.PatternCount
import id.psychotez.progress.NoteRow
import id.psychotez.review.Trends
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch

/** One kind of question: how it goes, and the user's own notes about it. */
@HiltViewModel
class SkillModel @Inject constructor(saved: SavedStateHandle, private val engine: EngineStore, private val book: MistakeBook, private val content: ContentDatabase) : ViewModel() {
    val skill: String = checkNotNull(saved["skill"])
    /** The answer that the next note is about. */
    val about: Place? = saved.get<String>("session")?.let { s -> saved.get<String>("at")?.toIntOrNull()?.let { Place(s, it) } }
    /** @property ratings one value for each day of practice. @property patterns the codes that the books print beside their patterns */
    data class State(val card: SkillCard?, val day: LocalDate, val ratings: List<Pair<LocalDate, Double>>, val patterns: List<PatternCount>)
    val state = engine.today.map { t -> State(engine.skills().find { it.id == skill }, t.day, engine.ratings(skill), content.library().patterns(skill)) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val notes: StateFlow<List<NoteRow>?> = book.notes(skill).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun write(text: String, linked: Boolean) { viewModelScope.launch { book.write(skill, text, about.takeIf { linked }) } }
    fun change(note: NoteRow, text: String) { viewModelScope.launch { book.change(note, text) } }
    fun pin(note: NoteRow) { viewModelScope.launch { book.pin(note) } }
    fun drop(note: NoteRow) { viewModelScope.launch { book.drop(note) } }
}

@Composable
fun SkillScreen(go: ResultsNavigation, model: SkillModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val notes by model.notes.collectAsStateWithLifecycle(); var dropping by rememberSaveable { mutableStateOf<String?>(null) }
    ScreenFrame(skillLabel(model.skill), go::back) { modifier ->
        val s = loaded; val mine = notes; if (s == null || mine == null) return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "write") { Editor(model.about != null && mine.none { it.sessionId == model.about.session && it.position == model.about.position }, model::write) }
            for (n in mine) item(key = n.noteId) { Note(n, go, model) { dropping = n.noteId } }
            s.card?.let { k -> item(key = "facts") { InfoCard { SkillFacts(k, s.day, tr(R.string.skill_stage)); if (k.active >= LEAST) SideButton(tr(R.string.skills_practise), Modifier.fillMaxWidth()) { go.practise(k.id) } } } }
            if (s.ratings.isNotEmpty()) item(key = "ratings") { RatingChart(s.ratings) }
            if (s.patterns.isNotEmpty()) item(key = "patterns") { InfoCard { CardTitle(tr(R.string.skill_patterns)); Muted(tr(R.string.skill_patterns_text)); Words(s.patterns.joinToString(", ") { "${it.code} (${it.n})" }) } }
        }
        mine.find { it.noteId == dropping }?.let { n -> AskDialog(tr(R.string.note_drop_ask), n.text, tr(R.string.real_drop_yes), onDismiss = { dropping = null }) { dropping = null; model.drop(n) } }
    }
}

/** A place for a new note. @param linked it is about the answer that the user comes from */
@Composable
private fun Editor(linked: Boolean, onSave: (String, Boolean) -> Unit) = InfoCard(border = if (linked) App.colors.accent else App.colors.outline.copy(alpha = 0.45f)) {
    var text by rememberSaveable { mutableStateOf("") }
    CardTitle(tr(R.string.note_title)); Muted(tr(if (linked) R.string.note_about else R.string.note_text))
    OutlinedTextField(text, { text = it.take(LONGEST) }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.note_field)) }, minLines = 2)
    if (text.isNotBlank()) MainButton(tr(R.string.note_save), Modifier.fillMaxWidth()) { onSave(text, linked); text = "" }
}
private const val LONGEST = 1000

@Composable
private fun Note(n: NoteRow, go: ResultsNavigation, model: SkillModel, onDrop: () -> Unit) = InfoCard {
    var text by rememberSaveable(n.updatedAt) { mutableStateOf<String?>(null) }; val now = text
    if (now == null) Words(n.text) else OutlinedTextField(now, { text = it.take(LONGEST) }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.note_field)) })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Muted(listOfNotNull(if (n.pinned) tr(R.string.note_pinned) else null, Instant.ofEpochMilli(n.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate().shown()).dotted(), Modifier.weight(1f))
        if (now == null) { IconAction(if (n.pinned) UiR.drawable.ic_flag_on else UiR.drawable.ic_flag, tr(if (n.pinned) R.string.note_unpin else R.string.note_pin)) { model.pin(n) }; IconAction(UiR.drawable.ic_edit, tr(R.string.note_edit)) { text = n.text }; IconAction(UiR.drawable.ic_clear, tr(R.string.note_drop), onClick = onDrop) }
    }
    if (now != null) MainButton(tr(R.string.note_save), Modifier.fillMaxWidth(), enabled = now.isNotBlank()) { text = null; model.change(n, now) }
    n.sessionId?.let { session -> SideButton(tr(R.string.note_question), Modifier.fillMaxWidth()) { go.sitting(session, n.position) } }
}

@Composable
private fun RatingChart(all: List<Pair<LocalDate, Double>>) {
    val points = all.takeLast(MOST); val values = points.map { on(it.second) }; val first = points.first().first; val length = ChronoUnit.DAYS.between(first, points.last().first).coerceAtLeast(1).toFloat()
    val low = (floor(values.min() / 10) * 10).coerceAtMost(80.0); val high = maxOf(ceil(values.max() / 10) * 10, low + 20)
    val way = tr(when (Trends.direction(points.map { it.second })) { 1 -> R.string.rating_up; -1 -> R.string.rating_down; else -> R.string.rating_same })
    ChartCard(tr(R.string.rating_title), listOf(way, tr(R.string.rating_spoken, values.first().roundToInt(), values.last().roundToInt())).joinToString(" "), ChartTable(listOf(tr(R.string.trends_column_day), tr(R.string.rating_column)), points.zip(values) { p, v -> listOf(p.first.brief(), "${v.roundToInt()}") }), tr(R.string.scale_note)) {
        LineChart(points.zip(values) { p, v -> ChartPoint(ChronoUnit.DAYS.between(first, p.first) / length, v, p.first.brief(), listOf(p.first.brief(), "${v.roundToInt()}").dotted()) }, low, high)
    }
}
private const val MOST = 60
