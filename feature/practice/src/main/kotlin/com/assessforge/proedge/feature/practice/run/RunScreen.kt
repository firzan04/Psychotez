package com.assessforge.proedge.feature.practice.run

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.session.Question
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.feature.practice.langOf
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.LocalHoldAge
import com.assessforge.proedge.ui.LocalOpenTab
import com.assessforge.proedge.ui.LocalSpeech
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.PausedPanel
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Response
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isRight
import id.psychotez.pack.Back
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Phase
import id.psychotez.pack.Run
import id.psychotez.pack.RunMode
import id.psychotez.pack.Slot

@Composable
fun RunScreen(onLeave: () -> Unit, onResult: (String) -> Unit, model: RunViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }; val run = state.run
    LaunchedEffect(state.over) { if (state.over) onResult(model.runId) }
    WhileAway(model::left, model::back)
    BackHandler { leaving = true }
    if (leaving && run != null) LeaveDialog(tr(if (run.mode == RunMode.TRAINING || run.pack.clock == ClockKind.NONE) UiR.string.leave_training else UiR.string.leave_simulation), { leaving = false }, { leaving = false; model.left(); onLeave() }) { leaving = false; model.end {} }
    if (run == null || state.over) { Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    KeepAwake(); NoScreenshots(state.question?.imported == true)
    CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards, LocalSpeech provides model.speech, LocalHoldAge provides model::holdAge, LocalOpenTab provides model.openTab) {
        val tabs = state.question?.tab != null
        if (tabs) LaunchedEffect(state.at) { snapshotFlow { model.openTab.intValue }.collect { model.onTab(it) } }
        RunContent(run, state, model, onClose = { leaving = true })
    }
}

@Composable
private fun RunContent(run: Run, state: RunViewModel.State, model: RunViewModel, onClose: () -> Unit) {
    val running = run.phase == Phase.RUNNING || run.phase == Phase.CHECKED; val place = run.part to run.at; val question = state.question.takeIf { state.part == run.part && state.at == run.at }
    var drawing by rememberSaveable { mutableStateOf(false) }; var tool by rememberSaveable { mutableStateOf(Tool.PEN) }; var sums by rememberSaveable { mutableStateOf(false) }; val scroll = remember(place) { ScrollState(0) }
    val focus = remember { FocusRequester() }; LaunchedEffect(place, run.phase) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().background(App.colors.background).focusRequester(focus).focusable().onKeyEvent { e -> running && question != null && e.type == KeyEventType.KeyDown && typed(e.key, run, question, model) { drawing = !drawing } }) {
        val planned = run.parts[run.part].planned
        RunBar(
            if (running) (if (planned != null) "${run.at + 1}/$planned" else "${run.at + 1}") else run.section.title.of(langOf()), onClose, progress = planned?.takeIf { running && it > 0 }?.let { run.at.toFloat() / it }, clock = model::remaining.takeIf { run.phase != Phase.PART && run.remaining(0) != null },
            actions = {
                if (running) {
                    IconAction(if (run.slot.flagged) UiR.drawable.ic_flag_on else UiR.drawable.ic_flag, tr(if (run.slot.flagged) R.string.run_unflag else R.string.run_flag), run.phase == Phase.RUNNING, model::flag)
                    RunMenu(run, model)
                }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding()) {
            when (run.phase) {
                Phase.PART -> PartCard(run)
                Phase.PAUSED -> PausedPanel(Modifier.fillMaxSize(), model::resume)
                Phase.OVERVIEW -> Overview(run, model::goTo)
                Phase.RUNNING, Phase.CHECKED ->
                    if (question != null) { QuestionBody(run, question, scroll, model::onAnswer); if (drawing) Scratchpad(model.drawings[place].orEmpty(), tool, scroll) { model.drawings[place] = it } }
                    else if (state.loaded && state.part == run.part && state.at == run.at) Box(Modifier.padding(16.dp)) { InfoCard { Words(tr(R.string.run_book_gone)) } }
                    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                Phase.FINISHED -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        if (running && sums) CalculatorPanel()
        if (running && drawing) ScratchTools(tool, model.drawings[place].orEmpty().isNotEmpty(), { tool = it }, { model.drawings[place] = model.drawings[place].orEmpty().dropLast(1) }, { model.drawings[place] = emptyList() }) { drawing = false }
        when (run.phase) {
            Phase.PART -> RunButtons { MainButton(tr(if (run.part == 0) R.string.run_start else R.string.run_start_part), Modifier.weight(1f), enabled = !state.busy, onClick = model::begin) }
            Phase.OVERVIEW -> RunButtons { MainButton(tr(if (run.part == run.parts.lastIndex) R.string.run_finish else R.string.run_finish_part), Modifier.weight(1f), enabled = !state.busy, onClick = model::endPart) }
            Phase.RUNNING, Phase.CHECKED -> RunButtons {
                if (run.canGoBack) IconAction(UiR.drawable.ic_back, tr(R.string.run_previous), run.at > 0 && run.phase == Phase.RUNNING) { model.goTo(run.at - 1) }
                val complete = question?.body?.response?.let { r -> (run.slot.answer ?: r.emptyAnswer()).let(r::isComplete) } == true
                when {
                    run.phase == Phase.CHECKED -> MainButton(tr(if (run.isLast && run.part == run.parts.lastIndex) R.string.run_finish else R.string.practice_next), Modifier.weight(1f), enabled = !state.busy, onClick = model::next)
                    question == null && state.loaded -> MainButton(tr(R.string.run_skip), Modifier.weight(1f), onClick = model::skip)
                    run.mode == RunMode.TRAINING && question?.key != null -> MainButton(tr(R.string.practice_check), Modifier.weight(1f), enabled = complete && !state.busy, onClick = model::submit)
                    run.canGoBack -> MainButton(tr(if (run.isLast) R.string.run_overview else R.string.practice_next), Modifier.weight(1f), enabled = !state.busy, onClick = model::forward)
                    else -> MainButton(tr(if (run.isLast && run.part == run.parts.lastIndex) R.string.run_finish else R.string.practice_next), Modifier.weight(1f), enabled = complete && !state.busy, onClick = model::submit)
                }
                if (run.pack.scratchpad) IconAction(UiR.drawable.ic_pen, tr(R.string.run_scratchpad)) { drawing = !drawing }
                if (run.pack.calculator) IconAction(UiR.drawable.ic_calculator, tr(R.string.run_calculator)) { sums = !sums }
            }
            else -> Unit
        }
    }
}

/** A to E or 1 to 6 choose, Enter goes on, F sets the flag and S opens the scratchpad. */
private fun typed(key: Key, run: Run, question: Question, model: RunViewModel, onScratch: () -> Unit): Boolean {
    val choice = question.body.response as? Response.Choice
    val at = when (key) { Key.A, Key.One -> 0; Key.B, Key.Two -> 1; Key.C, Key.Three -> 2; Key.D, Key.Four -> 3; Key.E, Key.Five -> 4; Key.Six -> 5; else -> -1 }
    when {
        key == Key.Enter || key == Key.NumPadEnter -> if (run.phase == Phase.CHECKED) model.next() else if (run.canGoBack) model.forward() else if (model.isComplete()) model.submit()
        run.phase != Phase.RUNNING -> return false
        key == Key.F -> model.flag()
        key == Key.S && run.pack.scratchpad -> onScratch()
        choice != null && at in choice.options.indices -> { val id = choice.options[at].id; val ids = (model.answer as? Answer.Choice)?.ids.orEmpty(); model.onAnswer(Answer.Choice(if (choice.max <= 1) listOf(id) else if (id in ids) ids - id else if (ids.size < choice.max) ids + id else ids)) }
        else -> return false
    }
    return true
}

@Composable
private fun RunMenu(run: Run, model: RunViewModel) { Box {
    var open by remember { mutableStateOf(false) }
    IconAction(UiR.drawable.ic_more, tr(R.string.run_menu)) { open = true }
    DropdownMenu(open, { open = false }) {
        if (run.canGoBack) DropdownMenuItem({ Words(tr(R.string.run_overview)) }, { open = false; model.overview() })
        else if (run.phase == Phase.RUNNING) DropdownMenuItem({ Words(tr(R.string.run_skip)) }, { open = false; model.skip() })
        if (run.mode == RunMode.TRAINING && run.phase == Phase.RUNNING) DropdownMenuItem({ Words(tr(R.string.run_pause)) }, { open = false; model.pause() })
        DropdownMenuItem({ Words(tr(R.string.run_end)) }, { open = false; model.end {} })
    }
} }

@Composable
private fun PartCard(run: Run) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val s = run.section; val lang = langOf()
    if (run.parts.size > 1) Muted(tr(R.string.run_part, run.part + 1, run.parts.size))
    InfoCard {
        CardTitle(s.title.of(lang))
        val n = run.parts[run.part].planned; Words(if (n == null) tr(R.string.run_until_time) else tr(R.string.run_questions, n))
        when (run.pack.clock) {
            ClockKind.ITEM -> s.itemSeconds(1)?.let { Words(if (run.factor == null) tr(UiR.string.no_time_limit) else tr(R.string.run_item_clock, clockText((it * run.factor!!).toLong()))) }
            ClockKind.NONE -> Words(tr(UiR.string.no_time_limit))
            else -> Words(run.remaining(0)?.let { tr(if (run.pack.clock == ClockKind.TOTAL) R.string.run_total_clock else R.string.run_part_clock, clockText(it / 1000)) } ?: tr(UiR.string.no_time_limit))
        }
        if (run.canGoBack) Muted(tr(if (run.pack.back == Back.SECTION) R.string.run_back_part else R.string.run_back_yes)) else if (run.mode == RunMode.SIMULATION) Muted(tr(R.string.run_back_no))
    }
    if (run.part > 0) Muted(tr(R.string.run_part_locked))
}

@Composable
private fun Overview(run: Run, onOpen: (Int) -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    CardTitle(tr(R.string.run_overview)); val empty = run.slots.count(Slot::empty); val flagged = run.slots.count { it.flagged }
    Words(if (empty == 0) tr(R.string.run_all_answered) else tr(R.string.run_empty_left, empty)); if (flagged > 0) Words(tr(R.string.run_flagged, flagged))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        run.slots.forEachIndexed { i, s ->
            val spoken = tr(R.string.run_place, i + 1, tr(if (s.empty) UiR.string.field_empty else R.string.run_answered)).toString() + if (s.flagged) ", " + tr(R.string.run_with_flag) else ""
            Chip((if (s.flagged) "\u2691 " else "") + "${i + 1}", chosen = !s.empty, modifier = Modifier.semantics { contentDescription = spoken }) { onOpen(i) }
        }
    }
    Muted(tr(R.string.run_overview_hint))
}

/** Material on top or on the left, the question and its answers below or on the right. */
@Composable
internal fun QuestionBody(run: Run, q: Question, scroll: ScrollState, onAnswer: (Answer) -> Unit) {
    val answer = run.slot.answer ?: q.body.response.emptyAnswer(); val checked = run.phase == Phase.CHECKED
    val split = q.shared.isNotEmpty() && q.shared.none { it is Block.Speech }; val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenWidthDp >= 600 }
    @Composable fun ask(modifier: Modifier) = Column(modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        QuestionPane(if (split) emptyList() else q.shared, q.body, q.type, answer, mode = if (checked) RenderMode.REVIEW else RenderMode.ANSWER, key = q.key.takeIf { checked }, task = q.task, onAnswer = onAnswer)
        if (checked) Why(q, answer)
    }
    if (!split) ask(Modifier.fillMaxSize())
    else if (wide) Row(Modifier.fillMaxSize()) { Material(q, Modifier.weight(1f).fillMaxHeight()); ask(Modifier.weight(1f).fillMaxHeight()) }
    else BoxWithConstraints(Modifier.fillMaxSize()) {
        val all = maxHeight; var part by rememberSaveable { mutableFloatStateOf(0.45f) }; val material = remember(q.shared) { ScrollState(0) }; val px = with(LocalDensity.current) { all.toPx() }
        Column(Modifier.fillMaxSize()) {
            Material(q, Modifier.heightIn(max = all * part).fillMaxWidth(), material)
            if (material.maxValue > 0 && material.maxValue != Int.MAX_VALUE) {
                val name = tr(R.string.run_handle).toString()
                Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 24.dp).draggable(rememberDraggableState { part = (part + it / px).coerceIn(0.25f, 0.70f) }, Orientation.Vertical).semantics { contentDescription = name }, contentAlignment = Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(App.colors.outline)) }
            }
            ask(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** The text, table or picture. Two fingers make it bigger. */
@Composable
private fun Material(q: Question, modifier: Modifier, scroll: ScrollState = remember(q.shared) { ScrollState(0) }) {
    var zoom by remember(q.shared) { mutableFloatStateOf(1f) }; val fingers = rememberTransformableState { _, by, _, _ -> zoom = (zoom * by).coerceIn(1f, 2.5f) }; val density = LocalDensity.current
    Box(modifier.background(App.colors.surface).transformable(fingers, canPan = { false }).verticalScroll(scroll).padding(16.dp)) { CompositionLocalProvider(LocalDensity provides Density(density.density * (1 + (zoom - 1) / 2), density.fontScale * (1 + (zoom - 1) / 2))) { BlockView(q.shared) } }
}

@Composable
internal fun Why(q: Question, answer: Answer?) {
    val part = q.fraction(answer); val key = q.key
    InfoCard {
        if (part == null || key == null) Muted(tr(R.string.run_no_right)) else {
            val good = isRight(part, key)
            StatusLine(if (good) UiR.drawable.ic_tick else UiR.drawable.ic_close, if (good) tr(R.string.practice_right) else if (part > 0) tr(R.string.practice_partly, (part * 100).toInt()) else tr(R.string.practice_wrong), if (good) App.colors.good else App.colors.bad)
        }
        if (q.why.isNotEmpty()) BlockView(q.why, style = MaterialTheme.typography.bodyLarge) else if (key != null) Words(tr(R.string.practice_no_why))
        q.hint?.let { Words(tr(R.string.practice_hint), weight = FontWeight.SemiBold); Words(it) }
        if (key != null && (q.type == ItemType.RATING || q.type == ItemType.FORCED_CHOICE)) Muted(tr(R.string.run_workplace))
    }
}
