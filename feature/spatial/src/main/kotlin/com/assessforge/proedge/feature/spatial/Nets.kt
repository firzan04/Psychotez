package com.assessforge.proedge.feature.spatial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AppColors
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SignView
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.drawSign
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.question.Badge
import com.assessforge.proedge.ui.question.BoardCell
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.fixed
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.board.CubeBoard
import id.psychotez.board.CubeTask
import id.psychotez.board.FaceBoard
import id.psychotez.board.FacePairs
import id.psychotez.board.NetTask
import id.psychotez.board.PairsBoard
import id.psychotez.board.Picked
import id.psychotez.board.Sign
import id.psychotez.spatial.CubeView
import id.psychotez.spatial.foldPose
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

/** The net as squares that can be tapped. */
@Composable
private fun Net(task: NetTask, most: Dp, open: Boolean, mark: (Int) -> Mark, border: @Composable (Int) -> BorderStroke? = { null }, badge: (Int) -> String? = { null }, selected: (Int) -> Boolean = { false }, onTap: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    val columns = task.cells.maxOf { it.col } + 1; val rows = task.cells.maxOf { it.row } + 1; val square = minOf(maxWidth / columns, most)
    Column { for (r in 0 until rows) Row { for (c in 0 until columns) {
        val at = task.cells.indexOfFirst { it.row == r && it.col == c }
        if (at < 0) Box(Modifier.size(square)) else {
            val pair = badge(at); val name = tr(task.signs[at].label); val spoken = tr(R.string.spa_face, name, r + 1, c + 1).toString() + (pair?.let { ", " + tr(R.string.spa_face_pair, it) } ?: "") + if (at == task.given) ", " + tr(R.string.spa_face_given) else ""
            BoardCell(spoken, Modifier.size(square), mark(at), open, shape = RoundedCornerShape(2.dp), selected = selected(at), border = border(at), onClick = { onTap(at) }) {
                SignView(task.signs[at], size = square * 0.36f)
                if (pair != null) Badge(pair, Modifier.align(Alignment.TopStart).padding(4.dp))
            }
        }
    } } }
}

class PairsView @Inject constructor() : BoardScreen<NetTask, FacePairs>(PairsBoard) {
    @Composable
    override fun Draw(task: NetTask, state: FacePairs, open: Boolean, review: Boolean, onState: (FacePairs) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fun pairOf(face: Int) = state.pairs.indexOfFirst { face in it }
        Net(task, 88.dp, open, mark = { f -> val p = pairOf(f); if (review && p >= 0) (if (task.opposite(state.pairs[p][0]) == state.pairs[p][1]) Mark.RIGHT else Mark.WRONG) else if (p >= 0 || state.first == f) Mark.CHOSEN else Mark.NONE },
            badge = { f -> pairOf(f).takeIf { it >= 0 }?.let { "${it + 1}" } }, selected = { it == state.first }, onTap = { onState(PairsBoard.tap(state, it)) })
        Muted(tr(R.string.spa_pairs, state.pairs.size))
        state.pairs.forEachIndexed { i, (a, b) ->
            val right = task.opposite(a) == b
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Words("${i + 1}", weight = FontWeight.Bold); SignView(task.signs[a], size = 24.dp); SignView(task.signs[b], size = 24.dp)
                Words("${tr(task.signs[a].label)}, ${tr(task.signs[b].label)}", Modifier.weight(1f))
                if (open) IconAction(UiR.drawable.ic_close, tr(R.string.spa_remove, i + 1)) { onState(FacePairs(state.pairs - listOf(state.pairs[i]), state.first)) }
                else if (review) StatusLine(if (right) UiR.drawable.ic_tick else UiR.drawable.ic_close, if (right) "" else tr(R.string.spa_slip_neighbours), if (right) App.colors.good else App.colors.bad)
            }
        }
        if (review) FoldingCube(task)
    }
}

class FaceView @Inject constructor() : BoardScreen<NetTask, Picked>(FaceBoard) {
    @Composable
    override fun Draw(task: NetTask, state: Picked, open: Boolean, review: Boolean, onState: (Picked) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val ink = App.colors.ink; val right = remember(task) { task.opposite(task.given!!) }
        Net(task, 88.dp, open, mark = { Mark.of(it == state.at, if (review) it == right else null) }, border = { if (it == task.given) BorderStroke(4.dp, ink) else null }, selected = { it == state.at }, onTap = { if (it != task.given) onState(Picked(it)) })
        if (review) { if (state.at >= 0 && state.at != right) StatusLine(UiR.drawable.ic_close, tr(R.string.spa_slip_neighbours), App.colors.bad); FoldingCube(task) }
    }
}

class CubeChoiceView @Inject constructor() : BoardScreen<CubeTask, Picked>(CubeBoard) {
    @Composable
    override fun Draw(task: CubeTask, state: Picked, open: Boolean, review: Boolean, onState: (Picked) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val c = App.colors
        Net(task.net, 56.dp, open = false, mark = { Mark.NONE }, onTap = {})
        for (row in task.views.indices.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            for (i in row) {
                val v = task.views[i]; val faces = listOf(v.top, v.left, v.right).map { tr(task.net.signAt(it).label).toString() }
                BoardCell(tr(R.string.spa_cube_spoken, "${'A' + i}", faces[0], faces[1], faces[2]), Modifier.weight(1f, fill = false).size(150.dp), Mark.of(i == state.at, if (review) i == task.right else null), open, onClick = { onState(Picked(i)) }) {
                    Canvas(Modifier.size(146.dp)) { cube(task.net, v, c) }
                    Text("${'A' + i}", Modifier.align(Alignment.TopStart).padding(8.dp), fontWeight = FontWeight.Bold, fontSize = fixed(15.dp), color = c.ink)
                }
            }
        }
        if (review) { if (state.at >= 0 && state.at != task.right) StatusLine(UiR.drawable.ic_close, tr(if (CubeBoard.wrongOrder(task, state.at)) R.string.spa_slip_cube_order else R.string.spa_slip_opposite), App.colors.bad); FoldingCube(task.net) }
    }
}

private fun shade(c: AppColors, part: Float) = lerp(c.surface, Color.Black, part).let { if (c.dark) lerp(c.surface, Color.White, part) else it }

/** Three faces of a cube around the corner that is nearest to the viewer. */
private fun DrawScope.cube(net: NetTask, view: CubeView, c: AppColors) {
    val s = 64.dp.toPx(); val o = center; val a = Offset(0.866f * s, -0.5f * s); val b = Offset(-0.866f * s, -0.5f * s); val d = Offset(0f, s)
    for ((edge, cell, dark) in listOf(Triple(a to b, view.top, 0f), Triple(b to d, view.left, 0.06f), Triple(a to d, view.right, 0.12f))) {
        val (p, q) = edge; val path = Path().apply { moveTo(o.x, o.y); lineTo(o.x + p.x, o.y + p.y); lineTo(o.x + p.x + q.x, o.y + p.y + q.y); lineTo(o.x + q.x, o.y + q.y); close() }
        drawPath(path, shade(c, dark)); drawPath(path, c.ink, style = Stroke(1.5.dp.toPx())); drawSign(net.signAt(cell), o + (p + q) / 2f, 26.dp.toPx(), c.ink)
    }
}

/** Folds the net into a cube that can be turned by hand or with buttons. */
@Composable
private fun FoldingCube(task: NetTask) = InfoCard {
    var yaw by rememberSaveable { mutableFloatStateOf(30f) }; var pitch by rememberSaveable { mutableFloatStateOf(25f) }; val fold = remember(task) { Animatable(0f) }; val scope = rememberCoroutineScope(); val c = App.colors
    LaunchedEffect(task) { fold.animateTo(1f, tween(1_200)) }
    val net = remember(task) { task.net }; val spoken = tr(R.string.spa_cube_alt).toString()
    Canvas(Modifier.fillMaxWidth().height(230.dp).semantics { contentDescription = spoken }.pointerInput(Unit) { detectDragGestures { change, by -> change.consume(); yaw += by.x.toDp().value * 0.4f; pitch = (pitch + by.y.toDp().value * 0.4f).coerceIn(-80f, 80f) } }) {
        folding(task, foldPose(net, fold.value * PI / 2), yaw * PI / 180, pitch * PI / 180, minOf(size.width, size.height) / 4.6f, c)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconAction(UiR.drawable.ic_back, tr(R.string.spa_turn_left)) { yaw -= 45f }; IconAction(UiR.drawable.ic_next, tr(R.string.spa_turn_right)) { yaw += 45f }
        IconAction(UiR.drawable.ic_up, tr(R.string.spa_turn_up)) { pitch = (pitch - 45f).coerceIn(-80f, 80f) }; IconAction(UiR.drawable.ic_down, tr(R.string.spa_turn_down)) { pitch = (pitch + 45f).coerceIn(-80f, 80f) }
    }
    val amount = tr(R.string.spa_folded, (fold.value * 100).toInt()); Muted(amount)
    Slider(fold.value, { v -> scope.launch { fold.snapTo(v) } }, Modifier.semantics { contentDescription = amount.toString() })
}

private class Seen(val sign: Sign, val corners: List<Offset>, val depth: Double)

private fun DrawScope.folding(task: NetTask, pose: Map<id.psychotez.spatial.Cell, List<DoubleArray>>, yaw: Double, pitch: Double, scale: Float, c: AppColors) {
    val all = pose.values.flatten(); val mid = DoubleArray(3) { k -> all.sumOf { it[k] } / all.size }
    val seen = pose.map { (cell, corners) ->
        val turned = corners.map { p ->
            val x = p[0] - mid[0]; val y = p[1] - mid[1]; val z = p[2] - mid[2]
            val x1 = x * cos(yaw) + z * sin(yaw); val z1 = -x * sin(yaw) + z * cos(yaw)
            doubleArrayOf(x1, y * cos(pitch) - z1 * sin(pitch), y * sin(pitch) + z1 * cos(pitch))
        }
        Seen(task.signAt(cell), turned.map { Offset(center.x + (it[0] * scale).toFloat(), center.y + (it[1] * scale).toFloat()) }, turned.sumOf { it[2] })
    }.sortedBy { it.depth }
    for (f in seen) {
        val (o, e, _, s) = f.corners; val a = e - o; val b = s - o; val outside = a.x * b.y - a.y * b.x > 0
        val path = Path().apply { f.corners.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
        drawPath(path, if (outside) c.surface else shade(c, 0.16f)); drawPath(path, c.ink, style = Stroke(1.5.dp.toPx()))
        if (outside) withTransform({ transform(Matrix().apply { values[0] = a.x; values[1] = a.y; values[4] = b.x; values[5] = b.y; values[12] = o.x; values[13] = o.y }) }) { drawSign(f.sign, Offset(0.5f, 0.5f), 0.42f, c.ink) }
    }
}
