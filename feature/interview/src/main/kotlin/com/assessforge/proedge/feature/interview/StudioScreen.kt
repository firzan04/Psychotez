package com.assessforge.proedge.feature.interview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.media.CameraUse
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import id.psychotez.interview.StudioPart
import id.psychotez.interview.TakeEnd
import id.psychotez.progress.EndState

/** One question after the other in front of the camera. */
@Composable
fun StudioScreen(go: InterviewNavigation, model: StudioModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }
    val s = loaded ?: return Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    LaunchedEffect(s.over) { if (s.over) { if (s.run.kept.isNotEmpty() || s.studio.at > 0 || s.studio.end?.kept == true) go.run(s.run.row.runId, finished = true) else go.back() } }
    val part = s.studio.part; val close = { if (part == StudioPart.INTRO && s.run.kept.isEmpty()) model.end(EndState.INTERRUPTED) else leaving = true }
    BackHandler(onBack = close); WhileAway(model::left, model::back); val focused = LocalWindowInfo.current.isWindowFocused; LaunchedEffect(focused) { model.focus(focused) }
    val haptics = LocalHapticFeedback.current; LaunchedEffect(s.signal) { if (s.signal > 0) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    Scaffold(
        containerColor = App.colors.background,
        topBar = { RunBar(tr(R.string.iv_question_of, s.studio.at + 1, s.studio.count), close, (s.studio.at + if (part == StudioPart.TAKE_DONE || part == StudioPart.DONE) 1 else 0).toFloat() / s.studio.count, clock = if (part == StudioPart.PREPARE || part == StudioPart.RECORDING) model::remaining else null) },
    ) { padding ->
        Allowed(camera = true, microphone = true, Modifier.fillMaxSize().padding(padding)) {
            KeepAwake(); HeldStill(); NoScreenshots(s.prompt?.id?.let { !it.startsWith("int-own") && !it.startsWith("story-") } == true); OpenCamera(model.camera, CameraUse.RECORD, s.hot)
            Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if (maxWidth > maxHeight * 1.1f) Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { Above(s, model) }; Picture(s, model, Modifier.weight(1f).fillMaxHeight()) }
                    else { val most = maxHeight * 0.55f; Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Column(Modifier.heightIn(max = most).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { Above(s, model) }; Picture(s, model, Modifier.weight(1f).fillMaxWidth()) } }
                }
                RunButtons { Buttons(s, model) }
            }
        }
    }
    if (leaving) LeaveDialog(tr(R.string.iv_leave_text), { leaving = false }, { leaving = false; model.finish(); go.back() }, tr(R.string.iv_leave_title)) { leaving = false; model.end(EndState.INTERRUPTED) }
}

/** The rules, the question with the notes, or how the take went. */
@Composable
private fun Above(s: StudioState, model: StudioModel) {
    val f = s.run.format; val st = s.studio
    if (st.part == StudioPart.INTRO) {
        Words(f.label(), style = MaterialTheme.typography.titleLarge)
        Words(if (f.prepareSeconds > 0) trCount(R.plurals.iv_intro_times, st.count - st.at, st.count - st.at, f.prepareSeconds, clock(f.answerSeconds * 1000L)) else trCount(R.plurals.iv_intro_free, st.count - st.at, st.count - st.at, clock(f.answerSeconds * 1000L))); Words(f.repeats())
        Muted(tr(if (f.strict) R.string.iv_intro_strict else R.string.iv_intro_notes)); Muted(tr(R.string.iv_intro_leave)); return
    }
    Words(s.prompt?.prompt?.of(s.run.lang) ?: tr(R.string.iv_prompt_gone), weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
    when (st.part) {
        StudioPart.PREPARE -> {
            s.missing?.let { WarningLine(tr(R.string.iv_space_missing, fileSize(it))) }; if (s.hot) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_hot), App.colors.warn)
            OutlinedTextField(s.notes, model::note, Modifier.fillMaxWidth(), label = { Words(tr(R.string.iv_notes)) }, maxLines = 4); if (f.strict) Muted(tr(R.string.iv_notes_hide))
        }
        StudioPart.RECORDING -> if (!f.strict && s.notes.isNotBlank()) Muted(s.notes)
        StudioPart.TAKE_DONE -> {
            val end = st.end ?: return; val good = end == TakeEnd.GOOD
            StatusLine(if (good) UiR.drawable.ic_check else UiR.drawable.ic_warning, tr(end.label), if (good) App.colors.good else App.colors.warn, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (end.kept) Muted(tr(R.string.iv_length, clock(s.recordedMs))); s.missing?.let { WarningLine(tr(R.string.iv_space_missing, fileSize(it))) }
            if (end.free) Muted(tr(R.string.iv_take_free)) else st.left?.let { if (it > 0) Muted(tr(R.string.iv_take_left, it)) }
        }
        else -> Unit
    }
}

@Composable
private fun Picture(s: StudioState, model: StudioModel, modifier: Modifier) = Mirror(model.camera, modifier, guide = s.studio.part != StudioPart.RECORDING) {
    if (s.studio.part == StudioPart.RECORDING) Box(Modifier.fillMaxSize().padding(10.dp)) {
        Row(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(Color(0xFFFF5449), CircleShape)); Words("REC", color = Color.White, weight = FontWeight.Bold)
        }
        val rest = (s.run.format.answerSeconds * 1000L - s.recordedMs + 999) / 1000
        if (rest <= 10) Words(tr(R.string.iv_seconds_left, rest), Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White, weight = FontWeight.Bold)
    }
    if (s.studio.part == StudioPart.CHECKING) Column(Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { CircularProgressIndicator(); Words(tr(R.string.iv_checking), color = Color.White) }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Buttons(s: StudioState, model: StudioModel) {
    val picture by model.camera.picture.collectAsStateWithLifecycle(); val st = s.studio; val wide = Modifier.weight(1f)
    when (st.part) {
        StudioPart.INTRO -> MainButton(tr(if (st.at > 0) R.string.iv_go_on else R.string.iv_start), wide, enabled = picture.ready, onClick = model::start)
        StudioPart.PREPARE -> if (s.missing != null) SideButton(tr(R.string.iv_space_again), wide, onClick = model::checkSpace) else MainButton(tr(R.string.iv_record_now), wide, enabled = picture.ready && s.prompt != null, onClick = model::record)
        StudioPart.RECORDING -> MainButton(tr(R.string.iv_finish), wide, enabled = s.recordedMs >= 1_000, onClick = model::finish)
        StudioPart.TAKE_DONE -> { if (st.mayRepeat) SideButton(tr(R.string.iv_again), wide, onClick = model::again); MainButton(tr(if (st.last) R.string.iv_to_result else R.string.iv_next), wide, onClick = model::next) }
        else -> MainButton(tr(R.string.iv_wait), wide, enabled = false) {}
    }
}
