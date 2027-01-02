package com.assessforge.proedge.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.PickDialog
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clusterName
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.ExamPlans
import id.psychotez.engine.Positions
import id.psychotez.pack.Pack
import id.psychotez.pack.PackGroup
import id.psychotez.pack.PackJson
import id.psychotez.progress.ExamPartRow
import id.psychotez.progress.ExamPlanRow
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@HiltViewModel
class ExamModel @Inject constructor(private val saved: SavedStateHandle, private val engine: EngineStore, private val exams: Exams, private val runs: RunStore, private val content: PracticeContent, private val clock: SessionClock) : ViewModel() {
    @Serializable data class Part(val pack: String, val minutes: Int)
    /** What stands in the form. Dates are those of the test's own [zone]. */
    @Serializable data class Draft(val id: String, val title: String, val opens: String, val closes: String, val zone: String, val oneSitting: Boolean, val cluster: String?, val parts: List<Part>, val isNew: Boolean) {
        val opensAt: Instant get() = LocalDateTime.parse(opens).atZone(ZoneId.of(zone)).toInstant(); val closesAt: Instant get() = LocalDateTime.parse(closes).atZone(ZoneId.of(zone)).toInstant()
        val fits get() = opensAt < closesAt
    }
    data class State(val draft: Draft, val packs: Map<String, Pack>)

    private val mutableState = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = mutableState.asStateFlow()

    init { viewModelScope.launch {
        val packs = (content.packs + runs.ownPacks.first()).associateBy { it.id }; val kept = saved.get<String>("draft")?.let { PackJson.decodeFromString(Draft.serializer(), it) }
        mutableState.value = State(kept ?: old() ?: fresh(), packs)
    } }
    private suspend fun old(): Draft? = exams.now()?.takeIf { it.row.closesAt > clock.wall() }?.row?.let { r ->
        val zone = ZoneId.of(r.zone); fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().toString()
        Draft(r.planId, r.title, at(r.opensAt), at(r.closesAt), r.zone, r.oneSitting, r.clusterCode, engine.examParts(r.planId).map { Part(it.packId, it.minutes) }, false)
    }
    private suspend fun fresh(): Draft { val day = Instant.ofEpochMilli(clock.wall()).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(7); return Draft(UUID.randomUUID().toString(), "", day.atTime(8, 0).toString(), day.atTime(17, 0).toString(), ZoneId.systemDefault().id, true, engine.standing().target?.cluster, emptyList(), true) }

    fun change(draft: Draft) { saved["draft"] = PackJson.encodeToString(Draft.serializer(), draft); mutableState.update { it?.copy(draft = draft) } }
    /** Opening later than it closes makes no sense, so the other end moves along. */
    fun opens(at: LocalDateTime) { val d = state.value?.draft ?: return; val length = java.time.Duration.between(LocalDateTime.parse(d.opens), LocalDateTime.parse(d.closes)); change(d.copy(opens = at.toString(), closes = (if (at < LocalDateTime.parse(d.closes)) LocalDateTime.parse(d.closes) else at.plus(length)).toString())) }
    fun add(pack: Pack) { val d = state.value?.draft ?: return; change(d.copy(parts = d.parts + Part(pack.id, minutes(pack)))) }
    fun minutes(pack: Pack): Int = ((pack.totalSeconds ?: pack.sizes.lastOrNull()?.seconds ?: 900) + 59) / 60
    fun save(onDone: () -> Unit) { val d = state.value?.draft ?: return; viewModelScope.launch {
        engine.saveExam(ExamPlanRow(d.id, d.title.trim(), d.opensAt.toEpochMilli(), d.closesAt.toEpochMilli(), d.zone, d.oneSitting, d.cluster, false, 0), d.parts.mapIndexed { i, p -> ExamPartRow(d.id, i, p.pack, null, p.minutes) }); onDone()
    } }
    fun delete(onDone: () -> Unit) { val d = state.value?.draft ?: return; viewModelScope.launch { engine.dropExam(d.id); onDone() } }
}

/** The plan for one real test. It is empty at first, and it never leaves the phone by itself. */
@Composable
fun ExamScreen(go: TodayNavigation, model: ExamModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val lang = langOf(); var ask by rememberSaveable { mutableStateOf<String?>(null) }
    val title = tr(R.string.exam_default_title).toString()
    ScreenFrame(tr(R.string.exam_title), go::back, actions = { if (loaded?.draft?.isNew == false) IconAction(UiR.drawable.ic_clear, tr(R.string.exam_delete)) { ask = "delete" } }, bottom = {
        loaded?.let { s -> RunButtons { MainButton(tr(R.string.exam_save), Modifier.weight(1f), enabled = s.draft.fits) { if (s.draft.title.isBlank()) model.change(s.draft.copy(title = title)); model.save(go::back) } } }
    }) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val d = s.draft
        val opens = LocalDateTime.parse(d.opens); val closes = LocalDateTime.parse(d.closes)
        CardList(modifier) {
            item(key = "name") { InfoCard { OutlinedTextField(d.title, { model.change(d.copy(title = it.take(60))) }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.exam_name)) }, placeholder = { Words(title) }, singleLine = true); Muted(tr(R.string.exam_private)) } }
            item(key = "when") { InfoCard {
                CardTitle(tr(R.string.exam_opens)); Moment(opens, { ask = "opens-day" }) { ask = "opens-time" }
                CardTitle(tr(R.string.exam_closes)); Moment(closes, { ask = "closes-day" }) { ask = "closes-time" }
                if (!d.fits) StatusLine(UiR.drawable.ic_warning, tr(R.string.exam_order), App.colors.warn)
                SideButton(tr(R.string.exam_zone, d.zone), Modifier.fillMaxWidth()) { ask = "zone" }
            } }
            item(key = "parts") { InfoCard {
                CardTitle(tr(R.string.exam_parts)); Muted(tr(R.string.exam_parts_text))
                d.parts.forEachIndexed { i, p -> PartRow(s.packs[p.pack]?.title?.of(lang) ?: p.pack, p.minutes, i, d.parts.size, { by -> model.change(d.copy(parts = d.parts.toMutableList().also { it[i] = p.copy(minutes = (p.minutes + by).coerceIn(1, 240)) })) }, { by -> model.change(d.copy(parts = d.parts.toMutableList().also { it.add(i + by, it.removeAt(i)) })) }) { model.change(d.copy(parts = d.parts.filterIndexed { n, _ -> n != i })) } }
                SideButton(tr(R.string.exam_add_part), Modifier.fillMaxWidth(), enabled = d.parts.size < MOST_PARTS) { ask = "part" }
                SwitchRow(tr(R.string.exam_one_sitting), d.oneSitting) { model.change(d.copy(oneSitting = it)) }
            } }
            item(key = "goal") { InfoCard { CardTitle(tr(R.string.goal_title)); Muted(tr(R.string.goal_text)); SideButton(d.cluster?.let { clusterName(it) } ?: tr(R.string.goal_none), Modifier.fillMaxWidth()) { ask = "goal" } } }
            if (d.parts.isNotEmpty() && d.fits) item(key = "latest") { InfoCard(border = App.colors.accent) { LatestStart(ExamPlanRow(d.id, d.title, 0, 0, d.zone, d.oneSitting, null, false, 0), ExamPlans.latestStart(d.closesAt, d.parts.map { it.minutes })) } }
        }
        val close = { ask = null }
        when (ask) {
            "opens-day" -> PickDate(opens.toLocalDate(), close) { model.opens(LocalDateTime.of(it, opens.toLocalTime())); ask = null }
            "opens-time" -> PickTime(opens.hour * 60 + opens.minute, close) { model.opens(LocalDateTime.of(opens.toLocalDate(), LocalTime.of(it / 60, it % 60))); ask = null }
            "closes-day" -> PickDate(closes.toLocalDate(), close) { model.change(d.copy(closes = LocalDateTime.of(it, closes.toLocalTime()).toString())); ask = null }
            "closes-time" -> PickTime(closes.hour * 60 + closes.minute, close) { model.change(d.copy(closes = LocalDateTime.of(closes.toLocalDate(), LocalTime.of(it / 60, it % 60)).toString())); ask = null }
            "zone" -> PickDialog(tr(R.string.exam_zone_title), zones(d.zone).map { it to it.replace('_', ' ') }, d.zone, close) { z -> model.change(d.copy(zone = z!!)); ask = null }
            "goal" -> GoalDialog(d.cluster, close) { model.change(d.copy(cluster = it)); ask = null }
            "part" -> PickDialog(tr(R.string.exam_add_part), s.packs.values.filter { it.group != PackGroup.SHORT || it.sizes.isNotEmpty() || it.totalSeconds != null }.sortedBy { it.group.ordinal }.map { it to "${it.title.of(lang)} (${tr(R.string.minutes_short, model.minutes(it))})" }, null, close) { p -> p?.let(model::add); ask = null }
            "delete" -> AskDialog(tr(R.string.exam_delete_ask), tr(R.string.exam_delete_text), tr(R.string.exam_delete), onDismiss = close) { ask = null; model.delete(go::back) }
        }
    }
}

private const val MOST_PARTS = 12

/** The zone of the phone first, then the three of Indonesia, then the rest of the world. */
private fun zones(chosen: String): List<String> = (listOf(chosen, ZoneId.systemDefault().id, "Asia/Jakarta", "Asia/Makassar", "Asia/Jayapura") + ZoneId.getAvailableZoneIds().filter { '/' in it && it.substringBefore('/') in setOf("Africa", "America", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific") }.sorted()).distinct()

@Composable
internal fun GoalDialog(chosen: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) = PickDialog(tr(R.string.goal_title), listOf(null to tr(R.string.goal_none)) + Positions.clusters.map { it.code to clusterName(it.code) }.sortedBy { it.second.toString() }, chosen, onDismiss, onPick)

/** A day and a time. With large letters they stand below each other. */
@Composable
private fun Moment(at: LocalDateTime, onDay: () -> Unit, onTime: () -> Unit) {
    val day = dateText(at.toLocalDate()); val time = timeText(at.hour * 60 + at.minute)
    if (LocalDensity.current.fontScale > 1.3f) { SideButton(day, Modifier.fillMaxWidth(), onClick = onDay); SideButton(time, Modifier.fillMaxWidth(), onClick = onTime) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(day, Modifier.weight(2f), onClick = onDay); SideButton(time, Modifier.weight(1f), onClick = onTime) }
}

@Composable
private fun PartRow(name: String, minutes: Int, at: Int, of: Int, onMinutes: (Int) -> Unit, onMove: (Int) -> Unit, onRemove: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Words("${at + 1}. $name", weight = FontWeight.Medium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconAction(UiR.drawable.ic_dash, tr(R.string.part_less, name), minutes > 1) { onMinutes(-5.coerceAtMost(minutes - 1)) }; Words(tr(R.string.minutes_short, minutes), style = MaterialTheme.typography.bodyLarge); IconAction(UiR.drawable.ic_add, tr(R.string.part_more, name)) { onMinutes(5) }
        Box(Modifier.weight(1f)); IconAction(UiR.drawable.ic_up, tr(R.string.part_up, name), at > 0) { onMove(-1) }; IconAction(UiR.drawable.ic_down, tr(R.string.part_down, name), at < of - 1) { onMove(1) }; IconAction(UiR.drawable.ic_clear, tr(R.string.part_remove, name), onClick = onRemove)
    }
}
