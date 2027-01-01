package com.assessforge.proedge.feature.games.style

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AwayCard
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoteCard
import com.assessforge.proedge.ui.Outcome
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.RunFacts
import com.assessforge.proedge.ui.RunValue
import com.assessforge.proedge.ui.RunsLine
import com.assessforge.proedge.ui.SaveRun
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.TimeBar
import com.assessforge.proedge.ui.TimeChart
import com.assessforge.proedge.ui.Upright
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.games.GameRecord
import id.psychotez.games.GameTip
import id.psychotez.games.Measure
import id.psychotez.games.StyleGame
import id.psychotez.games.gameTip
import id.psychotez.games.measure
import id.psychotez.games.reactions
import id.psychotez.progress.EndState
import java.text.NumberFormat
import kotlin.math.roundToInt

private val StyleGame.title get() = when (this) {
    StyleGame.BALLOONS -> R.string.game_balloons; StyleGame.SHARING -> R.string.game_sharing; StyleGame.FAIRNESS -> R.string.game_fairness; StyleGame.KEYPRESS -> R.string.game_keypress; StyleGame.DIGITS -> R.string.game_digits; StyleGame.EFFORT -> R.string.game_effort; StyleGame.STOP -> R.string.game_stop_title; StyleGame.CARDS -> R.string.game_cards
    StyleGame.ARROWS -> R.string.game_arrows; StyleGame.LENGTHS -> R.string.game_lengths; StyleGame.TOWERS -> R.string.game_towers; StyleGame.FACES -> R.string.game_faces; StyleGame.PREDICT -> R.string.game_predict; StyleGame.TICKETS -> R.string.game_tickets; StyleGame.ENERGY -> R.string.game_energy; StyleGame.DIAL -> R.string.game_dial
}
private val StyleGame.rules get() = when (this) {
    StyleGame.BALLOONS -> R.string.game_balloons_rules; StyleGame.SHARING -> R.string.game_sharing_rules; StyleGame.FAIRNESS -> R.string.game_fairness_rules; StyleGame.KEYPRESS -> R.string.game_keypress_rules; StyleGame.DIGITS -> R.string.game_digits_rules; StyleGame.EFFORT -> R.string.game_effort_rules; StyleGame.STOP -> R.string.game_stop_rules; StyleGame.CARDS -> R.string.game_cards_rules
    StyleGame.ARROWS -> R.string.game_arrows_rules; StyleGame.LENGTHS -> R.string.game_lengths_rules; StyleGame.TOWERS -> R.string.game_towers_rules; StyleGame.FACES -> R.string.game_faces_rules; StyleGame.PREDICT -> R.string.game_predict_rules; StyleGame.TICKETS -> R.string.game_tickets_rules; StyleGame.ENERGY -> R.string.game_energy_rules; StyleGame.DIAL -> R.string.game_dial_rules
}
private val TIMED = setOf(StyleGame.DIGITS, StyleGame.STOP, StyleGame.ARROWS, StyleGame.LENGTHS, StyleGame.TICKETS, StyleGame.DIAL)

@Composable
fun GamesScreen(onLeave: () -> Unit, onResult: (String) -> Unit, model: GamesModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); var leaving by rememberSaveable { mutableStateOf(false) }; val game = state.game
    LaunchedEffect(state.saved) { if (state.saved) onResult(model.runId) }
    WhileAway(model::left, model::back); BackHandler { leaving = true }; KeepAwake(); Upright()
    if (leaving) LeaveDialog(tr(R.string.game_leave), { leaving = false }, { leaving = false; model.left(); onLeave() }) { leaving = false; model.finish(EndState.INTERRUPTED) }
    if (game == null || state.over) { Box(Modifier.fillMaxSize().background(App.colors.background), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        RunBar(tr(R.string.game_of, state.now.at + 1, state.games.size), { leaving = true })
        when (state.step) {
            GamesModel.Step.INTRO -> {
                CardList(Modifier.weight(1f)) { item(key = game.id) { InfoCard {
                    CardTitle(tr(game.title)); if (!game.hasRight) Words(tr(R.string.game_no_right), weight = FontWeight.SemiBold); Words(tr(game.rules)); if (state.again) WarningLine(tr(R.string.game_again))
                    if (game in TIMED) SwitchRow(tr(R.string.game_slow), state.now.slow, text = tr(R.string.game_slow_text), onChange = model::slow)
                } } }
                RunButtons { SideButton(tr(R.string.game_skip), Modifier.weight(1f), onClick = model::next); MainButton(tr(R.string.game_start), Modifier.weight(1f), onClick = model::play) }
            }
            GamesModel.Step.PLAY -> Box(Modifier.weight(1f)) { key(state.seed) { Play(game, state.seed, state.now.slow, model::done) } }
            GamesModel.Step.AFTER -> {
                CardList(Modifier.weight(1f)) { item(key = game.id) { state.record?.let { GameCard(game, it, state.now.slow) } } }
                RunButtons { MainButton(tr(if (state.now.at == state.games.lastIndex) R.string.game_finish else R.string.game_next), Modifier.weight(1f), onClick = model::next) }
            }
        }
    }
}

@Composable
internal fun Play(game: StyleGame, seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) = when (game) {
    StyleGame.BALLOONS -> BalloonGame(seed, onDone); StyleGame.SHARING -> SharingGame(seed, onDone); StyleGame.FAIRNESS -> FairnessGame(onDone); StyleGame.KEYPRESS -> KeypressGame(seed, onDone); StyleGame.DIGITS -> DigitsGame(seed, slow, onDone); StyleGame.EFFORT -> EffortGame(seed, onDone); StyleGame.STOP -> StopGame(seed, slow, onDone); StyleGame.CARDS -> CardGame(seed, onDone)
    StyleGame.ARROWS -> ArrowGame(seed, slow, onDone); StyleGame.LENGTHS -> LengthGame(seed, slow, onDone); StyleGame.TOWERS -> TowerGame(seed, onDone); StyleGame.FACES -> FaceGame(seed, onDone); StyleGame.PREDICT -> PredictGame(seed, onDone); StyleGame.TICKETS -> TicketGame(seed, slow, onDone); StyleGame.ENERGY -> EnergyGame(seed, onDone); StyleGame.DIAL -> DialGame(seed, slow, onDone)
}

/** What the user did in one game, in numbers that have a name. Never a grade, and never what an employer would like. */
@Composable
internal fun GameCard(game: StyleGame, r: GameRecord, slow: Boolean, runs: List<Pair<Long, Measure>> = emptyList()) = InfoCard {
    val one = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }; val whole = remember { NumberFormat.getPercentInstance() }
    fun num(d: Double?) = d?.let(one::format) ?: "–"
    fun part(d: Double?) = d?.let(whole::format) ?: "–"
    @Composable fun ms(d: Double?) = if (d == null) "–" else tr(R.string.game_about_ms, d.roundToInt())
    CardTitle(tr(game.title)); if (slow && game in TIMED) Muted(tr(R.string.game_was_slow))
    when (r) {
        is GameRecord.Balloons -> { Fact(tr(R.string.game_f_coins), "${r.coins}"); r.perColour.forEachIndexed { c, p -> Fact(tr(R.string.game_f_pumps, tr(ColourNames[c])), num(p)) }; Fact(tr(R.string.game_f_bursts), "${r.bursts}"); Fact(tr(R.string.game_f_after_burst), r.afterBurst?.let { (if (it > 0) "+" else "") + one.format(it) } ?: "–", tr(R.string.game_f_after_burst_text)) }
        is GameRecord.Sharing -> { Fact(tr(R.string.game_f_sent), "${r.sent}"); Fact(tr(R.string.game_f_back), "${r.back}") }
        is GameRecord.Fairness -> r.rounds.forEach { x -> Fact(tr(R.string.game_f_fair_round, x.mine, x.theirs), if (x.moved > 0) tr(R.string.game_give, x.moved) else if (x.moved < 0) tr(R.string.game_take, -x.moved) else tr(R.string.game_keep), tr(R.string.game_f_fair, x.fair)) }
        is GameRecord.Keypress -> { Fact(tr(R.string.game_f_per_second), num(r.perSecond)); Fact(tr(R.string.game_f_early), "${r.early}"); Fact(tr(R.string.game_f_late), "${r.late}") }
        is GameRecord.Digits -> Fact(tr(R.string.game_f_longest), "${r.longest}")
        is GameRecord.EffortGame -> { r.hardShare.forEachIndexed { i, s -> Fact(tr(R.string.game_f_hard, id.psychotez.games.Effort.CHANCES[i]), part(s)) }; Fact(tr(R.string.game_f_coins), "${r.coins}") }
        is GameRecord.Stop -> { Fact(tr(R.string.game_f_wrong_taps), tr(R.string.game_f_of, r.wrongTaps, r.waits)); Fact(tr(R.string.game_f_missed), "${r.missed}"); Fact(tr(R.string.game_f_time), ms(r.ms)); Muted(tr(R.string.game_f_about)) }
        is GameRecord.Cards -> { Fact(tr(R.string.game_f_coins_end), "${r.coins}"); r.byQuarter.forEachIndexed { i, q -> Fact(tr(R.string.game_f_quarter, i + 1), part(q[2] + q[3]), if (i == 0) tr(R.string.game_f_quarter_text) else null) } }
        is GameRecord.ArrowGame -> { Fact(tr(R.string.game_f_right), tr(R.string.game_f_of, r.right, r.rounds.size)); Fact(tr(R.string.game_f_same_rule), ms(r.msSame), tr(R.string.game_f_errors, r.wrong(false), r.all(false))); Fact(tr(R.string.game_f_new_rule), ms(r.msChanged), tr(R.string.game_f_errors, r.wrong(true), r.all(true))); Muted(tr(R.string.game_f_about)) }
        is GameRecord.LengthGame -> { Fact(tr(R.string.game_f_right), tr(R.string.game_f_of, r.right, r.trials.size)); Fact(tr(R.string.game_f_coins), "${r.coins}"); Fact(tr(R.string.game_f_lean), (if (r.lean > 0) "+" else "") + part(r.lean), tr(R.string.game_f_lean_text, tr(if (r.richLong) R.string.game_long else R.string.game_short))) }
        is GameRecord.TowerGame -> { Fact(tr(R.string.game_f_solved), tr(R.string.game_f_of, r.solved, r.rounds.size)); Fact(tr(R.string.game_f_shortest), "${r.shortest}"); Fact(tr(R.string.game_f_moves), tr(R.string.game_f_moves_best, r.moves, r.best)) }
        is GameRecord.FaceGame -> { Fact(tr(R.string.game_f_alone), tr(R.string.game_f_of, r.same(false), r.all(false))); Fact(tr(R.string.game_f_story), tr(R.string.game_f_of, r.same(true), r.all(true)), tr(R.string.game_f_faces_text)) }
        is GameRecord.PredictGame -> { Fact(tr(R.string.game_f_half_1), tr(R.string.game_f_of, r.right(0), r.half)); Fact(tr(R.string.game_f_half_2), tr(R.string.game_f_of, r.right(1), r.half), tr(R.string.game_f_predict_text)) }
        is GameRecord.TicketGame -> { Fact(tr(R.string.game_f_right), tr(R.string.game_f_of, r.right, r.rounds.size)); Fact(tr(R.string.game_f_until), num(r.untilFound), tr(R.string.game_f_until_text)) }
        is GameRecord.EnergyGame -> { Fact(tr(R.string.game_f_energy), "${r.total}"); r.bestShare.forEachIndexed { i, s -> Fact(tr(R.string.game_f_best, i + 1), part(s), if (i == 0) tr(R.string.game_f_best_text, r.best + 1) else null) }; r.allTried?.let { Fact(tr(R.string.game_f_all_tried), "$it") } }
        is GameRecord.DialGame -> { Fact(tr(R.string.game_f_hits), tr(R.string.game_f_of, r.hits, r.rounds.size)); Fact(tr(R.string.game_f_off), r.offMs?.let { tr(if (it >= 0) R.string.game_f_late_by else R.string.game_f_early_by, kotlin.math.abs(it).roundToInt()) } ?: "–"); Muted(tr(R.string.game_f_about)) }
    }
    if (!game.hasRight) Muted(tr(R.string.game_f_no_right))
    gameTip(r)?.let { t -> HorizontalDivider(color = App.colors.outline.copy(alpha = 0.4f)); StatusLine(if (t == GameTip.STEADY) UiR.drawable.ic_tick else UiR.drawable.ic_target, tr(t.fact), if (t == GameTip.STEADY) App.colors.good else App.colors.accent); Words(tr(t.advice)) }
    Reactions(r)
    if (runs.size >= 2) RunsLine(runs.map { (at, m) -> RunValue(at, if (m.share) m.value * 100 else m.value, if (m.share) whole.format(m.value) else one.format(m.value)) }, tr(if (r is GameRecord.Digits) R.string.game_f_longest else R.string.game_runs), if (runs.last().second.share) 100.0 else null, if (runs.last().second.share) { x -> whole.format(x / 100) } else null)
}

/** How fast and how right each round was, so that a stretch of hurry or tiredness can be seen. */
@Composable
private fun Reactions(r: GameRecord) {
    val all = r.reactions; if (all.size < 10) return; val right = tr(UiR.string.answer_right); val wrong = tr(UiR.string.answer_wrong); val rounds = all.map { tr(R.string.game_about_ms, it.ms.toInt()) }
    val bars = all.mapIndexed { i, x -> TimeBar(i + 1, x.ms.toDouble(), null, if (x.right) Outcome.RIGHT else Outcome.WRONG, tr(R.string.game_round_one, i + 1, if (x.ms > 0) rounds[i] else "–", if (x.right) right else wrong)) }
    var picked by rememberSaveable { mutableIntStateOf(all.indices.maxBy { all[it].ms }) }; val spoken = tr(R.string.game_rounds_spoken, all.size, all.count { !it.right }).toString()
    Words(tr(R.string.game_rounds), weight = FontWeight.SemiBold); Muted(tr(R.string.game_rounds_text)); Box(Modifier.clearAndSetSemantics { contentDescription = spoken }) { TimeChart(bars, picked, millis = true) { picked = it } }; bars.getOrNull(picked)?.let { Words(it.spoken) }
}
private val GameTip.fact: Int get() = when (this) {
    GameTip.HOLD_BACK -> R.string.tip_hold_back; GameTip.LOOK_FIRST -> R.string.tip_look_first; GameTip.NEW_RULE -> R.string.tip_new_rule; GameTip.WATCH_RULE -> R.string.tip_watch_rule; GameTip.PLAN -> R.string.tip_plan; GameTip.GROUP_DIGITS -> R.string.tip_group_digits
    GameTip.PRESS_SOONER -> R.string.tip_press_sooner; GameTip.PRESS_LATER -> R.string.tip_press_later; GameTip.COMPARE -> R.string.tip_compare; GameTip.STEADY -> R.string.tip_steady
}
private val GameTip.advice: Int get() = when (this) {
    GameTip.HOLD_BACK -> R.string.tip_hold_back_do; GameTip.LOOK_FIRST -> R.string.tip_look_first_do; GameTip.NEW_RULE -> R.string.tip_new_rule_do; GameTip.WATCH_RULE -> R.string.tip_watch_rule_do; GameTip.PLAN -> R.string.tip_plan_do; GameTip.GROUP_DIGITS -> R.string.tip_group_digits_do
    GameTip.PRESS_SOONER -> R.string.tip_press_sooner_do; GameTip.PRESS_LATER -> R.string.tip_press_later_do; GameTip.COMPARE -> R.string.tip_compare_do; GameTip.STEADY -> R.string.tip_steady_do
}

@Composable
fun GamesResultScreen(onBack: () -> Unit, onAgain: (String) -> Unit, model: GamesResultModel = hiltViewModel()) {
    val result by model.result.collectAsStateWithLifecycle(); val runs by model.runs.collectAsStateWithLifecycle(); val r = result; if (r == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    ScreenFrame(r.run.pack.title.of(r.run.lang), onBack, bottom = { RunButtons { SideButton(tr(UiR.string.result_again), Modifier.weight(1f)) { onAgain(r.run.pack.id) }; MainButton(tr(UiR.string.close), Modifier.weight(1f), onClick = onBack) } }) { modifier ->
        CardList(modifier) {
            item(key = "top") { InfoCard { CardTitle(tr(R.string.game_result)); RunFacts(r.run.session.endState == EndState.INTERRUPTED, 1.0); Words(tr(R.string.game_result_text)) } }
            for ((game, record, slow) in r.games) item(key = game.id) { GameCard(game, record, slow, runs.mapNotNull { x -> x.games.find { it.first == game && it.third == slow }?.second?.measure?.let { x.run.run.startedAt to it } }) }
            item(key = "away") { AwayCard(r.run.away.map { null to it.second }) }; item(key = "note") { NoteCard(r.run.run.note.orEmpty(), model::note) }
            item(key = "files") { SaveRun(r.run.run.runId) }
        }
    }
}
