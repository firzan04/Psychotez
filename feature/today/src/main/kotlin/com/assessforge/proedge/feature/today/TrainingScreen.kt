package com.assessforge.proedge.feature.today

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.SystemPages
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.about
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.Tier
import id.psychotez.engine.TrainingRule
import java.time.DayOfWeek
import java.time.format.TextStyle
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The rules of training and the reminder. The first steps use it too. */
@HiltViewModel
class TrainingModel @Inject constructor(private val engine: EngineStore, private val reminders: Reminders) : ViewModel() {
    private val mutableRule = MutableStateFlow<TrainingRule?>(null)
    val rule: StateFlow<TrainingRule?> = mutableRule.asStateFlow()
    data class Reminder(val minutes: Int?)
    val reminder = engine.settings.values.map { Reminder(it.reminder) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    init { viewModelScope.launch { mutableRule.value = engine.rule() } }

    fun change(rule: TrainingRule) { mutableRule.value = rule; viewModelScope.launch { engine.saveRule(rule) } }
    /** At most two days off a week. The third push does nothing. */
    fun rest(day: Int) { val r = rule.value ?: return; change(r.copy(rest = if (day in r.rest) r.rest - day else if (r.rest.size < MOST_REST) r.rest + day else r.rest)) }
    fun remind(minutes: Int?) { viewModelScope.launch { engine.settings.reminder(minutes); reminders.plan(fresh = true) } }
    fun canShow() = reminders.canShow()
    companion object { const val MOST_REST = 2 }
}

@Composable
fun TrainingScreen(go: TodayNavigation, model: TrainingModel = hiltViewModel()) {
    val loaded by model.rule.collectAsStateWithLifecycle()
    ScreenFrame(tr(R.string.training_title), go::back) { modifier ->
        val r = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "note") { Muted(tr(R.string.training_from_tomorrow)) }
            item(key = "tier") { InfoCard { TierPart(r, model) } }
            item(key = "rest") { InfoCard { RestPart(r, model) } }
            item(key = "reminder") { InfoCard { ReminderPart(model) } }
            item(key = "mix") { InfoCard {
                CardTitle(tr(R.string.mix_title)); Share(R.string.mix_review, r.review, 0.05f..0.5f) { model.change(r.copy(review = it)) }; Share(R.string.mix_stretch, r.stretch, 0f..0.2f) { model.change(r.copy(stretch = it)) }
                Muted(tr(R.string.mix_rest)); SwitchRow(tr(R.string.mix_blocks), r.blocks, text = tr(R.string.mix_blocks_text)) { model.change(r.copy(blocks = it)) }
            } }
            item(key = "streak") { InfoCard {
                CardTitle(tr(R.string.keep_title)); Words(tr(R.string.keep_min))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (t in Tier.entries) Chip(tr(t.label), t == r.minTier) { model.change(r.copy(minTier = t)) } }
                SwitchRow(tr(R.string.keep_freeze), r.autoFreeze, text = tr(R.string.keep_freeze_text)) { model.change(r.copy(autoFreeze = it)) }
            } }
        }
    }
}

@Composable
internal fun TierPart(r: TrainingRule, model: TrainingModel) {
    CardTitle(tr(R.string.tier_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (t in Tier.entries) Chip(tr(t.label), t == r.tier) { model.change(r.copy(tier = t)) } }
    Muted(tr(r.tier.about)); Muted(tr(R.string.tier_any_day))
}

@Composable
internal fun RestPart(r: TrainingRule, model: TrainingModel) {
    val locale = LocalConfiguration.current.locales[0]; CardTitle(tr(R.string.rest_title)); Muted(tr(R.string.rest_text))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (d in DayOfWeek.entries) { val on = d.value in r.rest; Chip(d.getDisplayName(TextStyle.SHORT_STANDALONE, locale), on, open = on || r.rest.size < TrainingModel.MOST_REST) { model.rest(d.value) } }
    }
}

/** Switching the reminder on is the moment to ask for the permission. */
@Composable
internal fun ReminderPart(model: TrainingModel) {
    val state by model.reminder.collectAsStateWithLifecycle(); val minutes = state?.minutes; val context = LocalContext.current; var can by remember { mutableStateOf(true) }; var pick by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { can = model.canShow(); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { can = model.canShow() }
    CardTitle(tr(R.string.reminder_title))
    SwitchRow(tr(R.string.reminder_switch), minutes != null, text = minutes?.let { tr(R.string.reminder_around, timeText(it)) } ?: tr(R.string.reminder_off)) { on -> model.remind(if (on) Reminders.USUAL else null); if (on && Build.VERSION.SDK_INT >= 33 && !model.canShow()) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    if (minutes != null) {
        SideButton(tr(R.string.reminder_change), Modifier.fillMaxWidth()) { pick = true }; Muted(tr(R.string.reminder_rules))
        if (!can) { WarningLine(tr(R.string.reminder_blocked)); SideButton(tr(R.string.reminder_allow), Modifier.fillMaxWidth()) { SystemPages.notifications(context) } }
        if (pick) PickTime(minutes, { pick = false }) { pick = false; model.remind(it) }
    }
}

/** A share of the day in steps of five percent. */
@Composable
private fun Share(name: Int, value: Double, range: ClosedFloatingPointRange<Float>, onChange: (Double) -> Unit) = Column {
    var at by remember(value) { mutableFloatStateOf(value.toFloat()) }; val percent = (at * 20).roundToInt() * 5; val label = tr(name).toString()
    Words(tr(R.string.mix_line, label, percent), weight = FontWeight.Medium)
    Slider(at, { at = it }, Modifier.semantics { contentDescription = label; stateDescription = "$percent%" }, valueRange = range, steps = ((range.endInclusive - range.start) * 20).roundToInt() - 1, onValueChangeFinished = { onChange((at * 20).roundToInt() / 20.0) })
}
