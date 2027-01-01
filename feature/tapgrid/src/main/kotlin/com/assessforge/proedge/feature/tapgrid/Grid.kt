package com.assessforge.proedge.feature.tapgrid

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AppColors
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import id.psychotez.tapgrid.COLS
import id.psychotez.tapgrid.GridMetrics
import id.psychotez.tapgrid.ROWS
import id.psychotez.tapgrid.isTarget

internal enum class TileMark { FOUND, MISSED, WRONG, NONE }

/** 60 tiles that are always on the screen, so nothing here is lazy. [on] is read inside each tile, which keeps a tap to one tile. */
@Composable
internal fun Grid(numbers: List<Int>, metrics: GridMetrics, on: (Int) -> Boolean, review: Boolean, modifier: Modifier = Modifier, onCancel: (Int, Long) -> Unit = { _, _ -> }, onToggle: (Int, Long, Long) -> Unit) {
    val (tile, gap) = with(LocalDensity.current) { metrics.tilePx.toDp() to metrics.gapPx.toDp() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) { for (row in 0 until ROWS) Row(horizontalArrangement = Arrangement.spacedBy(gap)) { for (col in 0 until COLS) { val i = row * COLS + col; Tile(numbers[i], i, tile, { on(i) }, review, onCancel, onToggle) } } }
}

@Composable
private fun Tile(number: Int, at: Int, tile: Dp, on: () -> Boolean, review: Boolean, onCancel: (Int, Long) -> Unit, onToggle: (Int, Long, Long) -> Unit) {
    var pressed by remember { mutableStateOf(false) }; val toggle by rememberUpdatedState(onToggle); val cancel by rememberUpdatedState(onCancel); val selected = on(); val colors = App.colors
    val mark = if (!review) TileMark.NONE else if (isTarget(number)) (if (selected) TileMark.FOUND else TileMark.MISSED) else if (selected) TileMark.WRONG else TileMark.NONE
    val name = tr(R.string.grid_tile, number, at / COLS + 1, at % COLS + 1).toString()
    val spoken = when (mark) { TileMark.FOUND -> tr(R.string.grid_found_tile); TileMark.MISSED -> tr(R.string.grid_missed_tile); TileMark.WRONG -> tr(R.string.grid_wrong_tile); TileMark.NONE -> null }?.toString()
    val size = with(LocalDensity.current) { minOf(20.dp.toPx() * fontScale, tile.toPx() / 2).toSp() }
    Box(
        Modifier.size(tile).then(if (review) Modifier else Modifier.pointerInput(at) {
            awaitEachGesture {
                val down = awaitFirstDown(); pressed = true; val up = waitForUpOrCancellation(); pressed = false
                if (up != null) { up.consume(); toggle(at, down.uptimeMillis, up.uptimeMillis) } else cancel(at, down.uptimeMillis)
            }
        }).clearAndSetSemantics {
            contentDescription = name
            if (review) spoken?.let { stateDescription = it } else { role = Role.Checkbox; toggleableState = ToggleableState(selected); onClick { val t = SystemClock.uptimeMillis(); toggle(at, t, t); true } }
        }.drawBehind { tile(colors, selected && !review, pressed, mark) },
        contentAlignment = Alignment.Center,
    ) { Text("$number", color = if (selected && !review) colors.onAccent else colors.ink, fontSize = size, lineHeight = size, fontWeight = if (selected && !review) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.bodyLarge.tabular()) }
}

private fun DrawScope.tile(c: AppColors, selected: Boolean, pressed: Boolean, mark: TileMark) {
    val width = when { mark != TileMark.NONE -> 3.dp; selected || pressed -> 2.dp; else -> 1.dp }.toPx(); val round = CornerRadius(8.dp.toPx())
    val line: Color = when { mark == TileMark.WRONG -> c.bad; mark != TileMark.NONE -> c.good; selected -> c.ink; pressed -> c.accent; else -> c.outline }
    drawRoundRect(if (selected) c.accent else c.surface, cornerRadius = round)
    drawRoundRect(line, Offset(width / 2, width / 2), Size(size.width - width, size.height - width), round, Stroke(width, pathEffect = if (mark == TileMark.MISSED) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null))
    // The sign in the corner says the same as the colour.
    val s = 9.dp.toPx(); val x = size.width - s - 5.dp.toPx(); val y = 5.dp.toPx(); val pen = 2.dp.toPx()
    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(line, Offset(x + x1 * s, y + y1 * s), Offset(x + x2 * s, y + y2 * s), pen, StrokeCap.Round)
    when (mark) { TileMark.FOUND -> { stroke(0f, .5f, .35f, .85f); stroke(.35f, .85f, 1f, .1f) }; TileMark.MISSED -> stroke(0f, .5f, 1f, .5f); TileMark.WRONG -> { stroke(.1f, .1f, .9f, .9f); stroke(.9f, .1f, .1f, .9f) }; TileMark.NONE -> Unit }
}
