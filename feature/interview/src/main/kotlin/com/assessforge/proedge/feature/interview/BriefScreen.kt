package com.assessforge.proedge.feature.interview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.LiveTalk
import com.assessforge.proedge.core.ai.Readiness
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask
import id.psychotez.ai.LiveWire
import id.psychotez.content.model.Lang
import id.psychotez.interview.InterviewFormat
import id.psychotez.interview.InterviewFormats
import id.psychotez.interview.Lead
import id.psychotez.interview.PromptKind
import id.psychotez.interview.spaceFor
import id.psychotez.pack.PackOrigin
import id.psychotez.progress.InterviewMode
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class BriefModel @Inject constructor(saved: SavedStateHandle, private val store: InterviewStore, private val audio: UnifiedAudioEngine, private val ears: Ears, desk: AiDesk, private val live: LiveTalk) : ViewModel() {
    private val base = InterviewFormats.of(saved["format"] ?: InterviewFormats.voice.id)
    /**
     * @property speaks the app has a voice for the language
     * @property writes it can show what was said
     * @property model what could ask about an answer, quickly enough for a conversation
     * @property live Gemini could lead the whole interview
     */
    data class State(val base: InterviewFormat, val format: InterviewFormat, val book: Int, val lang: Lang?, val source: Source, val kinds: Set<PromptKind>, val speaks: Boolean = true, val writes: Boolean = true, val model: Readiness.Ready? = null, val live: Boolean = false) {
        val voice get() = base.id == InterviewFormats.voice.id; val changed get() = format != base
        /** What was chosen before may be gone since. */
        val lead get() = when (format.lead) { Lead.MODEL -> if (model != null) Lead.MODEL else Lead.PHONE; Lead.LIVE -> if (live) Lead.LIVE else Lead.PHONE; Lead.PHONE -> Lead.PHONE }
    }
    private data class Choice(val format: InterviewFormat?, val lang: Lang?, val source: Source = Source.ALL, val kinds: Set<PromptKind> = PromptKind.entries.toSet(), val speaks: Boolean = true, val writes: Boolean = true)
    private val choice = MutableStateFlow(Choice(null, null)); val begun = MutableStateFlow<String?>(null); val nothing = MutableStateFlow(false); val limit = MutableStateFlow(false)
    private val quick = desk.readiness(AiTask.FOLLOW_UP).map { r -> (r as? Readiness.Ready)?.takeIf { it.place != AiPlace.PHONE || (it.seconds ?: Int.MAX_VALUE) <= QUICK_S } }
    val state = combine(choice, store.bookPrompts, quick, live.ready) { c, n, m, l -> c.format?.let { State(base, it, n, c.lang, c.source, c.kinds, c.speaks, c.writes, m.takeIf { c.writes }, l) } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    init { viewModelScope.launch { val own = store.ownFormat(base.id); choice.update { it.copy(format = own ?: base) } } }

    fun lang(l: Lang) { choice.update { it.copy(lang = l) }; viewModelScope.launch { val speaks = audio.canSpeak(voiceOf(l)); val writes = ears.carefulPack(l) != null; choice.update { if (it.lang == l) it.copy(speaks = speaks, writes = writes) else it } } }
    fun source(s: Source) = choice.update { it.copy(source = s) }
    /** At least one kind stays chosen. */
    fun kind(k: PromptKind) = choice.update { c -> val next = if (c.kinds.size == PromptKind.entries.size) setOf(k) else if (k in c.kinds) c.kinds - k else c.kinds + k; c.copy(kinds = next.ifEmpty { PromptKind.entries.toSet() }) }
    fun format(f: InterviewFormat) { choice.update { it.copy(format = f) }; viewModelScope.launch { if (f == base) store.dropFormat(base.id) else store.keepFormat(f) } }
    fun reset() = format(base)
    private var starting: Job? = null
    fun start() { if (starting?.isActive != true && begun.value == null) starting = viewModelScope.launch { val c = choice.value; val f = c.format?.copy(lead = state.value?.lead ?: Lead.PHONE) ?: return@launch; limit.value = f.lead == Lead.LIVE && live.trouble() != null; if (limit.value) return@launch
        try { begun.value = store.begin(f, if (base.id == InterviewFormats.voice.id) InterviewMode.VOICE else InterviewMode.VIDEO, c.lang ?: Lang.EN, c.source, c.kinds) } catch (_: IllegalStateException) { nothing.value = true }
    } }
    private companion object { /** Longer than this, nobody waits in an interview. */ const val QUICK_S = 15 }
}
/** The accent of the interviewer. */
internal fun voiceOf(l: Lang) = if (l == Lang.ID) "id-ID" else "en-GB"

/** What will happen, and what can be chosen before. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InterviewBriefScreen(go: InterviewNavigation, model: BriefModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val begun by model.begun.collectAsStateWithLifecycle(); val nothing by model.nothing.collectAsStateWithLifecycle(); val limit by model.limit.collectAsStateWithLifecycle(); val own = langOf()
    LaunchedEffect(own) { if (loaded?.lang == null) model.lang(own) }
    LaunchedEffect(begun) { begun?.let { model.begun.value = null; if (loaded?.voice == true) go.voice(it) else go.studio(it) } }
    var change by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(loaded?.format?.label() ?: "", go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val f = s.format
        CardList(modifier) {
            item(key = "what") { InfoCard {
                Words(if (s.voice) trCount(R.plurals.iv_voice_line, f.questions, f.questions, clock(f.answerSeconds * 1000L)) else if (f.prepareSeconds > 0) trCount(R.plurals.iv_format_line, f.questions, f.questions, f.prepareSeconds, clock(f.answerSeconds * 1000L)) else trCount(R.plurals.iv_format_free, f.questions, f.questions, clock(f.answerSeconds * 1000L)), weight = FontWeight.SemiBold)
                if (!s.voice) { Words(f.repeats()); Words(tr(if (f.strict) R.string.iv_intro_strict else R.string.iv_intro_notes)) } else Words(tr(R.string.iv_voice_how))
                f.note?.let { Muted(it.shown()) }; if (f.origin == PackOrigin.PUBLISHER && !s.changed) f.checkedOn?.let { Muted(tr(R.string.iv_checked_on, it)) }; if (s.changed) Muted(tr(R.string.iv_format_changed))
                if (!s.voice) Muted(tr(R.string.iv_space_each, fileSize(spaceFor(f.answerSeconds) - 200_000_000)))
            } }
            item(key = "lang") { Choice(R.string.iv_language) { Chip(tr(R.string.iv_lang_id), s.lang == Lang.ID) { model.lang(Lang.ID) }; Chip(tr(R.string.iv_lang_en), s.lang == Lang.EN) { model.lang(Lang.EN) } } }
            item(key = "kinds") { Choice(R.string.iv_kinds) { for (k in PromptKind.entries) Chip(tr(k.label), k in s.kinds) { model.kind(k) } } }
            if (s.book > 0) item(key = "source") { Choice(R.string.iv_source) { Chip(tr(R.string.iv_source_all), s.source == Source.ALL) { model.source(Source.ALL) }; Chip(tr(R.string.iv_source_own), s.source == Source.OWN) { model.source(Source.OWN) }; Chip(tr(R.string.iv_source_book, s.book), s.source == Source.BOOK) { model.source(Source.BOOK) } } }
            if (s.voice) {
                if (s.model != null || s.live) item(key = "lead") { InfoCard {
                    Words(tr(R.string.iv_lead), weight = FontWeight.SemiBold)
                    Row { Chip(tr(R.string.iv_lead_phone), s.lead == Lead.PHONE) { model.format(f.copy(lead = Lead.PHONE)) }; if (s.model != null) Chip(tr(R.string.iv_lead_model), s.lead == Lead.MODEL) { model.format(f.copy(lead = Lead.MODEL)) }; if (s.live) Chip(tr(R.string.iv_lead_live), s.lead == Lead.LIVE) { model.format(f.copy(lead = Lead.LIVE)) } }
                    Muted(when (s.lead) { Lead.PHONE -> tr(R.string.iv_lead_phone_text); Lead.LIVE -> tr(R.string.iv_lead_live_text, (LiveWire.LONGEST_MS / 60_000).toInt()); Lead.MODEL -> tr(when (s.model?.place) { AiPlace.PHONE -> R.string.iv_lead_model_phone; AiPlace.HOME -> R.string.iv_lead_model_home; else -> R.string.iv_lead_model_cloud }, s.model?.model.orEmpty()) })
                } }
                if (s.lead != Lead.LIVE) item(key = "patience") { Choice(R.string.iv_patience) { for (p in InterviewFormats.PATIENCE) Chip(if (p == null) tr(R.string.iv_patience_button) else tr(if (p < 2_000) R.string.iv_patience_short else R.string.iv_patience_long), f.patienceMs == p) { model.format(f.copy(patienceMs = p)) } } }
                if (!s.speaks) item(key = "silent") { InfoCard(border = App.colors.warn) { StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_no_voice), App.colors.warn); SideButton(tr(R.string.iv_no_voice_get), Modifier.fillMaxWidth(), onClick = go::sounds) } }
                item(key = "headphones") { Muted(tr(R.string.iv_headphones)) }
            }
            if (!s.writes) item(key = "text") { InfoCard { Words(tr(R.string.iv_text_none)); SideButton(tr(R.string.iv_text_get), Modifier.fillMaxWidth(), onClick = go::packs) } }
            item(key = "start") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr(if (s.voice) R.string.iv_start else R.string.iv_to_camera), Modifier.fillMaxWidth(), onClick = model::start); if (nothing) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_no_questions), App.colors.warn); if (limit) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_live_limit), App.colors.warn) } }
            if (!s.voice && !change) item(key = "change") { SideButton(tr(R.string.iv_change), Modifier.fillMaxWidth()) { change = true } }
            if (!s.voice && change) item(key = "changing") { InfoCard {
                CardTitle(tr(R.string.iv_change)); Muted(tr(R.string.iv_change_text))
                Words(tr(R.string.iv_questions)); Row { for (n in listOf(1, 3, 5, 6, 10)) Chip("$n", f.questions == n) { model.format(f.copy(questions = n)) } }
                Words(tr(R.string.iv_prepare)); Row { for (n in InterviewFormats.PREPARE) Chip(if (n == 0) tr(R.string.iv_prepare_none) else tr(R.string.iv_seconds, n), f.prepareSeconds == n) { model.format(f.copy(prepareSeconds = n)) } }
                Words(tr(R.string.iv_answer)); Row { for (n in InterviewFormats.ANSWER) Chip(clock(n * 1000L), f.answerSeconds == n) { model.format(f.copy(answerSeconds = n)) } }
                Words(tr(R.string.iv_repeats)); Row { for (n in InterviewFormats.TAKES) Chip(if (n == null) tr(R.string.iv_repeat_any) else if (n == 0) tr(R.string.iv_repeat_none) else tr(R.string.iv_repeat_one), f.newTakes == n) { model.format(f.copy(newTakes = n)) } }
                if (s.changed) SideButton(tr(R.string.iv_change_reset), onClick = model::reset)
            } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Row(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
@Composable
private fun Choice(title: Int, content: @Composable () -> Unit) = InfoCard { Words(tr(title), weight = FontWeight.SemiBold); Row(content) }
