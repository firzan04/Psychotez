package com.assessforge.proedge.feature.spatial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.question.BoardCell
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.fixed
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.board.Marked
import id.psychotez.board.TilesBoard
import id.psychotez.spatial.FIGURES
import id.psychotez.spatial.P
import id.psychotez.spatial.RotationItem
import id.psychotez.spatial.Tile
import id.psychotez.spatial.transform
import javax.inject.Inject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A figure around its own middle. Its farthest point is 1 away from there, so every angle fits and all tiles have the same scale. */
private fun centred(name: String): List<P> {
    val f = FIGURES.getValue(name); val x = (f.minOf { it.x } + f.maxOf { it.x }) / 2; val y = (f.minOf { it.y } + f.maxOf { it.y }) / 2
    val far = f.maxOf { hypot(it.x - x, it.y - y) }
    return f.map { P((it.x - x) / far, (it.y - y) / far) }
}

private fun path(points: List<P>) = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x.toFloat(), p.y.toFloat()) else lineTo(p.x.toFloat(), p.y.toFloat()) } }

/** The line with its dot at the start and its arrow at the end. */
private fun DrawScope.figure(points: List<P>, path: Path, center: Offset, radius: Float, width: Float, color: Color) {
    translate(center.x, center.y) { scale(radius, Offset.Zero) { drawPath(path, color, style = Stroke(width / radius, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
    fun at(p: P) = Offset(center.x + (p.x * radius).toFloat(), center.y + (p.y * radius).toFloat())
    drawCircle(color, 2 * width, at(points.first()))
    val tip = at(points.last()); val from = at(points[points.size - 2]); val a = atan2(tip.y - from.y, tip.x - from.x); val long = 4.5f * width
    for (side in listOf(-0.5f, 0.5f)) drawLine(color, tip, Offset(tip.x - long * cos(a + side), tip.y - long * sin(a + side)), width, StrokeCap.Round)
}

@Composable
private fun TileFigure(tile: Tile, color: Color, modifier: Modifier = Modifier) {
    val points = remember(tile) { transform(centred(tile.figure), tile.degrees.toDouble(), tile.mirrored) }; val path = remember(points) { path(points) }
    Canvas(modifier) { figure(points, path, Offset(size.width / 2, size.height * 0.58f), size.width * 0.32f, 2.dp.toPx(), color) }
}

class TilesView @Inject constructor() : BoardScreen<RotationItem, Marked>(TilesBoard) {
    @Composable
    override fun Draw(task: RotationItem, state: Marked, open: Boolean, review: Boolean, onState: (Marked) -> Unit) {
        var full by remember { mutableStateOf(false) }; var shown by rememberSaveable { mutableStateOf<Int?>(null) }; val haptics = LocalHapticFeedback.current
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val reference = tr(R.string.spa_reference).toString(); val ink = App.colors.ink
            val points = remember(task) { centred(task.reference) }; val path = remember(points) { path(points) }
            InfoCard { Canvas(Modifier.fillMaxWidth().height(112.dp).clearAndSetSemantics { contentDescription = reference }) { figure(points, path, center, minOf(56.dp.toPx(), size.height / 2), 3.dp.toPx(), ink) } }
            val count = tr(R.string.spa_selected, state.tiles.size, task.key.size)
            if (full) WarningLine(tr(R.string.spa_clear_one, state.tiles.size, task.key.size)) else Muted(count)
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val tile: Dp = minOf((maxWidth - 32.dp) / 5, 88.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in task.tiles.indices.chunked(5)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in row) {
                            val mark = Mark.of(i in state.tiles, if (review) i in task.key else null)
                            BoardCell(tr(R.string.spa_tile, i + 1), Modifier.size(tile), mark, open || review, onClick = {
                                if (!open) shown = i else { val next = TilesBoard.tap(task, state, i); full = next == null; if (next == null) haptics.performHapticFeedback(HapticFeedbackType.Reject) else onState(next) }
                            }) {
                                TileFigure(task.tiles[i], App.colors.ink, Modifier.fillMaxSize())
                                Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 4.dp), color = if (mark == Mark.CHOSEN) App.colors.accent else App.colors.inkSoft, fontWeight = if (mark == Mark.CHOSEN) FontWeight.Bold else null, fontSize = fixed(12.dp), lineHeight = fixed(13.dp))
                            }
                        }
                    }
                }
            }
            if (review) { Muted(tr(R.string.spa_tap_to_compare)); shown?.let { Compare(task, it) } }
        }
    }
}

/** Turns a copy of the reference onto a tile. It covers the tile exactly when the tile is right. */
@Composable
private fun Compare(task: RotationItem, at: Int) = InfoCard {
    val tile = task.tiles[at]; val turn = remember(at) { Animatable(0f) }
    LaunchedEffect(at) { turn.animateTo(tile.degrees.toFloat(), tween(600)) }
    val slip = remember(task, at) { TilesBoard.slip(task, at) }; val color = if (slip == null) App.colors.good else App.colors.bad; val below = App.colors.inkSoft
    val own = remember(tile) { transform(centred(tile.figure), tile.degrees.toDouble(), tile.mirrored) }; val ownPath = remember(own) { path(own) }; val reference = remember(task) { centred(task.reference) }
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        figure(own, ownPath, center, size.height * 0.42f, 7.dp.toPx(), below.copy(alpha = 0.45f))
        val copy = transform(reference, turn.value.toDouble(), task.askMirror); figure(copy, path(copy), center, size.height * 0.42f, 2.5.dp.toPx(), color)
    }
    val name = tr(R.string.spa_tile, at + 1)
    StatusLine(if (slip == null) UiR.drawable.ic_tick else UiR.drawable.ic_close, "$name: " + tr(when (slip) {
        null -> if (task.askMirror) R.string.spa_is_mirror else R.string.spa_is_turn; TilesBoard.Slip.MIRRORED -> R.string.spa_slip_mirrored; TilesBoard.Slip.TURNED -> R.string.spa_slip_turned; TilesBoard.Slip.OTHER_FIGURE -> R.string.spa_slip_other
    }), color)
}
