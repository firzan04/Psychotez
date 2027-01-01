package com.assessforge.proedge.feature.games.style

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.DigitPad
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.sides
import com.assessforge.proedge.ui.tr
import id.psychotez.games.Arrows
import id.psychotez.games.Dial
import id.psychotez.games.DigitSpan
import id.psychotez.games.GameRecord
import id.psychotez.games.Lengths
import id.psychotez.games.StopSigns
import id.psychotez.games.StyleGame
import id.psychotez.games.Tickets
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Waits for one touch and gives the moment of the touch itself. Touches before [listen] and after the answer are ignored. */
private class Answer<T> { var open: CompletableDeferred<Pair<T, Long>>? = null; fun give(value: T, atMs: Long) { open?.complete(value to atMs) }
    suspend fun listen(ms: Long): Pair<T, Long>? { val d = CompletableDeferred<Pair<T, Long>>(); open = d; return try { withTimeoutOrNull(ms) { d.await() } } finally { open = null } }
}

@Composable
internal fun KeypressGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val rounds = remember { mutableStateListOf<GameRecord.TapRound>() }; var go by remember { mutableStateOf<Boolean?>(null) }; val taps = remember { mutableStateListOf<Long>() }
    LaunchedEffect(Unit) { val rng = Random(seed); repeat(StyleGame.KEYPRESS.rounds) {
        go = null; taps.clear(); delay(2_000L + rng.nextInt(2_000)); go = true; val from = drawn(); delay(4_000L + rng.nextInt(2_000)); go = false; val to = drawn(); delay(900)
        rounds += GameRecord.TapRound(to - from, taps.map { it - from }); go = null; delay(600)
    }; onDone(GameRecord.Keypress(rounds.toList())) }
    GameFrame(rounds.size, StyleGame.KEYPRESS.rounds, tr(R.string.game_keypress_hint)) {
        TapArea(tr(when (go) { null -> R.string.game_get_ready; true -> R.string.game_go; false -> R.string.game_stop }), Modifier.fillMaxWidth(), height = 320.dp, color = if (go == true) App.colors.accent else App.colors.surface, ink = if (go == true) App.colors.onAccent else App.colors.ink, onTap = { taps += it })
    }
}

@Composable
internal fun DigitsGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val rows = remember { mutableStateListOf<GameRecord.DigitRow>() }; var length by remember { mutableIntStateOf(DigitSpan.FIRST) }; var shown by remember { mutableStateOf<Int?>(null) }; var typing by remember { mutableStateOf(false) }; val typed = remember { mutableStateListOf<Int>() }
    val row = remember(rows.size) { DigitSpan.row(length, seed + rows.size) }; val mistakes = rows.count { !it.right }
    LaunchedEffect(rows.size) { typing = false; typed.clear(); delay(900); for (d in row) { shown = d; delay(800.slower(slow)); shown = null; delay(200) }; typing = true }
    GameFrame(0, 0, tr(R.string.game_digits_hint), info = tr(R.string.game_digits_now, length, mistakes, DigitSpan.MISTAKES)) {
        Words(if (typing) typed.joinToString(" ").ifEmpty { "…" } else shown?.toString() ?: " ", style = MaterialTheme.typography.displayLarge.tabular(), weight = FontWeight.Bold, align = TextAlign.Center)
        DigitPad(0..9, enabled = { typing }, onDelete = { if (typing) typed.removeLastOrNull() }) { d, _ -> if (typing && typed.size < row.size) typed += d }
        MainButton(tr(R.string.game_enter), Modifier.fillMaxWidth(), enabled = typing && typed.isNotEmpty()) {
            val now = GameRecord.DigitRow(row, typed.toList()); typing = false; if (now.right) length++; rows += now
            if (rows.count { !it.right } >= DigitSpan.MISTAKES || length > 20) onDone(GameRecord.Digits(rows.toList()))
        }
    }
}

@Composable
internal fun StopGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val all = remember { StopSigns.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.StopRound>() }; var sign by remember { mutableStateOf<StopSigns.Sign?>(null) }; val answer = remember { Answer<Unit>() }
    LaunchedEffect(Unit) { delay(1_000); for (s in all) { delay(s.waitMs.toLong()); sign = s; val from = drawn(); val limit = StopSigns.SHOWN_MS.toInt().slower(slow); val tap = answer.listen(limit); val ms = tap?.let { it.second - from }; if (tap != null) delay(150); sign = null; rounds += GameRecord.StopRound(s, ms) }; onDone(GameRecord.Stop(rounds.toList())) }
    GameFrame(rounds.size, all.size, tr(R.string.game_stop_hint)) {
        val s = sign; val label = if (s == null) "+" else tr(if (s.go) R.string.game_red_tap else R.string.game_green_wait).toString()
        TapArea(label, Modifier.fillMaxWidth(), height = 340.dp, onTap = { answer.give(Unit, it) }) {
            if (s == null) Words("+", style = MaterialTheme.typography.displayLarge)
            else androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Canvas(Modifier.size(150.dp)) { if (s.go) drawCircle(Color(0xFFC6372C)) else drawRoundRect(Color(0xFF2F8A4B), cornerRadius = CornerRadius(12.dp.toPx())) }; Words(label, style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold) }
        }
    }
}

private fun DrawScope.arrow(left: Boolean, at: Offset, w: Float, color: Color) { val d = if (left) -1 else 1; val pen = w * .16f; drawLine(color, at - Offset(d * w * .42f, 0f), at + Offset(d * w * .36f, 0f), pen, StrokeCap.Round); for (s in listOf(-1, 1)) drawLine(color, at + Offset(d * w * .40f, 0f), at + Offset(d * w * .06f, s * w * .32f), pen, StrokeCap.Round) }

@Composable
internal fun ArrowGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val all = remember { Arrows.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.ArrowRound>() }; var trial by remember { mutableStateOf<Arrows.Trial?>(null) }; val answer = remember { Answer<Boolean>() }
    LaunchedEffect(Unit) { delay(1_000); for (t in all) { trial = t; val from = drawn(); val limit = 2_500.slower(slow); val said = answer.listen(limit); rounds += GameRecord.ArrowRound(t, said?.first, said?.let { it.second - from } ?: limit); trial = null; delay(350) }; onDone(GameRecord.ArrowGame(rounds.toList())) }
    GameFrame(rounds.size, all.size, tr(R.string.game_arrows_hint)) {
        val t = trial; val spoken = t?.let { x -> tr(R.string.game_arrows_spoken, tr(if (x.middle) R.string.game_blue else R.string.game_orange), tr(if (x.left) R.string.game_left else R.string.game_right), tr(if (x.sidesLeft) R.string.game_left else R.string.game_right)).toString() }.orEmpty()
        Canvas(Modifier.size(300.dp, 110.dp).semantics { contentDescription = spoken }) { if (t != null) for (i in 0..4) arrow(if (i == 2) t.left else t.sidesLeft, Offset(size.width * (i + .5f) / 5, size.height / 2), size.width / 5.6f, if (t.middle) GameColours[0] else GameColours[1]) }
        Words(if (t == null) " " else tr(if (t.middle) R.string.game_blue_middle else R.string.game_orange_sides), weight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((left, name) in listOf(true to R.string.game_left, false to R.string.game_right)) TapArea(tr(name), Modifier.weight(1f), height = 130.dp, onTap = { answer.give(left, it) }) { val ink = App.colors.ink; Canvas(Modifier.size(64.dp)) { arrow(left, center, size.width, ink) } } }
    }
}

@Composable
internal fun LengthGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val (rich, all) = remember { Lengths.make(seed) }; val said = remember { mutableStateListOf<Boolean>() }; var mouth by remember { mutableStateOf<Boolean?>(null) }; var news by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }; var open by remember { mutableStateOf(false) }; val answer = remember { Answer<Boolean>() }; var coins by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { delay(1_000); for (t in all) { news = null; delay(500); mouth = t.long; drawn(); delay(300.slower(slow)); mouth = null; open = true; val a = answer.listen(Long.MAX_VALUE)!!.first; open = false; val right = a == t.long; if (right && t.pays) coins++; news = right to (right && t.pays); said += a; delay(700) }; onDone(GameRecord.LengthGame(rich, all, said.toList())) }
    GameFrame(said.size, all.size, tr(R.string.game_lengths_hint), info = tr(R.string.game_coins, coins)) {
        val name = mouth?.let { tr(if (it) R.string.game_long else R.string.game_short).toString() } ?: tr(R.string.game_face).toString(); val ink = Color(0xFF3B2A1E)
        Canvas(Modifier.size(220.dp).semantics { contentDescription = name }) { val w = size.width; drawCircle(Color(0xFFF2C79A), w * .46f); for (s in listOf(-1, 1)) drawCircle(ink, w * .03f, Offset(w * (.5f + s * .16f), w * .4f)); mouth?.let { long -> val half = w * (if (long) .17f else .145f); drawLine(ink, Offset(w / 2 - half, w * .68f), Offset(w / 2 + half, w * .68f), w * .025f, StrokeCap.Round) } }
        // A right answer without a coin looks the same as a wrong one in the real game, too. The result tells them apart.
        Happened(news?.let { (_, coin) -> if (coin) tr(R.string.game_coin) else tr(R.string.game_no_coin) }, news?.second?.takeIf { it })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((long, text) in sides(false to R.string.game_short, true to R.string.game_long)) TapArea(tr(text), Modifier.weight(1f), height = 90.dp, color = if (open) App.colors.surface else App.colors.background, onTap = { answer.give(long, it) }) }
    }
}

@Composable
internal fun TicketGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val all = remember { Tickets.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.TicketRound>() }; var ticket by remember { mutableStateOf<Tickets.Ticket?>(null) }; var news by remember { mutableStateOf<Boolean?>(null) }; val answer = remember { Answer<Int>() }
    LaunchedEffect(Unit) { delay(1_000); for (t in all) { ticket = t; val from = drawn(); val limit = 3_500.slower(slow); val said = answer.listen(limit); val r = GameRecord.TicketRound(t, said?.first, said?.let { it.second - from } ?: limit); news = r.right; delay(550); news = null; ticket = null; rounds += r; delay(250) }; onDone(GameRecord.TicketGame(rounds.toList())) }
    GameFrame(rounds.size, all.size, tr(R.string.game_tickets_hint)) {
        val ink = App.colors.accent; val t = ticket; val few = tr(R.string.game_ticket_spoken, 1, tr(R.string.game_circle)).toString(); val spoken = t?.let { tr(R.string.game_ticket_spoken, if (it.number == 0) 1 else 3, tr(if (it.shape == 0) R.string.game_circle else R.string.game_square)).toString() }.orEmpty(); val many = tr(R.string.game_ticket_spoken, 3, tr(R.string.game_square)).toString()
        Canvas(Modifier.size(200.dp, 110.dp).semantics { contentDescription = spoken }) { if (t != null) signs(t.number, t.shape, ink) }
        Happened(news?.let { tr(if (it) R.string.game_ticket_right else R.string.game_ticket_wrong) }, news)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((side, name) in sides(0 to few, 1 to many)) TapArea(name, Modifier.weight(1f), height = 120.dp, onTap = { answer.give(side, it) }) { Canvas(Modifier.size(120.dp, 66.dp)) { signs(side, side, ink) } } }
    }
}
private fun DrawScope.signs(number: Int, shape: Int, color: Color) { val n = if (number == 0) 1 else 3; val r = size.height * .24f; for (i in 0 until n) { val c = Offset(size.width / 2 + (i - (n - 1) / 2f) * r * 2.6f, size.height / 2); if (shape == 0) drawCircle(color, r, c) else drawRect(color, c - Offset(r, r), Size(2 * r, 2 * r)) } }

@Composable
internal fun DialGame(seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) {
    val turns = remember { Dial.make(seed).map { if (slow) it.copy(speed = it.speed * 5 / 8) else it } }; val rounds = remember { mutableStateListOf<GameRecord.DialRound>() }; val turn = turns.getOrNull(rounds.size) ?: turns.last()
    var angle by remember { mutableFloatStateOf(0f) }; var from by remember { mutableLongStateOf(0L) }; var news by remember { mutableStateOf<GameRecord.DialRound?>(null) }; val answer = remember { Answer<Unit>() }
    // The mark starts opposite the gap, so there is always half a turn to look first.
    LaunchedEffect(rounds.size) { if (rounds.size < turns.size) { val start = turn.gap + 180; angle = start.toFloat(); delay(500); from = drawn()
        val tap = kotlinx.coroutines.coroutineScope { val spin = launchSpin { ms -> angle = (start + turn.speed * (ms - from) / 1000f) % 360 }; val a = answer.listen(30_000); spin.cancel(); a }
        val at = (start + turn.speed * ((tap?.second ?: from) - from) / 1000.0) % 360; angle = at.toFloat(); val r = GameRecord.DialRound(turn, at); news = r; delay(800); news = null; rounds += r; if (rounds.size == turns.size) onDone(GameRecord.DialGame(rounds.toList())) } }
    GameFrame(rounds.size, turns.size, tr(R.string.game_dial_hint), info = tr(R.string.game_dial_hits, rounds.count { it.hit })) {
        val ring = App.colors.outline; val gap = App.colors.accent; val mark = App.colors.ink
        TapArea(tr(R.string.game_tap_now), Modifier.fillMaxWidth(), height = 330.dp, onTap = { answer.give(Unit, it) }) {
            Canvas(Modifier.size(280.dp)) { val pen = 22.dp.toPx(); val box = Size(size.width - pen, size.height - pen); val o = Offset(pen / 2, pen / 2); drawArc(ring, 0f, 360f, false, o, box, style = Stroke(pen)); drawArc(gap, turn.gap - turn.width / 2f - 90, turn.width.toFloat(), false, o, box, style = Stroke(pen))
                val a = Math.toRadians(angle.toDouble() - 90); val r = box.width / 2; val c = Offset(size.width / 2, size.height / 2); val d = Offset(Math.cos(a).toFloat(), Math.sin(a).toFloat()); drawLine(mark, c + d * (r - pen * .9f), c + d * (r + pen * .5f), 5.dp.toPx(), StrokeCap.Round) }
            Happened(news?.let { if (it.hit) tr(R.string.game_dial_hit) else if (it.off > 0) tr(R.string.game_dial_late) else tr(R.string.game_dial_early) }, news?.hit)
        }
    }
}
private fun kotlinx.coroutines.CoroutineScope.launchSpin(onFrame: (Long) -> Unit) = this.launch { while (true) withFrameNanos { onFrame(it / 1_000_000) } }
