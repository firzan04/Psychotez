package com.assessforge.proedge.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.HomeWidget
import com.assessforge.proedge.core.engine.Today
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.DayMark
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.Ring
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.about
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.dotted
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.ContentDatabase
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.DayState
import id.psychotez.engine.ExamAdvice
import id.psychotez.engine.Kind
import id.psychotez.engine.PlanSlot
import id.psychotez.engine.Tier
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where Today leads. The app knows the routes, a feature does not. */
interface TodayNavigation {
    fun back()
    fun daily()
    fun calendar()
    fun training()
    fun exam()
    /** Camera, light, voice and noise before a real test. */
    fun readiness()
    fun position()
    fun results()
    fun skills(domain: AbilityDomain)
    fun history(day: LocalDate)
    /** Starts a Check. [slot] is the part of today's plan that it fills. */
    fun check(domain: AbilityDomain, placement: Boolean, slot: String?)
    fun openCheck(checkId: String)
    fun pack(packId: String, slot: String?)
    fun run(runner: Runner, runId: String)
    /** One question of a sitting that is over. */
    fun sitting(id: String, at: Int)
    /** The page of one kind of question. */
    fun skill(id: String)
    fun library()
}

@HiltViewModel
class TodayModel @Inject constructor(private val engine: EngineStore, private val runs: RunStore, private val exams: Exams, content: ContentDatabase, private val widget: HomeWidget, private val clock: SessionClock) : ViewModel() {
    /** @property leftMs the time that is left, if the clock of this pack keeps running */
    data class Open(val runId: String, val pack: Pack, val leftMs: Long?)
    data class State(val today: Today, val open: Open?, val books: Int, val exam: ExamNow?, val offer: Boolean)

    /** Null until everything is there, so that no card jumps away under the finger. */
    val state = combine(engine.today, runs.openRun, content.library().books(), engine.exams) { today, run, books, _ ->
        State(today, run?.let { r ->
            val pack = PackJson.decodeFromString(Pack.serializer(), r.packJson); val live = if (pack.runner == Runner.QUESTIONS) runs.open(r.runId) else null
            if (pack.runner == Runner.QUESTIONS && live == null) null else Open(r.runId, pack, live?.remaining()?.takeIf { live.state.value.mode == RunMode.SIMULATION })
        }, books.size, exams.now(), offer = today.tiers.values.count { it != null } >= WIDGET_AFTER && !engine.settings.now().widgetOffered && !widget.placed())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The offer was taken. Some launchers say yes and do nothing, so the steps by hand follow in any case. */
    val steps = MutableStateFlow(false)
    fun widget(add: Boolean) = act { engine.settings.widgetOffered(); if (add) widget.pin(); steps.value = add; engine.refresh() }
    fun stepsSeen() { steps.value = false }

    fun refresh() { viewModelScope.launch { engine.opened() }; engine.refresh() }
    fun tier(tier: Tier) = act { engine.chooseTier(tier) }
    fun more(onDone: () -> Unit) = act { engine.doMore(); onDone() }
    fun discard(runId: String) = act { runs.interrupt(runId) }
    fun discardCheck(id: String) = act { engine.endCheck(id) }
    fun acceptCheck(domain: AbilityDomain, onDone: () -> Unit) = act { engine.acceptCheck(domain); onDone() }
    fun checkLater() = act { engine.checkLater() }
    fun placementLater() = act { engine.settings.placementLater(true) }
    fun freezeSeen(day: LocalDate) = act { engine.freezeSeen(day) }
    fun suggestionSeen() = act { engine.suggestionSeen() }
    fun suggestionTaken(tier: Tier) = act { engine.suggestionSeen(); engine.chooseTier(tier); engine.saveRule(engine.rule().copy(tier = tier)) }
    fun resultAsked() = act { exams.now()?.let { engine.resultAsked(it.row) } }
    private fun act(step: suspend () -> Unit) { viewModelScope.launch { step() } }
}

/** @param news something that the app has to say before anything else */
@Composable
fun TodayScreen(go: TodayNavigation, language: @Composable RowScope.() -> Unit, snackbar: SnackbarHostState, news: (@Composable () -> Unit)? = null, model: TodayModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val steps by model.steps.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    ScreenFrame(tr(R.string.today_title), actions = { IconAction(UiR.drawable.ic_settings, tr(R.string.training_title), onClick = go::training); language() }, snackbar = snackbar) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        val t = s.today
        CardList(modifier) {
            news?.let { item(key = "news") { it() } }
            s.open?.let { item(key = "open") { OpenCard(it, go, model) } }
            t.openCheck?.let { c -> item(key = "open-check") { InfoCard(border = App.colors.accent) {
                CardTitle(tr(R.string.open_title)); Words(tr(UiR.string.check_of, tr(c.domain.label))); Muted(tr(R.string.open_check_text))
                MainButton(tr(R.string.open_continue), Modifier.fillMaxWidth()) { go.openCheck(c.checkId) }; SideButton(tr(R.string.open_discard), Modifier.fillMaxWidth()) { model.discardCheck(c.checkId) }
            } } }
            t.frozen?.let { day -> item(key = "freeze") { InfoCard(border = App.colors.accent) { StatusLine(UiR.drawable.ic_snow, tr(R.string.freeze_used, weekday(day), t.streak.current), App.colors.accent); SideButton(tr(UiR.string.got_it)) { model.freezeSeen(day) } } } }
            item(key = "streak") { StreakCard(t, go::calendar) }
            item(key = "plan") { PlanCard(t, go, model) }
            t.suggestion?.let { tier -> item(key = "suggestion") { InfoCard {
                Words(tr(if (tier < t.plan.tier) R.string.suggest_lower else R.string.suggest_higher, tr(tier.label)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.suggest_yes, tr(tier.label))) { model.suggestionTaken(tier) }; SideButton(tr(R.string.suggest_no)) { model.suggestionSeen() } }
            } } }
            s.exam?.let { e -> item(key = "exam") { ExamCard(e, go, model) } }
            if (t.placement.isNotEmpty()) item(key = "placement") { InfoCard {
                CardTitle(tr(R.string.placement_title)); Muted(tr(R.string.placement_text, t.placement.size * PLACEMENT_MINUTES, t.placement.size))
                val next = t.placement.first(); MainButton(tr(R.string.placement_start, tr(next.label)), Modifier.fillMaxWidth()) { go.check(next, true, null) }; SideButton(tr(R.string.placement_later), Modifier.fillMaxWidth()) { model.placementLater() }
            } }
            t.checkOffer?.let { d -> item(key = "check") { InfoCard {
                CardTitle(tr(UiR.string.check_of, tr(d.label))); Muted(tr(R.string.check_offer))
                MainButton(tr(UiR.string.check_begin), Modifier.fillMaxWidth()) { if (t.plan.tier == Tier.LIGHT) go.check(d, false, null) else model.acceptCheck(d, go::daily) }
                SideButton(tr(R.string.check_not_today), Modifier.fillMaxWidth()) { model.checkLater() }
            } } }
            t.best?.let { d -> item(key = "best") { InfoCard { CardTitle(tr(R.string.best_title, tr(d.label))); Muted(tr(R.string.best_text)); SideButton(tr(R.string.best_open), Modifier.fillMaxWidth()) { go.skills(d) } } } }
            if (steps) item(key = "widget-steps") { InfoCard(border = App.colors.accent) {
                CardTitle(tr(R.string.widget_steps_title)); for ((i, step) in listOf(R.string.widget_step_1, R.string.widget_step_2, R.string.widget_step_3).withIndex()) Words("${i + 1}. ${tr(step)}"); SideButton(tr(UiR.string.got_it), onClick = model::stepsSeen)
            } } else if (s.offer) item(key = "widget") { InfoCard {
                CardTitle(tr(R.string.widget_offer_title)); Muted(tr(R.string.widget_offer_text)); MainButton(tr(R.string.widget_offer_add), Modifier.fillMaxWidth()) { model.widget(true) }; SideButton(tr(R.string.widget_offer_no), Modifier.fillMaxWidth()) { model.widget(false) }
            } }
            if (s.books == 0) item(key = "books") { InfoCard { CardTitle(tr(R.string.books_card_title)); Muted(tr(R.string.no_books)); MainButton(tr(R.string.books_add), Modifier.fillMaxWidth(), onClick = go::library) } }
        }
    }
}

private const val PLACEMENT_MINUTES = 5
/** Finished days before the widget is offered, once. */
private const val WIDGET_AFTER = 3

@Composable
private fun OpenCard(run: TodayModel.Open, go: TodayNavigation, model: TodayModel) = InfoCard(border = App.colors.accent) {
    var ask by rememberSaveable { mutableStateOf(false) }
    CardTitle(tr(R.string.open_title)); Words(run.pack.title.of(langOf())); run.leftMs?.let { Muted(tr(R.string.open_left, clockText(it.coerceAtLeast(0) / 1000))) }
    MainButton(tr(R.string.open_continue), Modifier.fillMaxWidth()) { go.run(run.pack.runner, run.runId) }; SideButton(tr(R.string.open_discard), Modifier.fillMaxWidth()) { ask = true }
    if (ask) AskDialog(tr(R.string.open_discard_ask), tr(R.string.open_discard_text), tr(R.string.open_discard), onDismiss = { ask = false }) { model.discard(run.runId) }
}

@Composable
internal fun weekday(day: LocalDate): String = day.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, LocalConfiguration.current.locales[0])

@Composable
private fun StreakCard(t: Today, onOpen: () -> Unit) = InfoCard(onClick = onOpen) {
    val locale = LocalConfiguration.current.locales[0]; val reached = remember(t) { t.plan.day.let { today -> (6 downTo 0).map { today.minusDays(it.toLong()) } } }
    if (t.streak.current > 0) Words(trCount(R.plurals.streak_line, t.streak.current), weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge) else Words(tr(R.string.streak_zero), weight = FontWeight.Medium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (day in reached) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val name = weekday(day); Muted(day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale), Modifier.clearAndSetSemantics { contentDescription = name }); DayMark(t.streak.days[day] ?: DayState.PENDING.takeIf { day == t.plan.day }, t.tiers[day], dot = true)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(painterResource(UiR.drawable.ic_snow), null, tint = App.colors.inkSoft); Muted(tr(R.string.freezes, halves(t.streak.freezeHalves))) }
}
/** Freezes are earned in halves. */
internal fun halves(n: Int): String = if (n % 2 == 0) "${n / 2}" else if (n == 1) "½" else "${n / 2}½"

@Composable
private fun PlanCard(t: Today, go: TodayNavigation, model: TodayModel) = InfoCard {
    CardTitle(tr(if (t.rest) R.string.plan_rest else R.string.plan_title))
    if (t.rest && t.credit == 0) Muted(tr(R.string.plan_rest_text))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (tier in Tier.entries) Chip(tr(tier.label), tier == t.plan.tier) { if (tier != t.plan.tier) model.tier(tier) } }
    Muted(tr(t.plan.tier.about))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        val spoken = if (t.done) tr(R.string.ring_done) else tr(R.string.ring_share, (t.share * 100).toInt())
        Ring(t.share, t.done, Modifier.clearAndSetSemantics { contentDescription = spoken.toString() }) { if (t.done) Icon(painterResource(UiR.drawable.ic_tick), null, tint = App.colors.good) else Words("${(t.share * 100).toInt()}%", weight = FontWeight.SemiBold) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (t.done) Words(tr(R.string.done), weight = FontWeight.SemiBold, color = App.colors.good)
            val open = t.plan.open; if (open.isNotEmpty()) Words(parts(open)) else if (!t.done && t.plan.slots.isNotEmpty()) Muted(tr(R.string.plan_over))
            Muted(tr(R.string.minutes_done, t.credit / 60))
        }
    }
    if (t.done) Muted(tr(R.string.day_done)); if (t.short) StatusLine(UiR.drawable.ic_warning, tr(R.string.plan_short), App.colors.warn)
    t.endsAt?.let { Muted(tr(R.string.day_ends, it.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))) }
    when {
        t.plan.slots.isEmpty() -> MainButton(tr(R.string.books_add), Modifier.fillMaxWidth(), onClick = go::library)
        t.plan.open.isNotEmpty() -> MainButton(tr(if (t.credit > 0) R.string.open_continue else R.string.plan_start), Modifier.fillMaxWidth(), onClick = go::daily)
        else -> MainButton(tr(R.string.plan_more), Modifier.fillMaxWidth()) { model.more(go::daily) }
    }
}

/** Such as "4 reviews · 14 questions · 2 drills". */
@Composable
internal fun parts(slots: List<PlanSlot>): String {
    val n = slots.groupingBy { it.kind }.eachCount(); val questions = (n[Kind.PRACTICE] ?: 0) + (n[Kind.STRETCH] ?: 0)
    return listOf(R.plurals.part_checks to (n[Kind.CHECK] ?: 0), R.plurals.part_reviews to (n[Kind.REVIEW] ?: 0), R.plurals.part_examples to (n[Kind.EXAMPLE] ?: 0), R.plurals.part_questions to questions, R.plurals.part_drills to (n[Kind.SPEED] ?: 0), R.plurals.part_blocks to (n[Kind.BLOCK] ?: 0))
        .filter { it.second > 0 }.map { (id, count) -> trCount(id, count) }.dotted()
}

@Composable
private fun ExamCard(e: ExamNow, go: TodayNavigation, model: TodayModel) = InfoCard(onClick = go::exam) {
    CardTitle(e.row.title); val lang = langOf()
    if (e.advice !is ExamAdvice.Window && e.advice != ExamAdvice.AskResult) Words(if (e.days > 0) trCount(R.plurals.exam_days, e.days) else tr(R.string.exam_soon), weight = FontWeight.SemiBold)
    @Composable fun part(name: Int, p: ExamNow.Part) { Words(tr(name, p.pack.title.of(lang))); SideButton(tr(R.string.exam_start_part), Modifier.fillMaxWidth()) { go.pack(p.pack.id, null) } }
    when (val a = e.advice) {
        is ExamAdvice.Weekly -> part(R.string.exam_weekly, e.part(a.part)); is ExamAdvice.Daily -> part(R.string.exam_daily, e.part(a.part))
        is ExamAdvice.AllParts -> { Words(tr(if (a.oneSitting) R.string.exam_all_one else R.string.exam_all)); for (p in e.parts) SideButton(p.pack.title.of(lang), Modifier.fillMaxWidth()) { go.pack(p.pack.id, null) } }
        is ExamAdvice.Repair -> { Words(tr(R.string.exam_repair)); for (p in a.weakest) { val x = e.part(p); SideButton(x.pack.title.of(lang), Modifier.fillMaxWidth()) { go.pack(x.pack.id, null) } } }
        ExamAdvice.Short -> { Words(tr(R.string.exam_short)); SideButton(tr(R.string.exam_readiness), Modifier.fillMaxWidth(), onClick = go::readiness) }
        is ExamAdvice.Window -> { Words(tr(R.string.exam_window)); LatestStart(e.row, a.latestStart) }
        ExamAdvice.AskResult -> { Words(tr(R.string.exam_ask)); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr(R.string.exam_enter)) { model.resultAsked(); go.results() }; SideButton(tr(R.string.exam_no_result)) { model.resultAsked() } } }
        null -> Muted(tr(R.string.exam_no_parts))
    }
}
