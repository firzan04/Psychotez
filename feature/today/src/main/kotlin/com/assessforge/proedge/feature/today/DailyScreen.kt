package com.assessforge.proedge.feature.today

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.engine.Feedback
import com.assessforge.proedge.core.engine.Today
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.PausedPanel
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ReportDialog
import com.assessforge.proedge.ui.Ring
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunValue
import com.assessforge.proedge.ui.RunsCard
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.insightCards
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.QuestionBody
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.skillLabel
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import id.psychotez.content.model.isComplete
import id.psychotez.engine.AnswerClass
import id.psychotez.engine.Kind
import id.psychotez.pack.BlockPicks
import id.psychotez.pack.Question
import id.psychotez.pack.Runner
import java.text.NumberFormat

@Composable
fun DailyScreen(go: TodayNavigation, model: DailyModel = hiltViewModel()) {
    val s by model.state.collectAsStateWithLifecycle(); val lang = langOf()
    LifecycleResumeEffect(lang) { model.start(lang); onPauseOrDispose { } }
    WhileAway(model::left, model::back); KeepAwake(); NoScreenshots(s.shown?.question?.imported == true || s.work is Work.Example)
    CompositionLocalProvider(LocalFigures provides model.pictures, LocalBoards provides model.boards) {
        Column(Modifier.fillMaxSize().background(App.colors.background)) {
            val number = s.shown?.number ?: s.work?.number; val total = s.shown?.total ?: s.work?.total
            RunBar(if (number != null && total != null) "$number/$total" else tr(R.string.daily_title), go::back, progress = number?.let { (it - 1f) / total!! }, clock = model::remaining.takeIf { s.drill != null || (s.shown?.feedback == null && (s.work as? Work.Ask)?.closesAfterMs != null) }, actions = { if (s.shown != null) Report(model::report) })
            val body = Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding(); val w = s.work
            when {
                !s.loaded -> Box(body, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                s.shown != null -> Ask(s.shown!!, w as? Work.Ask, model, body)
                s.drilled != null -> Drilled(s.drilled!!, s.speeds, model, body)
                s.drill != null -> DrillPart(w as Work.Drill, s.drill!!, model, body)
                w is Work.Example -> Example(w.question, model, body)
                w is Work.Block -> BlockPart(w, s.picks, go, model, body)
                w is Work.Check -> { Cards(body) { CardTitle(tr(UiR.string.check_of, tr(w.domain.label))); Words(tr(R.string.check_offer)); SideButton(tr(R.string.check_not_today), Modifier.fillMaxWidth(), onClick = model::skip) }; RunButtons { MainButton(tr(UiR.string.check_begin), Modifier.weight(1f)) { go.check(w.domain, false, w.slot.id) } } }
                else -> s.today?.let { Finished(it, s.day, go, model, body) }
            }
        }
    }
}

@Composable
private fun Cards(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { InfoCard(content = content) }

@Composable
private fun Report(onReport: () -> Unit) {
    var ask by rememberSaveable { mutableStateOf(false) }
    IconAction(UiR.drawable.ic_flag, tr(UiR.string.report)) { ask = true }
    if (ask) ReportDialog({ ask = false }, onReport)
}

@Composable
private fun Ask(s: DailyModel.Shown, w: Work.Ask?, model: DailyModel, modifier: Modifier) {
    val scroll = remember(s.question.ref) { ScrollState(0) }; val f = s.feedback; val focus = App.access.focus == true // then only the question and its answer are there
    Column(modifier) {
        if (w != null && f == null) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Muted(tr(if (w.second) R.string.ask_second else when (w.slot.kind) { Kind.REVIEW -> R.string.ask_review; Kind.STRETCH -> R.string.ask_stretch; else -> R.string.ask_practice }, skillLabel(w.ref.skill))) }
        if (f != null) After(f)
        Box(Modifier.weight(1f)) { QuestionBody(s.question, s.answer, f != null, scroll, above = { if (s.notes.isNotEmpty() && !focus) InfoCard(border = App.colors.accent) { CardTitle(tr(R.string.own_notes)); for (n in s.notes) Words(n) } }, onAnswer = model::onAnswer) }
        if (f == null && s.aided) s.question.hint?.let { Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { InfoCard { Words(it); Muted(tr(R.string.hint_counts)) } } }
    }
    RunButtons {
        if (f != null) MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), onClick = model::goOn)
        else {
            val complete = s.question.body.response.isComplete(s.answer)
            if (complete) { MainButton(tr(UiR.string.answer_check), Modifier.weight(1f), onClick = model::check); Chip(tr(R.string.guessing), s.guessed, onClick = model::guess) } else SideButton(tr(R.string.unknown), Modifier.weight(1f), onClick = model::unknown)
            if (s.question.hint != null && !s.aided && !focus) IconAction(UiR.drawable.ic_hint, tr(UiR.string.answer_hint), onClick = model::hint)
        }
    }
}

/** What an answer changed, in at most a few short lines. */
@Composable
private fun After(f: Feedback) {
    val focus = App.access.focus == true
    val lines = buildList {
        if (f.newTier && !focus) f.reached?.let { add(Triple(UiR.drawable.ic_tick, tr(R.string.after_tier, tr(it.label)), App.colors.good)) }
        if (f.cls == AnswerClass.RAPID) add(Triple(UiR.drawable.ic_warning, tr(R.string.after_rapid), App.colors.warn))
        if (f.slow) add(Triple(UiR.drawable.ic_clock, tr(R.string.after_slow), App.colors.warn))
        if (f.second && !f.right) add(Triple(UiR.drawable.ic_target, tr(R.string.after_second), App.colors.accent))
        if (!focus && f.after != null && f.before != null && f.after != f.before) add(if (f.after!! > f.before!!) Triple(UiR.drawable.ic_tick, tr(R.string.after_up, tr(f.after!!.label)), App.colors.good) else Triple(UiR.drawable.ic_target, tr(R.string.after_down, tr(f.after!!.label)), App.colors.accent))
    }
    if (lines.isNotEmpty()) Column(Modifier.fillMaxWidth().background(App.colors.surface).padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) { for ((icon, text, color) in lines) StatusLine(icon, text, color) }
}

@Composable
private fun Example(q: Question, model: DailyModel, modifier: Modifier) {
    val scroll = remember(q.ref) { ScrollState(0) }
    Column(modifier) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Words(tr(R.string.example_title, skillLabel(q.ref.skill)), weight = FontWeight.SemiBold); Muted(tr(R.string.example_text)) }
        Box(Modifier.weight(1f)) { com.assessforge.proedge.ui.question.ExampleBody(q, scroll) }
    }
    RunButtons { MainButton(tr(R.string.example_read), Modifier.weight(1f), onClick = model::exampleRead) }
}

@Composable
private fun DrillPart(w: Work.Drill, d: DailyModel.Drill, model: DailyModel, modifier: Modifier) {
    val m = d.made
    when {
        m != null -> Column(modifier) { Column(Modifier.weight(1f).verticalScroll(remember(m) { ScrollState(0) }).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { QuestionPane(m.shared, m.body, m.type, d.answer!!, task = m.task, onAnswer = model::onDrill) } }
        d.begun -> PausedPanel(modifier, model::beginDrill)
        else -> {
            Cards(modifier) { CardTitle(tr(R.string.drill_title, skillLabel(w.slot.ref))); Words(trCount(R.plurals.drill_text, w.seconds)); Muted(tr(R.string.drill_how)) }
            RunButtons { SideButton(tr(R.string.part_skip), onClick = model::skip); MainButton(tr(R.string.part_start), Modifier.weight(1f), onClick = model::beginDrill) }
        }
    }
}

@Composable
private fun Drilled(d: DailyModel.Drill, speeds: List<Pair<Long, Double>>, model: DailyModel, modifier: Modifier) {
    CardList(modifier) {
        item(key = "result") { InfoCard {
            CardTitle(tr(R.string.drill_over)); Words(tr(R.string.drill_result, d.right, d.wrong), weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge); if (d.right + d.wrong == 0) return@InfoCard Muted(tr(R.string.drill_none))
            speeds.lastOrNull()?.let { Words(tr(R.string.drill_speed, speed(it.second))) }; val rest = speeds.dropLast(1); if (rest.isNotEmpty()) Muted(tr(R.string.drill_before, speed(rest.last().second), speed(rest.maxOf { it.second })))
            // Guessing is fast too, so a high share of wrong answers comes first.
            Words(tr(if (d.wrong * 5 > d.right + d.wrong) R.string.drill_accuracy else R.string.drill_faster)); Muted(tr(R.string.drill_note))
        } }
        if (speeds.isNotEmpty()) item(key = "speeds") { RunsCard(speeds.map { RunValue(it.first, it.second, speed(it.second)) }, tr(R.string.drill_rate), title = tr(R.string.drill_chart)) }
    }
    RunButtons { MainButton(tr(UiR.string.answer_next), Modifier.weight(1f), onClick = model::goOn) }
}
@Composable
private fun speed(x: Double): String { val locale = LocalConfiguration.current.locales[0]; return remember(x, locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(x) } }

@Composable
private fun BlockPart(w: Work.Block, picks: List<id.psychotez.pack.Pack>, go: TodayNavigation, model: DailyModel, modifier: Modifier) {
    val lang = langOf(); val (title, text) = when (w.slot.ref) { BlockPicks.SPRINT -> R.string.block_sprint to R.string.block_sprint_text; BlockPicks.MOCK -> R.string.block_mock to R.string.block_mock_text; else -> R.string.block_lab to R.string.block_lab_text }
    val minutes = (w.secondsLeft + 59) / 60; val begun = w.slot.credited > 0
    Cards(modifier) {
        CardTitle(tr(title)); Words(tr(text)); Muted(if (begun) tr(R.string.block_left, minutes) else tr(R.string.block_minutes, minutes))
        for (p in picks.drop(1)) SideButton(p.title.of(lang), Modifier.fillMaxWidth()) { go.pack(p.id, w.slot.id) }
        if (picks.isEmpty()) Muted(tr(R.string.block_none))
    }
    RunButtons { SideButton(tr(if (begun) R.string.block_enough else R.string.part_skip), onClick = model::skip); picks.firstOrNull()?.let { p -> MainButton(p.title.of(lang), Modifier.weight(1f)) { go.pack(p.id, w.slot.id) } } }
}

/** The end of the day's plan: what was reached, and what all its questions together show. */
@Composable
private fun Finished(t: Today, day: DailyModel.Day?, go: TodayNavigation, model: DailyModel, modifier: Modifier) {
    CardList(modifier) {
        item(key = "ring") { Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val spoken = if (t.done) tr(R.string.ring_done) else tr(R.string.ring_share, (t.share * 100).toInt())
            Ring(t.share, t.done, Modifier.clearAndSetSemantics { contentDescription = spoken.toString() }) { if (t.done) Icon(painterResource(UiR.drawable.ic_tick), null, tint = App.colors.good) else Words("${(t.share * 100).toInt()}%", weight = FontWeight.SemiBold) }
            Words(tr(if (t.done) R.string.finished_title else R.string.finished_short), weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge)
            if (t.streak.current > 0 && App.access.focus != true) Words(trCount(R.plurals.streak_line, t.streak.current)); Muted(tr(if (t.done) R.string.day_done else R.string.finished_short_text)); Muted(tr(R.string.minutes_done, t.credit / 60))
            if (t.short) StatusLine(UiR.drawable.ic_warning, tr(R.string.plan_short), App.colors.warn)
        } }
        if (day != null) {
            item(key = "counts") { InfoCard { CardTitle(tr(R.string.finished_questions)); Words(tr(R.string.finished_counts, day.timed.count { it.right == true }, day.timed.count { it.right == false }), weight = FontWeight.SemiBold) } }
            insightCards(day.insight, day.timed, { i -> day.places[i].let { (id, at) -> go.sitting(id, at) } }, go::skill, { skill, none -> model.practise(skill, none) { go.run(Runner.QUESTIONS, it) } })
        }
    }
    RunButtons { SideButton(tr(R.string.plan_more), onClick = model::more); MainButton(tr(R.string.finished_back), Modifier.weight(1f), onClick = go::back) }
}
