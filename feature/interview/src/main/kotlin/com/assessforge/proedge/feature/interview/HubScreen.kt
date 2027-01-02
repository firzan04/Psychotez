package com.assessforge.proedge.feature.interview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.core.media.Transcripts
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.interview.InterviewFormat
import id.psychotez.progress.InterviewMode
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What writes the text. [pace] is in milliseconds of work for a second of speech. */
class Recogniser(val pack: String?, val pace: Int?)

@HiltViewModel
class InterviewHubModel @Inject constructor(private val store: InterviewStore, private val ears: Ears, transcripts: Transcripts) : ViewModel() {
    data class State(val formats: List<Pair<InterviewFormat, InterviewFormat?>>, val open: List<Interview>, val done: List<Interview>, val waiting: Int)
    val state = combine(store.formats, store.runs, transcripts.waiting) { f, r, w -> State(f, r.filter { it.row.endedAt == null && it.takes.isNotEmpty() }, r.filter { it.row.endedAt != null }, w) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val found = store.found
    val recogniser = MutableStateFlow<Recogniser?>(null)
    fun look() { viewModelScope.launch { store.tidy(); store.startReading() }; viewModelScope.launch { val id = ears.carefulPack(Lang.ID); recogniser.value = Recogniser(id, id?.let(ears::pace)) } }
    fun foundSeen() = store.foundSeen()
}

/** Everything around interviews: formats to practise, tools to get ready, and what was recorded. */
@Composable
fun InterviewHubScreen(go: InterviewNavigation, model: InterviewHubModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val found by model.found.collectAsStateWithLifecycle(); val recogniser by model.recogniser.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.look() }
    ScreenFrame(tr(R.string.iv_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            found?.let { f -> item(key = "found") { InfoCard(border = App.colors.warn) {
                StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_found_title), App.colors.warn); Words(if (f.saved > 0) trCount(R.plurals.iv_found_saved, f.saved) else tr(R.string.iv_found_lost)); SideButton(tr(R.string.iv_found_ok), onClick = model::foundSeen)
            } } }
            for (r in s.open) item(key = r.row.runId) { InfoCard(border = App.colors.accent) {
                CardTitle(r.format.label()); Muted(tr(R.string.iv_open_state, r.kept.map { it.place }.distinct().size, r.promptIds.size))
                MainButton(tr(R.string.iv_go_on), Modifier.fillMaxWidth()) { if (r.row.mode == InterviewMode.VIDEO) go.studio(r.row.runId) else go.voice(r.row.runId) }
            } }
            item(key = "formats") { SectionTitle(tr(R.string.iv_formats)) }
            for ((base, own) in s.formats) item(key = base.id) { FormatTile(own ?: base, changed = own != null) { go.brief(base.id) } }
            item(key = "voice") { InfoCard(onClick = go::voiceBrief) { Words(tr(R.string.iv_voice_title), weight = FontWeight.SemiBold); Muted(tr(R.string.iv_voice_text)) } }
            item(key = "tools") { SectionTitle(tr(R.string.iv_tools)) }
            item(key = "ready") { Tool(R.string.iv_ready_title, R.string.iv_ready_text, go::ready) }
            item(key = "mirror") { Tool(R.string.iv_mirror_title, R.string.iv_mirror_text, go::mirror) }
            item(key = "stories") { Tool(R.string.iv_stories_title, R.string.iv_stories_text, go::stories) }
            item(key = "video") { Tool(R.string.iv_video_title, R.string.iv_video_text, go::video) }
            if (s.done.isNotEmpty()) {
                item(key = "done") { SectionTitle(tr(R.string.iv_done)) }
                for (r in s.done.take(3)) item(key = r.row.runId) { RunTile(r) { go.run(r.row.runId, finished = false) } }
                item(key = "all") { SideButton(tr(R.string.iv_all_recordings), Modifier.fillMaxWidth(), onClick = go::recordings) }
            }
            item(key = "text") { InfoCard {
                CardTitle(tr(R.string.iv_text_title)); val r = recogniser
                if (r != null) if (r.pack == null) { Words(tr(R.string.iv_text_none)); SideButton(tr(R.string.iv_text_get), Modifier.fillMaxWidth(), onClick = go::packs) } else Words(r.pace?.let { tr(R.string.iv_text_pace, clock(it * 60L)) } ?: tr(R.string.iv_text_ready))
                if (s.waiting > 0) StatusLine(UiR.drawable.ic_clock, trCount(R.plurals.iv_text_waiting, s.waiting), App.colors.accent)
            } }
            item(key = "private") { StatusLine(UiR.drawable.ic_check, tr(R.string.iv_private), App.colors.inkSoft) }
        }
    }
}

@Composable
private fun Tool(title: Int, text: Int, onClick: () -> Unit) = InfoCard(onClick = onClick) { Words(tr(title), weight = FontWeight.SemiBold); Muted(tr(text)) }

@Composable
private fun FormatTile(f: InterviewFormat, changed: Boolean, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Words(f.label(), weight = FontWeight.SemiBold)
    Muted(if (f.prepareSeconds > 0) trCount(R.plurals.iv_format_line, f.questions, f.questions, f.prepareSeconds, clock(f.answerSeconds * 1000L)) else trCount(R.plurals.iv_format_free, f.questions, f.questions, clock(f.answerSeconds * 1000L)))
    f.style?.let { Muted(tr(R.string.iv_format_style, it)) }; if (changed) Muted(tr(R.string.iv_format_changed))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunTile(r: Interview, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Words(r.format.label(), weight = FontWeight.SemiBold); Muted(date(r.row.startedAt))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Muted(trCount(R.plurals.iv_answers, r.kept.size)); Muted(tr(if (r.row.mode == InterviewMode.VIDEO) R.string.iv_mode_video else R.string.iv_mode_voice)) }
}
