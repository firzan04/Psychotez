package com.assessforge.proedge.feature.etray

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.DragLayer
import com.assessforge.proedge.ui.Dragging
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.PausedPanel
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.TextAtMost
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.draggedTo
import com.assessforge.proedge.ui.dropPlace
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.content.model.Lang
import id.psychotez.etray.Inbox
import id.psychotez.etray.Lane
import id.psychotez.etray.Mail
import id.psychotez.etray.Scenario

internal val Lane.label get() = when (this) { Lane.HARM -> R.string.mail_lane_harm; Lane.LEGAL_TODAY -> R.string.mail_lane_legal; Lane.UNBLOCKS -> R.string.mail_lane_unblocks; Lane.OTHER -> R.string.mail_lane_other }
internal val Lane.rule get() = when (this) { Lane.HARM -> R.string.mail_rule_harm; Lane.LEGAL_TODAY -> R.string.mail_rule_legal; Lane.UNBLOCKS -> R.string.mail_rule_unblocks; Lane.OTHER -> R.string.mail_rule_other }
/** 10:00 and four minutes: 10:04, written the way of the language. */
internal fun Scenario.clock(ms: Long, lang: Lang): String { val (h, m) = startsAt.split(':').map(String::toInt); val all = h * 60 + m + (ms / 60_000).toInt(); return "%02d%s%02d".format(all / 60 % 24, if (lang == Lang.ID) "." else ":", all % 60) }
internal fun String.time(lang: Lang) = if (lang == Lang.ID) replace(':', '.') else this

/** An inbox with ten emails that keep coming in. Each gets a priority, a best and a worst response. */
@Composable
fun EtrayScreen(onLeave: () -> Unit, onResult: (String) -> Unit, model: EtrayModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }; val now = state.now; val scenario = state.scenario
    LaunchedEffect(state.saved) { if (state.saved) onResult(model.runId) }
    WhileAway(model::left, model::back); KeepAwake(); BackHandler { if (now?.open != null) model.close() else leaving = true }
    if (leaving) LeaveDialog(tr(if (state.training) UiR.string.leave_training else UiR.string.leave_simulation), { leaving = false }, { leaving = false; model.left(); onLeave() }) { leaving = false; model.end() }
    if (now == null || scenario == null || state.over) { Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    Column(Modifier.fillMaxSize().background(App.colors.background).pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); model.touching = e.changes.any { it.pressed } } } }) {
        RunBar(tr(R.string.mail_count, now.inbox.sent.size, scenario.mails.size), { leaving = true }, progress = now.inbox.sent.size.toFloat() / scenario.mails.size, clock = model::remaining.takeIf { now.timer.limitMs != null }, actions = { if (state.training && !now.paused) IconAction(UiR.drawable.ic_pause, tr(UiR.string.paused_button), onClick = model::pause) })
        if (now.paused) { PausedPanel(Modifier.weight(1f).fillMaxWidth(), model::resume); return@Column }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
                MailTabs(now.tab, now.inbox.unsent, model::tab)
                Box(Modifier.weight(1f)) { when (now.tab) { EtrayTab.INBOX -> InboxList(scenario, now.inbox, state.lang, model::open, model::lane); EtrayTab.DIARY -> DiaryPage(scenario, state.lang); EtrayTab.BRIEFING -> BriefingPage(scenario, state.lang) } }
                Banner(scenario, state.banner, state.lang); if (state.training && model.allSent && now.open == null) RunButtons { MainButton(tr(R.string.mail_finish), Modifier.weight(1f), onClick = model::finish) }
            }
            var last by remember { mutableStateOf<Mail?>(null) }; val open = now.open?.let { n -> scenario.mails.find { it.number == n } }; if (open != null) last = open
            OverList(open != null) {
                last?.let { mail -> Column(Modifier.fillMaxSize().background(App.colors.background)) { MailPage(scenario, mail, now.inbox, state.lang, state.training, Modifier.weight(1f), model); Banner(scenario, state.banner, state.lang); SendBar(mail, now.inbox, model) } }
            }
        }
    }
}

@Composable
private fun OverList(open: Boolean, content: @Composable () -> Unit) { val calm = App.calm; AnimatedVisibility(open, enter = if (calm) EnterTransition.None else slideInHorizontally(tween(200)) { it }, exit = if (calm) ExitTransition.None else slideOutHorizontally(tween(200)) { it }) { content() } }

/** The labels grow to 130% at most, so that the number of emails is never cut off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MailTabs(tab: EtrayTab, unsent: Int, onTab: (EtrayTab) -> Unit) = TextAtMost(1.3f) {
    PrimaryTabRow(tab.ordinal, containerColor = App.colors.background) { for (t in EtrayTab.entries) {
        val name = tr(when (t) { EtrayTab.INBOX -> R.string.mail_inbox; EtrayTab.DIARY -> R.string.mail_diary; EtrayTab.BRIEFING -> R.string.mail_briefing }).toString()
        val spoken = if (t == EtrayTab.INBOX) tr(R.string.mail_inbox_spoken, unsent).toString() else name
        Tab(t == tab, { onTab(t) }, Modifier.semantics { contentDescription = spoken }, text = { Words(if (t == EtrayTab.INBOX) "$name ($unsent)" else name, Modifier.clearAndSetSemantics {}, maxLines = 2) })
    } }
}

@Composable
private fun Banner(s: Scenario, mail: Int?, lang: Lang) { val m = mail?.let { n -> s.mails.find { it.number == n } } ?: return
    val spoken = tr(R.string.mail_new_from, m.sender.of(lang)).toString()
    Surface(color = App.colors.accent, contentColor = App.colors.onAccent) { Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite }) { Words(spoken, weight = FontWeight.Bold); Words(m.subject.of(lang), maxLines = 1) } }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun InboxList(s: Scenario, box: Inbox, lang: Lang, onOpen: (Int) -> Unit, onLane: (Int, Lane?, String) -> Unit) {
    val drag = remember { Dragging() }; val list = rememberLazyListState(); var bounds by remember { mutableStateOf(Rect.Zero) }; var moving by rememberSaveable { mutableStateOf<Int?>(null) }; val density = LocalDensity.current
    // Near the edge the list moves along, faster the closer the finger is.
    LaunchedEffect(drag.finger != null) { var before = 0L; while (drag.finger != null) withFrameNanos { t ->
        val y = drag.finger?.y ?: return@withFrameNanos; val edge = with(density) { 64.dp.toPx() }; val speed = with(density) { 600.dp.toPx() }
        val pull = when { y < bounds.top + edge -> -((bounds.top + edge - y) / edge).coerceAtMost(1f); y > bounds.bottom - edge -> ((y - bounds.bottom + edge) / edge).coerceAtMost(1f); else -> 0f }
        if (before != 0L && pull != 0f) list.dispatchRawDelta(pull * speed * (t - before) / 1e9f); before = t
    } }
    val there = s.mails.filter { it.number in box.arrived }.sortedWith(compareByDescending<Mail> { box.arrived.getValue(it.number) }.thenBy { it.number })
    DragLayer(drag, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }, list, contentPadding = PaddingValues(bottom = 16.dp)) {
            for (lane in listOf<Lane?>(null) + Lane.entries) {
                val mine = there.filter { box.lanes[it.number] == lane }; val place = lane?.name ?: NONE
                stickyHeader(key = place, contentType = "header") { LaneHeader(lane, mine.size, drag.over == place, Modifier.dropPlace(drag, place)) }
                if (mine.isEmpty() && lane != null) item(key = "$place-empty", contentType = "empty") { Muted(tr(R.string.mail_drop_here), Modifier.fillMaxWidth().dropPlace(drag, place + "#").defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp)) }
                items(mine, key = { it.number }, contentType = { "mail" }) { m ->
                    MailRow(s, m, box, lang, { onOpen(m.number) }, { moving = m.number }, { l, how -> onLane(m.number, l, how) },
                        Modifier.dropPlace(drag, "$place#${m.number}").draggedTo(drag, m.number, m.subject.of(lang), enabled = m.number !in box.sent) { to -> val name = to.toString().substringBefore('#'); onLane(m.number, Lane.entries.find { it.name == name }, "drag") })
                }
            }
        }
    }
    val mail = moving?.let { n -> s.mails.find { it.number == n } }
    if (mail != null) ModalBottomSheet({ moving = null }, containerColor = App.colors.surface) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardTitle(tr(R.string.mail_move)); Muted(mail.subject.of(lang)); for (l in Lane.entries) Chip("${l.ordinal + 1}. " + tr(l.label), box.lanes[mail.number] == l, modifier = Modifier.fillMaxWidth()) { onLane(mail.number, l, "sheet"); moving = null }
        }
    }
}
private const val NONE = "NONE"

@Composable
private fun LaneHeader(lane: Lane?, count: Int, over: Boolean, modifier: Modifier) {
    val name = if (lane == null) tr(R.string.mail_unsorted) else tr(lane.label); val spoken = if (lane == null) "$name, $count" else tr(R.string.mail_lane_spoken, lane.ordinal + 1, name, count).toString()
    Surface(modifier.fillMaxWidth(), color = if (over) App.colors.accent else App.colors.surface, contentColor = if (over) App.colors.onAccent else App.colors.ink, border = BorderStroke(1.dp, App.colors.outline.copy(alpha = 0.5f))) {
        Row(Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = spoken; heading() }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Words(if (lane == null) name else "${lane.ordinal + 1}. $name", Modifier.weight(1f), weight = FontWeight.Bold); Words("$count", style = MaterialTheme.typography.bodyMedium.tabular()) }
    }
}

@Composable
private fun MailRow(s: Scenario, m: Mail, box: Inbox, lang: Lang, onOpen: () -> Unit, onMove: () -> Unit, onLane: (Lane, String) -> Unit, modifier: Modifier) {
    val sent = m.number in box.sent; val opened = m.number in box.opened; val status = tr(if (sent) R.string.mail_sent else if (opened) R.string.mail_opened else R.string.mail_new).toString(); val open = tr(R.string.mail_open).toString()
    val moves = if (sent) emptyList() else Lane.entries.map { l -> CustomAccessibilityAction(tr(R.string.mail_move_to, tr(l.label)).toString()) { onLane(l, "reader"); true } }
    Row(modifier.fillMaxWidth().clickable(onClickLabel = open, role = Role.Button, onClick = onOpen).semantics { customActions = moves }.defaultMinSize(minHeight = 72.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words(m.sender.of(lang), Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 2); Muted(s.clock(box.arrived.getValue(m.number), lang)) }
            Words(m.subject.of(lang), maxLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sent) Icon(painterResource(UiR.drawable.ic_tick), null, Modifier.size(14.dp), tint = App.colors.good)
                else Box(Modifier.size(10.dp).then(if (opened) Modifier.border(2.dp, App.colors.outline, CircleShape) else Modifier.background(App.colors.accent, CircleShape)))
                Words(status, color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!sent) IconAction(R.drawable.ic_move, tr(R.string.mail_move), onClick = onMove)
    }
}
@Composable
private fun MailPage(s: Scenario, m: Mail, box: Inbox, lang: Lang, training: Boolean, modifier: Modifier, model: EtrayModel) {
    val sent = m.number in box.sent; val large = LocalDensity.current.fontScale > 1.3f; val review = sent && training
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { IconAction(UiR.drawable.ic_back, tr(UiR.string.back), onClick = model::close); Column(Modifier.weight(1f)) { Words(m.sender.of(lang), weight = FontWeight.Bold); Muted(tr(R.string.mail_received, s.clock(box.arrived[m.number] ?: 0, lang))) } }
        CardTitle(m.subject.of(lang)); Words(m.body.of(lang))
        if (sent) StatusLine(UiR.drawable.ic_tick, tr(R.string.mail_locked), App.colors.good)
        Words(tr(R.string.mail_choose_lane), Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
        for (row in Lane.entries.chunked(if (large) 1 else 2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (l in row) Chip("${l.ordinal + 1}. " + tr(l.label), box.lanes[m.number] == l, mark = Mark.of(box.lanes[m.number] == l, if (review) l == m.lane else null), open = !sent, modifier = Modifier.weight(1f)) { model.lane(m.number, l, "chip") } }
        Words(tr(R.string.mail_choose_responses), Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
        for ((letter, text) in m.responses) ResponseCard(letter, text.of(lang), box.most[m.number] == letter, box.least[m.number] == letter, large, !sent, if (review) m else null, { model.most(m.number, letter) }) { model.least(m.number, letter) }
        if (review) InfoCard { CardTitle(tr(R.string.mail_reason)); Words(m.reason.of(lang)) }
    }
}

/** @param answer only when the email may be reviewed */
@Composable
internal fun ResponseCard(letter: String, text: String, most: Boolean, least: Boolean, large: Boolean, open: Boolean, answer: Mail?, onMost: () -> Unit, onLeast: () -> Unit) = InfoCard {
    Words("$letter. $text")
    if (answer != null && letter == answer.best) StatusLine(UiR.drawable.ic_tick, tr(R.string.mail_best), App.colors.good); if (answer != null && letter == answer.worst) StatusLine(UiR.drawable.ic_close, tr(R.string.mail_worst), App.colors.bad)
    @Composable fun button(sign: String, name: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val spoken = tr(R.string.mail_response_spoken, tr(name), letter).toString()
        Surface(modifier.clickable(open, onClick = onClick).clearAndSetSemantics { contentDescription = spoken; role = Role.RadioButton; selected = on; if (open) onClick { onClick(); true } }, RoundedCornerShape(10.dp), color = if (on) App.colors.accent else App.colors.surface, contentColor = if (on) App.colors.onAccent else App.colors.ink, border = BorderStroke(if (on) 2.dp else 1.dp, if (on) App.colors.ink else App.colors.outline)) {
            Box(Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { Words(if (on) "$sign " + tr(name) else tr(name), weight = if (on) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium, align = TextAlign.Center) }
        }
    }
    if (large) { button("+", R.string.mail_most, most, Modifier.fillMaxWidth(), onMost); button("\u2212", R.string.mail_least, least, Modifier.fillMaxWidth(), onLeast) }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { button("+", R.string.mail_most, most, Modifier.weight(1f), onMost); button("\u2212", R.string.mail_least, least, Modifier.weight(1f), onLeast) }
}

@Composable
private fun SendBar(m: Mail, box: Inbox, model: EtrayModel) = RunButtons {
    if (m.number in box.sent) MainButton(tr(R.string.mail_back_to_inbox), Modifier.weight(1f), onClick = model::close)
    else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { if (!box.ready(m.number)) Muted(tr(R.string.mail_send_needs)); MainButton(tr(R.string.mail_send), Modifier.fillMaxWidth(), enabled = box.ready(m.number)) { model.send(m.number) } }
}

/** Two entries at the same time are not pointed out, because seeing it is part of the work. */
@Composable
internal fun DiaryPage(s: Scenario, lang: Lang) = CardList { item { InfoCard {
    CardTitle(tr(R.string.mail_diary_today)); for (d in s.diary.sortedBy { it.start }) Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Words("${d.start.time(lang)}\u2013${d.end.time(lang)}", style = MaterialTheme.typography.bodyLarge.tabular(), weight = FontWeight.SemiBold); Words(if (lang == Lang.ID) d.id else d.en, Modifier.weight(1f)) }
} } }

@Composable
internal fun BriefingPage(s: Scenario, lang: Lang) = CardList {
    item(key = "who") { InfoCard { CardTitle(s.title.of(lang)); for (line in s.briefing) Words(line.of(lang)) } }
    item(key = "rule") { InfoCard { CardTitle(tr(R.string.mail_rule)); for (l in Lane.entries) Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words("${l.ordinal + 1}.", weight = FontWeight.Bold); Column { Words(tr(l.label), weight = FontWeight.SemiBold); Muted(tr(l.rule)) } } } }
}
