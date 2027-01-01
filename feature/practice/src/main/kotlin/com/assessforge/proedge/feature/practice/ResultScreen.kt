package com.assessforge.proedge.feature.practice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.QuestionResult
import com.assessforge.proedge.core.session.RunResult
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ResultCard
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.LocalModelHelp
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.question.Why
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.askWhy
import id.psychotez.content.model.emptyAnswer
import id.psychotez.pack.Score
import id.psychotez.progress.EndState
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class ResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore, val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); val boards = views.associateBy { it.kind }
    private val mutableResult = MutableStateFlow<RunResult?>(null); val result: StateFlow<RunResult?> = mutableResult.asStateFlow()
    init { viewModelScope.launch { mutableResult.value = withContext(Dispatchers.Default) { store.result(runId) } } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
}

@Composable
fun ResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, model: ResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf<Int?>(null) }; val r = result
    if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards) {
        val at = open
        if (at != null && at in r.questions.indices) Review(r, at, { open = it }) { open = null }
        else Summary(r, onBack, onAgain, { open = it }, model::note)
    }
}

@Composable
internal fun Summary(r: RunResult, onBack: () -> Unit, onAgain: (String) -> Unit, onOpen: (Int) -> Unit, onNote: (String) -> Unit) = ScreenFrame(r.pack.title.of(langOf()), onBack, bottom = {
    RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { onAgain(r.pack.id) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) }
}) { modifier ->
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val lang = langOf(); val total = r.total
    CardList(modifier) {
        item(key = "total") {
            ResultCard {
                RunFacts(r.run.endState == EndState.INTERRUPTED, r.factor)
                if (total.all > 0) {
                    Words(tr(R.string.brief_points, format.format(total.points), total.all), style = MaterialTheme.typography.headlineSmall.tabular(), weight = FontWeight.Bold)
                    if (r.pack.wrongPoints < 0) Words(tr(R.string.result_plain, format.format(total.plain)))
                    Counts(total)
                }
                if (total.unscored > 0) Words(tr(R.string.result_unscored, total.unscored))
                val seen = r.questions.count { it.slot.seen }; if (seen > 0) Muted(tr(R.string.result_time, clockText(total.activeMs / 1000), clockText(total.activeMs / 1000 / seen)))
            }
        }
        if (r.pack.sections.size > 1) item(key = "parts") { InfoCard { CardTitle(tr(R.string.result_parts)); r.pack.sections.forEachIndexed { i, s -> val score = r.score(i); Column { Words(s.title.of(lang), weight = FontWeight.Medium); if (score.all > 0) Counts(score); if (score.unscored > 0) Muted(tr(R.string.result_unscored, score.unscored)) } } } }
        if (r.away.isNotEmpty()) item(key = "away") { AwayCard(r.away.map { it.position + 1 to it.ms }) }
        item(key = "prepare") { remember(r, lang) { r.questions.mapNotNull { q -> q.question?.askWhy(q.answer, lang) } }.let { LocalModelHelp.current?.Prepare(it) } }
        item(key = "note") { NoteCard(r.run.note.orEmpty(), onNote) }
        item(key = "list") {
            InfoCard {
                CardTitle(tr(R.string.result_list)); Muted(tr(R.string.result_questions_text))
                r.questions.forEachIndexed { i, q -> Line(i, q, r.pack.sections.size > 1) { onOpen(i) } }
            }
        }
    }
}

@Composable
private fun Counts(s: Score) = Muted(tr(R.string.result_counts, s.right, s.wrong, s.empty))

@Composable
private fun Line(i: Int, q: QuestionResult, parts: Boolean, onOpen: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    val (icon, word, color) = look(q)
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
    Words((if (parts) "${q.part + 1}." else "") + "${(if (parts) q.position else i) + 1}", weight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.tabular())
    Words(tr(word), Modifier.weight(1f), color = color)
    if (q.slot.flagged) Icon(painterResource(UiR.drawable.ic_flag_on), tr(R.string.run_with_flag).toString(), Modifier.size(18.dp), tint = App.colors.warn)
    Words(clockText(q.mark.activeMs / 1000), color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium.tabular())
}

@Composable
private fun look(q: QuestionResult) = when {
    q.question == null -> Triple(UiR.drawable.ic_dash, R.string.result_gone, App.colors.inkSoft)
    q.mark.fraction == null -> Triple(if (q.mark.empty) UiR.drawable.ic_dash else UiR.drawable.ic_check, if (q.mark.empty) R.string.result_empty else R.string.run_answered, App.colors.inkSoft)
    q.mark.empty -> Triple(UiR.drawable.ic_dash, R.string.result_empty, App.colors.inkSoft)
    q.mark.right -> Triple(UiR.drawable.ic_tick, R.string.result_right, App.colors.good)
    (q.mark.fraction ?: 0.0) > 0 -> Triple(UiR.drawable.ic_dash, R.string.result_partly, App.colors.warn)
    else -> Triple(UiR.drawable.ic_close, R.string.result_wrong, App.colors.bad)
}

@Composable
private fun Review(r: RunResult, at: Int, onOpen: (Int) -> Unit, onClose: () -> Unit) {
    val q = r.questions[at]; BackHandler(onBack = onClose); NoScreenshots(q.question?.imported == true)
    ScreenFrame(tr(R.string.practice_place, at + 1, r.questions.size), onClose, bottom = { RunButtons { SideButton(tr(R.string.run_previous), Modifier.weight(1f), enabled = at > 0) { onOpen(at - 1) }; MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), enabled = at < r.questions.lastIndex) { onOpen(at + 1) } } }) { modifier ->
        androidx.compose.runtime.key(at) { CardList(modifier) {
            item(key = "q$at") {
                val question = q.question
                if (question == null) InfoCard { Words(tr(R.string.run_book_gone)) } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val (icon, word, color) = look(q); StatusLine(icon, tr(word).toString() + " · " + clockText(q.mark.activeMs / 1000) + if (q.slot.timedOut) " · " + tr(R.string.result_timed_out) else "", color)
                    QuestionPane(question.shared, question.body, question.type, q.answer ?: question.body.response.emptyAnswer(), mode = RenderMode.REVIEW, key = question.key, task = question.task)
                    Why(question, q.answer)
                }
            }
        } }
    }
}
