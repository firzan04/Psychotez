package com.assessforge.proedge.feature.assistant

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.ai.AiAnswer
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.AiEvent
import com.assessforge.proedge.core.ai.ModelJobs
import com.assessforge.proedge.core.ai.Readiness
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.ModelHelp
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.AiAsk
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiResult
import id.psychotez.ai.AiTask
import id.psychotez.ai.Prompts
import id.psychotez.ai.WrittenPart
import id.psychotez.review.Mistake
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One text: whether it can be written, the work on it, and the text. */
@HiltViewModel
class TextModel @Inject constructor(private val desk: AiDesk) : ViewModel() {
    private val mutableReady = MutableStateFlow<Readiness>(Readiness.Off); val ready: StateFlow<Readiness> = mutableReady.asStateFlow()
    private val mutableNow = MutableStateFlow<AiEvent?>(null); val now: StateFlow<AiEvent?> = mutableNow.asStateFlow()
    private var ask: AiAsk? = null; private var work: Job? = null

    fun open(ask: AiAsk) {
        if (this.ask == ask) return
        this.ask = ask; work?.cancel(); mutableNow.value = null
        work = viewModelScope.launch { desk.readiness(ask).collect { r -> mutableReady.value = r; if (mutableNow.value == null) desk.saved(ask)?.let { mutableNow.value = AiEvent.Done(it) } } }
    }
    private var writing: Job? = null
    fun write(at: AiPlace? = null) { val a = ask ?: return; writing?.cancel(); writing = viewModelScope.launch { desk.ask(a, at).collect { mutableNow.value = it } } }
    fun stop() { writing?.cancel(); mutableNow.value = null }
    fun wrong(answer: AiAnswer) { viewModelScope.launch { desk.markWrong(answer.id); mutableNow.value = null } }
}

@HiltViewModel
class PrepareModel @Inject constructor(private val jobs: ModelJobs, desk: AiDesk) : ViewModel() {
    val ready = desk.readiness(AiTask.EXPLAIN).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Readiness.Off); val waiting = jobs.waiting
    private val mutableAsked = MutableStateFlow(false); val asked = mutableAsked.asStateFlow()
    init { viewModelScope.launch { jobs.look() } }
    fun prepare(asks: List<AiAsk>) { mutableAsked.value = true; viewModelScope.launch { jobs.prepare(asks) } }
    fun forget() { viewModelScope.launch { jobs.forget(); mutableAsked.value = false } }
}

/** @param settings opens the page where models are set up. @param key opens the page for the key of a provider */
class AssistantHelp(private val settings: () -> Unit, private val key: (AiPlace) -> Unit) : ModelHelp {
    @Composable override fun About(ask: AiAsk, modifier: Modifier, below: @Composable (AiResult) -> Unit) {
        val model = hiltViewModel<TextModel>(key = remember(ask) { ask.id(AiPlace.PHONE, "") }); LaunchedEffect(ask) { model.open(ask) }
        val ready by model.ready.collectAsStateWithLifecycle(); val now by model.now.collectAsStateWithLifecycle(); val context = LocalContext.current
        when (val n = now) {
            null -> when (val r = ready) {
                is Readiness.Ready -> Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SideButton(tr(ask.task.button), Modifier.fillMaxWidth()) { model.write() }
                    Muted(if (r.seconds != null) tr(R.string.ai_from_seconds, placeLine(r.place, r.model), duration(r.seconds!!)) else tr(R.string.ai_from, placeLine(r.place, r.model)))
                }
                // Somebody chose this place, so something is still missing. Without any choice the app says nothing about models.
                is Readiness.Missing -> if (r.why != AiFailure.NO_MODEL) Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) { Muted(tr(r.why.text, tr(r.place.label))); SideButton(tr(R.string.ai_set_up), onClick = { if (r.why == AiFailure.NO_KEY) key(r.place) else settings() }) }
                Readiness.Off -> Unit
            }
            is AiEvent.Working -> InfoCard(modifier) {
                val part = n.soFar?.let { w -> if (w.part == WrittenPart.POINT) tr(R.string.ai_part_point, w.number, w.of) else tr(w.part.label) } ?: tr(R.string.ai_part_reading)
                StatusLine(UiR.drawable.ic_edit, tr(R.string.ai_working, n.model, part), App.colors.accent, Modifier.semantics { liveRegion = LiveRegionMode.Polite }); LinearProgressIndicator(Modifier.fillMaxWidth())
                n.seconds?.let { Muted(tr(R.string.ai_about, duration(it))) }; SideButton(tr(R.string.ai_stop), onClick = model::stop)
            }
            is AiEvent.Failed -> InfoCard(modifier, border = App.colors.warn) {
                WarningLine(tr(n.why.text, n.place?.let { tr(it.label) } ?: "")); val place = n.place
                Buttons {
                    when (n.why) {
                        AiFailure.KEY_REFUSED, AiFailure.NO_KEY -> if (place != null) MainButton(tr(R.string.ai_change_key)) { key(place) }
                        AiFailure.NO_CREDIT -> if (place != null) MainButton(tr(R.string.ai_open_console)) { context.startActivity(Intent(Intent.ACTION_VIEW, place.console.toUri())) }
                        AiFailure.MODEL_UNKNOWN -> MainButton(tr(R.string.ai_other_model), onClick = settings)
                        AiFailure.NO_MODEL, AiFailure.NO_HOME, AiFailure.NOT_ACCEPTED, AiFailure.NOT_CHECKED, AiFailure.NOT_PRIVATE, AiFailure.LIMIT_REACHED -> MainButton(tr(R.string.ai_set_up), onClick = settings)
                        AiFailure.BUSY, AiFailure.OFFLINE, AiFailure.REFUSED, AiFailure.TOO_LONG, AiFailure.BROKEN, AiFailure.FAILED_CHECKS, AiFailure.NOTHING_EASIER, AiFailure.STOPPED -> SideButton(tr(R.string.ai_again)) { model.write() }
                    }
                    if (n.phoneCan) SideButton(tr(R.string.ai_phone_instead)) { model.write(AiPlace.PHONE) }; SideButton(tr(UiR.string.close), onClick = model::stop)
                }
            }
            is AiEvent.Done -> Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) { Written(ask, n.answer) { model.wrong(n.answer) }; below(n.answer.result) }
        }
    }

    @Composable override fun Prepare(asks: List<AiAsk>) {
        val model = hiltViewModel<PrepareModel>(); val ready by model.ready.collectAsStateWithLifecycle(); val waiting by model.waiting.collectAsStateWithLifecycle(); val asked by model.asked.collectAsStateWithLifecycle()
        val r = ready as? Readiness.Ready ?: return; if (r.place != AiPlace.PHONE || asks.size < 2) return
        if (asked && waiting == 0) return
        InfoCard {
            CardTitle(tr(R.string.ai_prepare_title))
            if (waiting > 0) { StatusLine(UiR.drawable.ic_clock, trCount(R.plurals.ai_waiting, waiting), App.colors.accent); Muted(tr(R.string.ai_prepare_wait)); SideButton(tr(R.string.ai_prepare_stop), onClick = model::forget) }
            else { Muted(tr(R.string.ai_prepare_text, r.model)); SideButton(trCount(R.plurals.ai_prepare, asks.size), Modifier.fillMaxWidth()) { model.prepare(asks) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Buttons(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** The finished text, with the place and the model that wrote it. */
@Composable
private fun Written(ask: AiAsk, a: AiAnswer, onWrong: () -> Unit) = InfoCard {
    CardTitle(tr(ask.task.title))
    when (val r = a.result) {
        is AiResult.Explanation -> {
            r.rule?.let { Words(starred(it), weight = FontWeight.SemiBold) }; r.steps.forEachIndexed { i, s -> Words(starred("${i + 1}. $s")) }
            for ((why, text) in listOf(R.string.ai_why_right to r.right, R.string.ai_why_wrong to r.wrong)) Column { Words(tr(why), weight = FontWeight.SemiBold); Words(starred(text)) }
            r.cause?.let { Muted(tr(R.string.ai_cause, tr(Mistake.of(it).label))) }; r.drill?.let { Muted(starred(tr(R.string.ai_next, it).toString())) }
            if (r.doubtsKey) StatusLine(UiR.drawable.ic_warning, tr(R.string.ai_doubts), App.colors.warn)
        }
        is AiResult.Simple -> Words(starred(r.text))
        is AiResult.FollowUp -> Words(starred(r.question), weight = FontWeight.SemiBold)
        is AiResult.Rating -> {
            val scale = (ask as? AiAsk.RateAnswer)?.let { Prompts.scale(it.answer) } ?: Prompts.WRITTEN
            for ((s, m) in scale.zip(r.marks)) Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Words(if (m.mark == null) tr(R.string.ai_point_none, tr(pointLabel(s.name))) else tr(R.string.ai_point, tr(pointLabel(s.name)), m.mark!!), weight = FontWeight.SemiBold)
                if (m.mark == null) Muted(tr(R.string.ai_no_proof)) else if (m.quote.isNotBlank()) Muted("“${m.quote.trim()}”") else Muted(tr(R.string.ai_nothing_said))
            }
            // A model that only points at sentences gives no advice, so the app has one for the weakest point.
            val tip = r.tip?.let(::starred) ?: scale.zip(r.marks).minByOrNull { (_, m) -> m.mark ?: 1 }?.takeIf { (it.second.mark ?: 1) < 5 }?.let { tr(pointTip(it.first.name)) }; if (tip != null) Column { Words(tr(R.string.ai_better), weight = FontWeight.SemiBold); Words(tip) }
            Muted(tr(R.string.ai_rating_honest))
        }
        is AiResult.Solution -> { r.steps.forEachIndexed { i, s -> Words(starred("${i + 1}. $s")) }; Words(tr(R.string.ai_solution, r.answer), weight = FontWeight.SemiBold) }
        is AiResult.CodeReview -> {
            if (r.mistakes.isEmpty()) Words(tr(R.string.ai_code_fine)) else { Words(tr(R.string.ai_code_mistakes), weight = FontWeight.SemiBold); for (m in r.mistakes) Words(starred("• $m")) }
            Words(tr(R.string.ai_code_speed), weight = FontWeight.SemiBold); Words(starred(r.speed)); Words(tr(R.string.ai_code_better), weight = FontWeight.SemiBold); Words(starred(r.better))
        }
    }
    Muted(tr(R.string.ai_written_by, placeLine(a.place, a.model))); SideButton(tr(R.string.ai_wrong), onClick = onWrong)
}

/** What stands between asterisks is a word of another language, and two of them make a word strong. */
internal fun starred(text: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in STARS.findAll(text)) { append(text.substring(at, m.range.first)); withStyle(if (m.groupValues[1].isNotEmpty()) SpanStyle(fontWeight = FontWeight.SemiBold) else SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groupValues[1] + m.groupValues[2]) }; at = m.range.last + 1 }
    append(text.substring(at))
}
private val STARS = Regex("\\*\\*([^*\\n]+)\\*\\*|(?<![\\p{L}\\p{N}*])\\*([^*\\s](?:[^*\\n]*[^*\\s])?)\\*(?![\\p{L}\\p{N}*])")

@Composable internal fun placeLine(place: AiPlace, model: String): CharSequence = if (place.cloud) model else tr(R.string.ai_place_model, tr(place.label), model)
@Composable internal fun duration(seconds: Int): CharSequence = if (seconds < 90) trCount(R.plurals.ai_seconds, seconds) else trCount(R.plurals.ai_minutes, (seconds + 30) / 60)
