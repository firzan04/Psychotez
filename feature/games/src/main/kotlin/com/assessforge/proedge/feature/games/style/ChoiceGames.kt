package com.assessforge.proedge.feature.games.style

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.sides
import com.assessforge.proedge.ui.tr
import id.psychotez.games.Balloons
import id.psychotez.games.Decks
import id.psychotez.games.Effort
import id.psychotez.games.Energy
import id.psychotez.games.Faces
import id.psychotez.games.Feeling
import id.psychotez.games.GameRecord
import id.psychotez.games.Predict
import id.psychotez.games.StyleGame
import id.psychotez.games.Towers
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Three colours that stay apart for colour-blind eyes as well. Their names are always written beside them. */
internal val GameColours = listOf(Color(0xFF2F7DC8), Color(0xFFE08A1E), Color(0xFF5B8C3A))
internal val ColourNames = listOf(R.string.game_blue, R.string.game_orange, R.string.game_green)

@Composable
internal fun BalloonGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val all = remember { Balloons.make(seed) }; val played = remember { mutableStateListOf<Balloons.Played>() }; var pumps by remember { mutableIntStateOf(0) }; var news by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }; val scope = rememberCoroutineScope()
    val at = played.size; val balloon = all.getOrNull(at) ?: all.last(); val name = tr(ColourNames[balloon.colour])
    fun end(burst: Boolean) { news = (if (burst) 0 else pumps) to !burst; played += Balloons.Played(balloon.colour, pumps, burst); pumps = 0; if (played.size == all.size) onDone(GameRecord.Balloons(played.toList())) else scope.launch { delay(1_200); news = null } }
    GameFrame(at, all.size, tr(R.string.game_balloons_hint), info = tr(R.string.game_coins, played.filter { !it.burst }.sumOf { it.pumps })) {
        val spoken = tr(R.string.game_balloon_spoken, name, pumps).toString()
        Canvas(Modifier.size(260.dp).semantics { contentDescription = spoken }) { val r = (28 + pumps * 1.5f).coerceAtMost(122f).dp.toPx(); val c = Offset(size.width / 2, size.height - 14.dp.toPx() - r); drawCircle(GameColours[balloon.colour], r, c); drawCircle(Color.White.copy(alpha = 0.35f), r * 0.2f, c - Offset(r * 0.35f, r * 0.35f)); drawLine(GameColours[balloon.colour], Offset(c.x, c.y + r), Offset(c.x, size.height), 3.dp.toPx()) }
        Words(tr(R.string.game_balloon_now, name, pumps), weight = FontWeight.SemiBold); Happened(news?.let { (n, good) -> if (good) tr(R.string.game_banked, n) else tr(R.string.game_burst) }, news?.second)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainButton(tr(R.string.game_pump), Modifier.weight(1f)) { if (at < all.size) { news = null; pumps++; if (pumps >= balloon.burstsAt) end(burst = true) } }
            SideButton(tr(R.string.game_bank), Modifier.weight(1f), enabled = pumps > 0) { if (at < all.size) end(burst = false) }
        }
    }
}

@Composable
internal fun SharingGame(seed: Long, onDone: (GameRecord) -> Unit) {
    var send by remember { mutableIntStateOf(5) }; var back by remember { mutableStateOf<Int?>(null) }; val b = back
    GameFrame(0, 0, tr(R.string.game_sharing_hint)) {
        if (b == null) {
            Words(tr(R.string.game_send, send), style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold); Amount(send, 0..10) { send = it }; Muted(tr(R.string.game_triple, send * 3))
            MainButton(tr(R.string.game_send_button), Modifier.fillMaxWidth()) { back = (send * 3 * (25 + Random(seed).nextInt(41)) + 50) / 100 }
        } else { Happened(tr(R.string.game_came_back, b)); Words(tr(R.string.game_you_have, 10 - send + b)); MainButton(tr(R.string.game_go_on), Modifier.fillMaxWidth()) { onDone(GameRecord.Sharing(send, b)) } }
    }
}

@Composable
private fun Amount(value: Int, range: IntRange, onValue: (Int) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { SideButton("\u2212", enabled = value > range.first) { onValue(value - 1) }; Words("$value", Modifier.defaultMinSize(minWidth = 48.dp), align = TextAlign.Center, weight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge); SideButton("+", enabled = value < range.last) { onValue(value + 1) } }

@Composable
internal fun FairnessGame(onDone: (GameRecord) -> Unit) {
    val rounds = remember { mutableStateListOf<GameRecord.FairRound>() }; val (mine, theirs) = if (rounds.isEmpty()) 5 to 10 else 10 to 5
    var moved by remember(rounds.size) { mutableIntStateOf(0) }; var fair by remember(rounds.size) { mutableIntStateOf(0) }
    GameFrame(rounds.size, StyleGame.FAIRNESS.rounds, tr(R.string.game_fairness_hint, mine, theirs)) {
        Words(tr(R.string.game_after_move, mine - moved, theirs + moved), style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold, align = TextAlign.Center)
        Words(if (moved > 0) tr(R.string.game_give, moved) else if (moved < 0) tr(R.string.game_take, -moved) else tr(R.string.game_keep)); Amount(moved, -5..5) { moved = it }
        Words(tr(R.string.game_fair_question), weight = FontWeight.SemiBold, align = TextAlign.Center); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (n in 1..5) Chip("$n", fair == n) { fair = n } }; Muted(tr(R.string.game_fair_scale))
        MainButton(tr(R.string.game_go_on), Modifier.fillMaxWidth(), enabled = fair > 0) { rounds += GameRecord.FairRound(mine, theirs, moved, fair); if (rounds.size == StyleGame.FAIRNESS.rounds) onDone(GameRecord.Fairness(rounds.toList())) }
    }
}

@Composable
internal fun EffortGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val offers = remember { Effort.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.EffortRound>() }; var hard by remember { mutableStateOf<Boolean?>(null) }; var taps by remember { mutableIntStateOf(0) }; var news by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    val offer = offers.getOrNull(rounds.size) ?: offers.last(); val need = if (hard == true) Effort.HARD_TAPS else Effort.EASY_TAPS; val luck = remember { Random(seed * 7 + 1) }
    fun end(done: Boolean) { val h = hard ?: return; val paid = if (done && luck.nextInt(100) < offer.chance) (if (h) offer.hard else offer.easy) else 0; news = paid to done; hard = null; taps = 0; rounds += GameRecord.EffortRound(offer, h, done, paid); if (rounds.size == offers.size) onDone(GameRecord.EffortGame(rounds.toList())) }
    GameFrame(rounds.size, offers.size, tr(R.string.game_effort_hint), info = tr(R.string.game_coins, rounds.sumOf { it.paid })) {
        val h = hard
        if (h == null) {
            Happened(news?.let { (coins, done) -> if (!done) tr(R.string.game_too_slow) else if (coins > 0) tr(R.string.game_paid, coins) else tr(R.string.game_not_paid) }, news?.let { it.first > 0 })
            Words(tr(R.string.game_chance, offer.chance), style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold)
            SideButton(tr(R.string.game_easy, Effort.EASY_TAPS, Effort.EASY_MS / 1000, offer.easy), Modifier.fillMaxWidth()) { news = null; hard = false }
            SideButton(tr(R.string.game_hard, Effort.HARD_TAPS, Effort.HARD_MS / 1000, offer.hard), Modifier.fillMaxWidth()) { news = null; hard = true }
        } else {
            LaunchedEffect(rounds.size, h) { delay(if (h) Effort.HARD_MS else Effort.EASY_MS); end(done = false) }
            TapArea(tr(R.string.game_tap_count, taps, need), Modifier.fillMaxWidth(), height = 220.dp, onTap = { taps++; if (taps >= need) end(done = true) })
        }
    }
}

@Composable
internal fun CardGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val places = remember { Decks.places(seed) }; val draws = remember { mutableStateListOf<Int>() }; var coins by remember { mutableIntStateOf(Decks.START) }; var news by remember { mutableStateOf<Pair<Int, Int>?>(null) }; val all = StyleGame.CARDS.rounds
    GameFrame(draws.size, all, tr(R.string.game_cards_hint), info = tr(R.string.game_coins, coins)) {
        Happened(news?.let { (win, lose) -> if (lose > 0) tr(R.string.game_win_lose, win, lose) else tr(R.string.game_win, win) }, news?.let { it.first >= it.second })
        for (row in listOf(listOf(0, 1), listOf(2, 3))) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (place in row) {
            val name = tr(R.string.game_deck, "ABCD"[place].toString())
            Surface(Modifier.weight(1f).height(120.dp).clickable(draws.size < all, role = Role.Button) { val deck = places[place]; val (win, lose) = Decks.draw(deck, draws.count { it == deck }, seed); draws += deck; coins += win - lose; news = win to lose; if (draws.size == all) onDone(GameRecord.Cards(draws.toList(), coins)) }, RoundedCornerShape(12.dp), color = App.colors.surface, border = BorderStroke(2.dp, App.colors.accent)) { Box(contentAlignment = Alignment.Center) { Words(name, style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold) } }
        } }
    }
}

@Composable
internal fun EnergyGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val means = remember { Energy.means(seed) }; val picks = remember { mutableStateListOf<Int>() }; val gains = remember { mutableStateListOf<Int>() }; val all = StyleGame.ENERGY.rounds
    GameFrame(picks.size, all, tr(R.string.game_energy_hint), info = tr(R.string.game_energy_total, gains.sum())) {
        Happened(gains.lastOrNull()?.let { tr(R.string.game_energy_gain, it) })
        for (row in listOf(listOf(0, 1), listOf(2, 3))) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (g in row) {
            val last = picks.lastIndexOf(g).takeIf { it >= 0 }?.let { gains[it] }
            Surface(Modifier.weight(1f).clickable(picks.size < all, role = Role.Button) { picks += g; gains += Energy.gain(means, g, picks.size, seed); if (picks.size == all) onDone(GameRecord.EnergyGame(means, picks.toList(), gains.toList())) }, RoundedCornerShape(12.dp), color = App.colors.surface, border = BorderStroke(2.dp, App.colors.accent)) {
                Column(Modifier.defaultMinSize(minHeight = 110.dp).padding(12.dp), Arrangement.Center, Alignment.CenterHorizontally) { Words(tr(R.string.game_generator, g + 1), weight = FontWeight.Bold, align = TextAlign.Center); Muted(if (last == null) tr(R.string.game_not_tried) else tr(R.string.game_last_gain, last)) }
            }
        } }
    }
}

@Composable
internal fun TowerGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val problems = remember { Towers.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.TowerRound>() }; val problem = problems.getOrNull(rounds.size) ?: problems.last()
    var pegs by remember(rounds.size) { mutableStateOf(problem.start) }; var moves by remember(rounds.size) { mutableIntStateOf(0) }; var from by remember(rounds.size) { mutableStateOf<Int?>(null) }; var full by remember { mutableStateOf(false) }
    val begun = remember(rounds.size) { android.os.SystemClock.uptimeMillis() }; var first by remember(rounds.size) { mutableStateOf<Long?>(null) }
    fun end(solved: Boolean) { rounds += GameRecord.TowerRound(problem.best, moves, solved, first ?: 0); if (rounds.size == problems.size) onDone(GameRecord.TowerGame(rounds.toList())) }
    fun tap(peg: Int) { full = false; val f = from; if (f == null) { if (pegs.pegs[peg].isNotEmpty()) from = peg } else if (f == peg) from = null else { val next = pegs.move(f, peg); from = null; if (next == null) full = true else { if (first == null) first = android.os.SystemClock.uptimeMillis() - begun; pegs = next; moves++; if (next == problem.goal) end(solved = true) } } }
    GameFrame(rounds.size, problems.size, tr(R.string.game_towers_hint), info = tr(R.string.game_moves, moves, problem.best)) {
        Words(tr(R.string.game_goal), weight = FontWeight.SemiBold); Pegs(problem.goal, null, 0.6f, null)
        Words(tr(R.string.game_yours), weight = FontWeight.SemiBold); Pegs(pegs, from, 1f, ::tap); Happened(if (full) tr(R.string.game_peg_full) else null)
        SideButton(tr(R.string.game_skip_this), Modifier.fillMaxWidth()) { end(solved = false) }
    }
}

@Composable
private fun Pegs(p: Towers.Pegs, from: Int?, scale: Float, onPeg: ((Int) -> Unit)?) = Row(Modifier.fillMaxWidth(scale), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val ink = App.colors.ink; val frame = App.colors.outline; val accent = App.colors.accent; val letters = listOf("1", "2", "3")
    for (peg in 0..2) {
        val discs = p.pegs[peg]; val names = discs.reversed().map { tr(ColourNames[it]).toString() }.joinToString(", "); val spoken = tr(R.string.game_peg_spoken, peg + 1, Towers.ROOM[peg], names.ifEmpty { tr(R.string.game_peg_empty).toString() }).toString()
        Surface(Modifier.weight(1f).height(150.dp * scale).then(if (onPeg != null) Modifier.clickable(role = Role.Button) { onPeg(peg) } else Modifier).semantics(mergeDescendants = true) { contentDescription = spoken; if (onPeg != null) selected = from == peg }, RoundedCornerShape(8.dp), color = App.colors.surface, border = BorderStroke(if (from == peg) 3.dp else 1.dp, if (from == peg) accent else frame)) {
            val measure = androidx.compose.ui.text.rememberTextMeasurer(); val style = MaterialTheme.typography.bodyMedium
            Canvas(Modifier.padding(8.dp)) {
                val each = size.height / 3.6f; val top = size.height - Towers.ROOM[peg] * each - each * 0.25f; drawLine(ink, Offset(size.width / 2, top), Offset(size.width / 2, size.height), 4.dp.toPx(), StrokeCap.Round); drawLine(ink, Offset(0f, size.height), Offset(size.width, size.height), 4.dp.toPx())
                discs.forEachIndexed { i, disc -> val up = if (from == peg && i == discs.lastIndex) each * 0.25f else 0f; val at = Offset(size.width * 0.08f, size.height - (i + 1) * each - up); val box = Size(size.width * 0.84f, each * 0.86f); drawRoundRect(GameColours[disc], at, box, CornerRadius(10.dp.toPx())); val t = measure.measure(letters[disc], style.copy(color = Color.White, fontWeight = FontWeight.Bold)); drawText(t, topLeft = at + Offset(box.width / 2 - t.size.width / 2, box.height / 2 - t.size.height / 2)) }
            }
        }
    }
}

internal val Feeling.label get() = when (this) { Feeling.HAPPY -> R.string.game_happy; Feeling.SAD -> R.string.game_sad; Feeling.ANGRY -> R.string.game_angry; Feeling.AFRAID -> R.string.game_afraid; Feeling.SURPRISED -> R.string.game_surprised; Feeling.DISGUSTED -> R.string.game_disgusted; Feeling.CALM -> R.string.game_calm }
private val Feeling.story get() = when (this) { Feeling.HAPPY -> R.string.game_story_happy; Feeling.SAD -> R.string.game_story_sad; Feeling.ANGRY -> R.string.game_story_angry; Feeling.AFRAID -> R.string.game_story_afraid; Feeling.SURPRISED -> R.string.game_story_surprised; Feeling.DISGUSTED -> R.string.game_story_disgusted; Feeling.CALM -> R.string.game_story_calm }

@Composable
internal fun FaceGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val all = remember { Faces.make(seed) }; val rounds = remember { mutableStateListOf<GameRecord.FaceRound>() }; val face = all.getOrNull(rounds.size) ?: all.last(); var shown by remember { mutableStateOf(0L) }; LaunchedEffect(rounds.size) { shown = drawn() }
    GameFrame(rounds.size, all.size, tr(R.string.game_faces_hint)) {
        FaceDrawing(face.feeling); Words(if (face.story) tr(face.feeling.story) else " ", align = TextAlign.Center)
        for (o in face.options) SideButton(tr(o.label), Modifier.fillMaxWidth()) { if (rounds.size < all.size) { rounds += GameRecord.FaceRound(face, o, android.os.SystemClock.uptimeMillis() - shown); if (rounds.size == all.size) onDone(GameRecord.FaceGame(rounds.toList())) } }
    }
}

/** A face made of a few lines. It is not a picture of anybody. */
@Composable
internal fun FaceDrawing(feeling: Feeling, modifier: Modifier = Modifier.size(200.dp)) { val ink = Color(0xFF3B2A1E); val skin = Color(0xFFF2C79A); val spoken = tr(R.string.game_face).toString(); Canvas(modifier.semantics { contentDescription = spoken }) { face(feeling, skin, ink) } }

private fun DrawScope.face(f: Feeling, skin: Color, ink: Color) {
    fun p(x: Float, y: Float) = Offset(x * size.width, y * size.width)
    val w = size.width; val pen = Stroke(w * 0.022f, cap = StrokeCap.Round)
    fun curve(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float, close: Boolean = false) { val path = Path().apply { moveTo(x1 * w, y1 * w); quadraticTo(cx * w, cy * w, x2 * w, y2 * w); if (close) close() }; if (close) drawPath(path, ink) else drawPath(path, ink, style = pen) }
    drawCircle(skin, w * 0.46f, p(.5f, .5f)); drawCircle(ink, w * 0.46f, p(.5f, .5f), style = Stroke(w * 0.012f))
    // Eyes: the size of the white tells fear and surprise, a narrow slit tells disgust and anger.
    val open = when (f) { Feeling.SURPRISED -> .075f; Feeling.AFRAID -> .068f; Feeling.ANGRY -> .04f; Feeling.DISGUSTED -> .028f; Feeling.SAD -> .042f; Feeling.CALM -> .036f; Feeling.HAPPY -> .04f }
    for (side in listOf(-1, 1)) { val x = .5f + side * .17f; fun s(dx: Float) = x + side * dx
        if (f == Feeling.HAPPY) curve(x - .06f, .45f, x, .38f, x + .06f, .45f) else { drawOval(Color.White, Offset((x - .06f) * w, (.43f - open) * w), Size(.12f * w, 2 * open * w)); drawOval(ink, Offset((x - .06f) * w, (.43f - open) * w), Size(.12f * w, 2 * open * w), style = Stroke(w * .01f)); drawCircle(ink, minOf(.028f, open) * w, p(x, .43f)) }
        // Brows, from the middle of the face outwards.
        when (f) { Feeling.ANGRY -> curve(s(-.10f), .36f, s(-.02f), .31f, s(.09f), .27f); Feeling.SAD -> curve(s(-.10f), .27f, s(0f), .29f, s(.09f), .35f); Feeling.AFRAID -> curve(s(-.10f), .25f, s(0f), .26f, s(.09f), .31f); Feeling.SURPRISED -> curve(s(-.09f), .28f, s(0f), .19f, s(.09f), .28f); Feeling.DISGUSTED -> curve(s(-.10f), .37f, s(0f), .33f, s(.09f), .34f); else -> curve(s(-.08f), .33f, s(0f), .29f, s(.08f), .33f) }
    }
    when (f) {
        Feeling.HAPPY -> curve(.3f, .62f, .5f, .9f, .7f, .62f, close = true); Feeling.SAD -> curve(.36f, .76f, .5f, .63f, .64f, .76f); Feeling.CALM -> curve(.38f, .69f, .5f, .74f, .62f, .69f)
        Feeling.ANGRY -> { curve(.36f, .74f, .5f, .67f, .64f, .74f); drawLine(ink, p(.36f, .74f), p(.64f, .74f), w * .022f, StrokeCap.Round); drawLine(ink, p(.48f, .33f), p(.47f, .38f), w * .012f); drawLine(ink, p(.52f, .33f), p(.53f, .38f), w * .012f) }
        Feeling.AFRAID -> { val path = Path().apply { moveTo(.36f * w, .74f * w); quadraticTo(.43f * w, .66f * w, .5f * w, .69f * w); quadraticTo(.57f * w, .66f * w, .64f * w, .74f * w); quadraticTo(.5f * w, .78f * w, .36f * w, .74f * w); close() }; drawPath(path, Color.White); drawPath(path, ink, style = pen) }
        Feeling.SURPRISED -> drawOval(ink, Offset(.43f * w, .63f * w), Size(.14f * w, .18f * w))
        Feeling.DISGUSTED -> { curve(.36f, .70f, .48f, .64f, .64f, .75f); for (side in listOf(-1, 1)) drawLine(ink, p(.5f + side * .03f, .48f), p(.5f + side * .07f, .53f), w * .014f, StrokeCap.Round); curve(.44f, .60f, .5f, .57f, .56f, .60f) }
    }
}

@Composable
internal fun PredictGame(seed: Long, onDone: (GameRecord) -> Unit) {
    val days = remember { Predict.make(seed) }; val said = remember { mutableStateListOf<Boolean>() }; var show by remember { mutableStateOf(false) }; val at = if (show) said.size - 1 else said.size; val day = days.getOrNull(at) ?: days.last()
    LaunchedEffect(said.size) { if (said.isNotEmpty()) { show = true; delay(900); show = false; if (said.size == days.size) onDone(GameRecord.PredictGame(days, said.toList())) } }
    GameFrame(at, days.size, tr(R.string.game_predict_hint)) {
        val name = tr(if (day.sign == 0) R.string.game_sign_star else R.string.game_sign_wave).toString(); val ink = App.colors.accent
        Canvas(Modifier.size(140.dp).semantics { contentDescription = name }) { val w = size.width; if (day.sign == 0) { val star = Path().apply { for (i in 0 until 10) { val a = Math.PI * i / 5 - Math.PI / 2; val r = if (i % 2 == 0) .46f else .19f; val x = w / 2 + (Math.cos(a) * r * w).toFloat(); val y = w / 2 + (Math.sin(a) * r * w).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }; drawPath(star, ink) } else for (k in 0..2) drawPath(Path().apply { val y = w * (.3f + .2f * k); moveTo(w * .1f, y); cubicTo(w * .3f, y - w * .18f, w * .35f, y + w * .18f, w * .5f, y); cubicTo(w * .65f, y - w * .18f, w * .7f, y + w * .18f, w * .9f, y) }, ink, style = Stroke(w * .06f, cap = StrokeCap.Round)) }
        Words(name, weight = FontWeight.SemiBold)
        Happened(if (show) tr(if (day.sun) R.string.game_was_sun else R.string.game_was_rain) else null, if (show) said.last() == day.sun else null)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((sun, text) in sides(true to R.string.game_sun, false to R.string.game_rain)) SideButton(tr(text), Modifier.weight(1f), enabled = !show && said.size < days.size) { show = true; said += sun } }
    }
}
