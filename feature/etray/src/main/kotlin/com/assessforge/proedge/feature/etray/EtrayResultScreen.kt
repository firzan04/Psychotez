package com.assessforge.proedge.feature.etray

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.ChartBar
import com.assessforge.proedge.ui.ChartCard
import com.assessforge.proedge.ui.ChartTable
import com.assessforge.proedge.ui.ColumnChart
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.ResultCard
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.RunValue
import com.assessforge.proedge.ui.RunsCard
import com.assessforge.proedge.ui.SaveRun
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Tip
import com.assessforge.proedge.ui.TipsCard
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.etray.MailTip
import id.psychotez.etray.counts
import id.psychotez.etray.mailTips
import id.psychotez.etray.score
import id.psychotez.progress.EndState
import java.text.NumberFormat

@Composable
fun EtrayResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, model: EtrayResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); val runs by model.runs.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf<Int?>(null) }; val r = result; val at = open
    if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    if (at != null && at in r.mails.indices) { BackHandler { open = null }; MailReview(r, at, { open = it }) { open = null } } else Summary(r, runs, onBack, onAgain, { open = it }, model::note)
}

@Composable
private fun Summary(r: EtrayResult, runs: List<EtrayResult>, onBack: () -> Unit, onAgain: (String) -> Unit, onOpen: (Int) -> Unit, onNote: (String) -> Unit) = ScreenFrame(tr(R.string.mail_title), onBack, bottom = { RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { onAgain(r.run.pack.id) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) } }) { modifier ->
    val s = r.score; val lang = r.run.lang
    CardList(modifier) {
        item(key = "score") { ResultCard {
            RunFacts(r.run.session.endState == EndState.INTERRUPTED, r.run.session.timeFactor)
            Words(tr(R.string.mail_points, s.points, s.max), style = MaterialTheme.typography.headlineSmall.tabular(), weight = FontWeight.Bold)
            Fact(tr(R.string.mail_lane_points), "${s.lane}/${s.of * 2}"); Fact(tr(R.string.mail_response_points), "${s.responses}/${s.of * 4}")
            Fact(tr(R.string.mail_order), s.order?.let { remember { NumberFormat.getPercentInstance() }.format(it) } ?: tr(R.string.mail_order_none), tr(R.string.mail_order_note))
            if (s.sent < s.of) Words(trCount(R.plurals.mail_left, s.of - s.sent)); Muted(tr(R.string.mail_key_note))
        } }
        item(key = "tips") { TipsCard(r.tips()) }
        if (r.times.isNotEmpty()) item(key = "times") {
            val bars = r.mails.map { m -> val ms = r.times[m.number] ?: 0; val points = m.score(r.inbox).total; ChartBar(ms / 1000.0, "${m.number}".takeIf { _ -> m.number == 1 || m.number % 5 == 0 }, tr(R.string.mail_time_one, m.number, m.subject.of(lang), clockText(ms / 1000), points), "$points".takeIf { points <= 3 }, points <= 3) }
            ChartCard(tr(R.string.mail_times), tr(R.string.mail_times_spoken, r.mails.size), ChartTable(listOf(tr(R.string.mail_one), tr(UiR.string.time_used), tr(R.string.mail_time_points)), r.mails.map { m -> listOf("${m.number}", clockText((r.times[m.number] ?: 0) / 1000), "${m.score(r.inbox).total}/6") }), tr(R.string.mail_times_text)) { ColumnChart(bars, axis = { clockText(it.toLong()) }) }
        }
        if (runs.isNotEmpty()) item(key = "runs") { val percent = remember { NumberFormat.getPercentInstance() }; RunsCard(runs.map { x -> val share = if (x.score.max == 0) 0.0 else x.score.points.toDouble() / x.score.max; RunValue(x.run.run.startedAt, share * 100, percent.format(share)) }, tr(R.string.mail_time_points), tr(R.string.mail_runs_text), top = 100.0, axis = { percent.format(it / 100) }) }
        item(key = "away") { AwayCard(r.run.away.map { null to it.second }) }
        item(key = "note") { NoteCard(r.run.run.note.orEmpty(), onNote) }
        item(key = "files") { SaveRun(r.run.run.runId) }
        item(key = "mails") { InfoCard { CardTitle(tr(R.string.mail_all)); r.mails.forEachIndexed { i, m -> SideButton(tr(R.string.mail_line, m.subject.of(lang), m.score(r.inbox).total), Modifier.fillMaxWidth()) { onOpen(i) } } } }
    }
}

@Composable
private fun EtrayResult.tips(): List<Tip> {
    if (score.sent == 0) return emptyList(); val c = counts(mails, inbox)
    return mailTips(mails, inbox).map { when (it) {
        MailTip.UNSENT -> Tip(UiR.drawable.ic_clock, false, trCount(R.plurals.tip_unsent, score.of - score.sent), tr(R.string.tip_unsent_do))
        MailTip.TOO_LATE -> Tip(UiR.drawable.ic_warning, false, tr(R.string.tip_too_late, c.later, c.sent), tr(R.string.tip_too_late_do))
        MailTip.TOO_EARLY -> Tip(UiR.drawable.ic_target, false, tr(R.string.tip_too_early, c.sooner, c.sent), tr(R.string.tip_too_early_do))
        MailTip.ORDER -> Tip(UiR.drawable.ic_target, false, tr(R.string.tip_order), tr(R.string.tip_order_do))
        MailTip.BEST -> Tip(UiR.drawable.ic_target, false, tr(R.string.tip_best, c.best, c.sent), tr(R.string.tip_best_do))
        MailTip.WORST -> Tip(UiR.drawable.ic_target, false, tr(R.string.tip_worst, c.worst, c.sent), tr(R.string.tip_worst_do))
    } }.ifEmpty { listOf(Tip(UiR.drawable.ic_tick, true, tr(R.string.tip_mail_good), tr(R.string.tip_mail_good_do))) }
}

@Composable
private fun MailReview(r: EtrayResult, at: Int, onOpen: (Int) -> Unit, onClose: () -> Unit) { val m = r.mails[at]; val lang = r.run.lang; val box = r.inbox
    ScreenFrame(m.subject.of(lang), onClose, bottom = { RunButtons { SideButton(tr(R.string.mail_before), Modifier.weight(1f), enabled = at > 0) { onOpen(at - 1) }; MainButton(tr(R.string.mail_next), Modifier.weight(1f), enabled = at < r.mails.lastIndex) { onOpen(at + 1) } } }) { modifier ->
        val lane = box.lanes[m.number]; val large = LocalDensity.current.fontScale > 1.3f
        CardList(modifier) {
            item(key = "mail$at") { InfoCard { Words(m.sender.of(lang), weight = FontWeight.Bold); Words(m.body.of(lang)) } }
            item(key = "lane$at") { InfoCard {
                StatusLine(if (lane == m.lane) UiR.drawable.ic_tick else UiR.drawable.ic_close, tr(R.string.mail_your_lane, lane?.let { tr(it.label) } ?: tr(R.string.mail_no_lane)), if (lane == m.lane) App.colors.good else App.colors.bad); if (lane != m.lane) Words(tr(R.string.mail_right_lane, tr(m.lane.label)))
                CardTitle(tr(R.string.mail_reason)); Words(m.reason.of(lang))
            } }
            for ((letter, text) in m.responses) item(key = "$letter$at") { ResponseCard(letter, text.of(lang), box.most[m.number] == letter, box.least[m.number] == letter, large, open = false, answer = m, onMost = {}) {} }
        }
    }
}
