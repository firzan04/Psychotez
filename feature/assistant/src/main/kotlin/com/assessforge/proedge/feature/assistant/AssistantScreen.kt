package com.assessforge.proedge.feature.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.JobKind
import com.assessforge.proedge.core.ai.JobNow
import com.assessforge.proedge.core.ai.PhoneModel
import com.assessforge.proedge.core.ai.RaterFacts
import com.assessforge.proedge.core.ai.Readiness
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.PickDialog
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask

interface AssistantNavigation { fun back(); fun key(place: AiPlace); fun home(); fun models(); fun packs() }

/** Where each kind of text comes from. Everything else in the app works without this page. */
@Composable
fun AssistantScreen(go: AssistantNavigation, model: AssistantModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val job by model.job.collectAsStateWithLifecycle(); var picking by rememberSaveable { mutableStateOf<AiTask?>(null) }; var dropping by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(tr(R.string.ai_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "intro") { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Words(tr(R.string.ai_intro)); Muted(tr(R.string.ai_intro_limits)) } }
            item(key = "tasks") { InfoCard { CardTitle(tr(R.string.ai_tasks)); for (t in AiTask.entries) Task(t, s.choices.place(t), s.ready[t] ?: Readiness.Off) { picking = t } } }
            item(key = "phone") { Phone(s, job, model, go) }
            item(key = "home") { InfoCard {
                CardTitle(tr(R.string.ai_place_home)); if (s.choices.home == null) Muted(tr(R.string.ai_home_about)) else StatusLine(UiR.drawable.ic_check, listOfNotNull(s.choices.home, s.choices.homeModel).joinToString(" · "), App.colors.good); SideButton(tr(if (s.choices.home == null) R.string.ai_home_connect else R.string.ai_change), Modifier.fillMaxWidth(), onClick = go::home)
            } }
            for (p in listOf(AiPlace.CLAUDE, AiPlace.GEMINI)) item(key = p.name) { InfoCard {
                val end = s.keys[p]; CardTitle(tr(p.label)); if (end == null) Muted(tr(R.string.ai_key_about)) else StatusLine(UiR.drawable.ic_check, tr(R.string.ai_key_saved, end), App.colors.good); SideButton(tr(if (end == null) R.string.ai_key_add else R.string.ai_change), Modifier.fillMaxWidth()) { go.key(p) }
            } }
            if (s.keys.isNotEmpty() || s.spent.isNotEmpty()) item(key = "costs") { Costs(s, model::limit) }
            item(key = "kept") { InfoCard { CardTitle(tr(R.string.ai_kept)); Words(trCount(R.plurals.ai_kept_count, s.kept)); Muted(tr(R.string.ai_kept_text)); if (s.kept > 0) SideButton(tr(R.string.ai_kept_delete)) { dropping = true } } }
            item(key = "list") { InfoCard { CardTitle(tr(R.string.ai_list)); Muted(tr(R.string.ai_list_text)); SideButton(tr(R.string.ai_list_open), Modifier.fillMaxWidth(), onClick = go::models) } }
        }
        picking?.let { t -> PickDialog(tr(t.label), t.places.map { it to tr(it.label) } + if (t.onPhone) emptyList() else listOf(null to tr(R.string.ai_nowhere)), s.choices.place(t), { picking = null }) { p -> picking = null; model.place(t, p) } }
    }
    if (dropping) AskDialog(tr(R.string.ai_kept_ask), tr(R.string.ai_kept_ask_text), tr(UiR.string.delete), onDismiss = { dropping = false }, onYes = model::dropTexts)
}

@Composable
private fun Task(t: AiTask, place: AiPlace?, r: Readiness, onOpen: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).defaultMinSize(minHeight = 56.dp).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Words(tr(t.label), weight = FontWeight.SemiBold)
        when (r) {
            is Readiness.Ready -> StatusLine(UiR.drawable.ic_check, placeLine(r.place, r.model), App.colors.good)
            is Readiness.Missing -> if (r.why == AiFailure.NO_MODEL) Muted(tr(R.string.ai_task_waits)) else StatusLine(UiR.drawable.ic_warning, tr(r.why.text, tr(r.place.label)), App.colors.warn)
            Readiness.Off -> Muted(tr(if (place == null) R.string.ai_nowhere_yet else R.string.ai_task_waits))
        }
    }
    Icon(painterResource(UiR.drawable.ic_next), null, Modifier.size(20.dp), tint = App.colors.inkSoft)
}

@Composable
private fun Phone(s: AssistantState, job: JobNow?, model: AssistantModel, go: AssistantNavigation) = InfoCard {
    val lang = langOf(); CardTitle(tr(R.string.ai_phone_title)); if (s.installed.isEmpty()) { Muted(tr(R.string.ai_phone_none)); MainButton(tr(R.string.ai_phone_get), Modifier.fillMaxWidth(), onClick = go::packs); return@InfoCard }
    for (p in s.installed) {
        val id = p.pack.id; val usable = model.usable(p, s.choices); val f = s.choices.phone[id]; val mine = s.chosen == id
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().selectable(mine, enabled = usable && s.installed.size > 1, role = Role.RadioButton) { model.phoneModel(id) }.defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { if (s.installed.size > 1) RadioButton(mine, null, enabled = usable); Words(p.pack.name, Modifier.weight(1f), weight = FontWeight.SemiBold) }
            if (p.pack.bytes < SMALL) Muted(tr(R.string.ai_phone_small))
            if (f != null && f.writePerSecond > 0) Muted(tr(R.string.ai_phone_speed, "%.1f".format(f.writePerSecond), "%.0f".format(f.loadMs / 1000.0)))
            f?.good?.let { g -> if (g == PhoneModel.TRIES) StatusLine(UiR.drawable.ic_check, tr(R.string.ai_try_good), App.colors.good) else StatusLine(UiR.drawable.ic_warning, tr(if (usable) R.string.ai_try_weak else R.string.ai_try_bad), App.colors.warn) } ?: Muted(tr(if (usable) R.string.ai_try_not_yet else R.string.ai_try_first))
            if (job?.id == id) Working(job, model::stop) else SideButton(tr(R.string.ai_try), enabled = job == null) { model.tryOut(id, lang) }
        }
    }
    s.chosen?.let { id -> Rater(s.choices.raters[AiDesk.raterId(AiPlace.PHONE, id)], job?.takeIf { it.kind == JobKind.RATER_CHECK && it.id == AiPlace.PHONE.name }, job == null, tr(R.string.ai_rater_phone), { model.checkRater(AiPlace.PHONE) }, model::stop) }
    SideButton(tr(R.string.ai_phone_more), Modifier.fillMaxWidth(), onClick = go::packs)
}

@Composable
internal fun Working(job: JobNow, onStop: () -> Unit) {
    StatusLine(UiR.drawable.ic_clock, if (job.of > 0) tr(R.string.ai_job_step, (job.done + 1).coerceAtMost(job.of), job.of) else tr(R.string.ai_job_starts), App.colors.accent)
    if (job.of > 0) LinearProgressIndicator({ job.done.toFloat() / job.of }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()); SideButton(tr(R.string.ai_stop), onClick = onStop)
}

/** Ten invented answers in five pairs. A model that cannot tell the weak from the strong one may not rate. */
@Composable
internal fun Rater(f: RaterFacts?, job: JobNow?, free: Boolean, text: CharSequence, onCheck: () -> Unit, onStop: () -> Unit) {
    SectionTitle(tr(R.string.ai_rater_title)); Muted(text)
    if (f != null) StatusLine(if (f.passed) UiR.drawable.ic_check else UiR.drawable.ic_warning, tr(if (f.passed) R.string.ai_rater_passed else R.string.ai_rater_failed, f.sorted, f.of), if (f.passed) App.colors.good else App.colors.warn)
    if (job != null) Working(job, onStop) else SideButton(tr(if (f == null) R.string.ai_rater_start else R.string.ai_rater_again), enabled = free, onClick = onCheck)
}

@Composable
private fun Costs(s: AssistantState, onLimit: (Double) -> Unit) = InfoCard {
    CardTitle(tr(R.string.ai_costs)); val sum = s.spent.sumOf { it.usdEstimate }
    for (u in s.spent) Fact(s.models.find(u.modelId)?.name ?: u.modelId, usd(u.usdEstimate), trCount(R.plurals.ai_requests, u.requests))
    Fact(tr(R.string.ai_costs_sum), usd(sum)); if (sum >= s.choices.monthlyUsd) StatusLine(UiR.drawable.ic_warning, tr(R.string.ai_costs_reached), App.colors.warn)
    Words(tr(R.string.ai_limit), weight = FontWeight.SemiBold); Buttons { for (n in (LIMITS + s.choices.monthlyUsd).distinct().sorted()) Chip("$" + (if (n % 1.0 == 0.0) "%.0f" else "%.2f").format(n), n == s.choices.monthlyUsd) { onLimit(n) } }; Muted(tr(R.string.ai_limit_text))
}
private val LIMITS = listOf(1.0, 2.0, 5.0, 10.0, 25.0)
internal fun usd(v: Double) = if (v > 0 && v < 0.01) "< $0.01" else "$%.2f".format(v)

/** Below this size a model is often wrong. One of 0.5 GB explained too many of our test questions wrongly, and one of 1.3 GB few. */
private const val SMALL = 800_000_000L
