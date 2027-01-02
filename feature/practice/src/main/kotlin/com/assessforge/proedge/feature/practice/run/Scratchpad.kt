package com.assessforge.proedge.feature.practice.run

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR

enum class Tool { PEN, MARKER, ERASER }
class Stroke(val tool: Tool, val points: List<Offset>)

private fun DrawScope.stroke(s: Stroke, ink: Color, mark: Color) {
    val width = when (s.tool) { Tool.PEN -> 2.5.dp; Tool.MARKER -> 16.dp; Tool.ERASER -> 24.dp }.toPx()
    if (s.points.size == 1) { drawCircle(if (s.tool == Tool.PEN) ink else mark, width / 2, s.points[0], blendMode = if (s.tool == Tool.ERASER) BlendMode.Clear else BlendMode.SrcOver); return }
    val path = Path().apply { s.points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else { val b = s.points[i - 1]; quadraticTo(b.x, b.y, (b.x + p.x) / 2, (b.y + p.y) / 2) } } }
    drawPath(path, if (s.tool == Tool.PEN) ink else mark, style = androidx.compose.ui.graphics.drawscope.Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = if (s.tool == Tool.ERASER) BlendMode.Clear else BlendMode.SrcOver)
}

/** A clear layer above the question. One finger draws, two fingers scroll the page below. */
@Composable
fun Scratchpad(strokes: List<Stroke>, tool: Tool, below: ScrollState, modifier: Modifier = Modifier, onStrokes: (List<Stroke>) -> Unit) {
    var line by remember { mutableStateOf<List<Offset>>(emptyList()) }; val all by rememberUpdatedState(strokes); val now by rememberUpdatedState(tool); val save by rememberUpdatedState(onStrokes)
    val ink = App.colors.accent; val mark = App.colors.warn.copy(alpha = 0.35f); val spoken = tr(R.string.run_scratchpad).toString()
    Canvas(modifier.fillMaxSize().semantics { contentDescription = spoken }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(); first.consume(); line = listOf(first.position); var two = false
            while (true) {
                val e = awaitPointerEvent(); val down = e.changes.filter { it.pressed }
                if (down.size >= 2) { two = true; line = emptyList(); below.dispatchRawDelta(-down.map { it.position.y - it.previousPosition.y }.average().toFloat()) }
                else if (!two) down.firstOrNull { it.id == first.id }?.let { c -> line = line + c.historical.map { it.position } + c.position }
                e.changes.forEach { it.consume() }
                if (down.isEmpty()) break
            }
            if (!two && line.isNotEmpty()) save(all + Stroke(now, line)); line = emptyList()
        }
    }) { for (s in strokes) stroke(s, ink, mark); if (line.isNotEmpty()) stroke(Stroke(now, line), ink, mark) }
}

@Composable
fun ScratchTools(tool: Tool, strokes: Boolean, onTool: (Tool) -> Unit, onUndo: () -> Unit, onClear: () -> Unit, onClose: () -> Unit) = Surface(color = App.colors.surface) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        for ((t, icon, name) in listOf(Triple(Tool.PEN, UiR.drawable.ic_pen, R.string.run_pen), Triple(Tool.MARKER, UiR.drawable.ic_marker, R.string.run_marker), Triple(Tool.ERASER, UiR.drawable.ic_eraser, R.string.run_eraser)))
            Row(Modifier.background(if (t == tool) App.colors.accent.copy(alpha = 0.2f) else Color.Transparent).semantics { selected = t == tool }) { IconAction(icon, tr(name)) { onTool(t) } }
        IconAction(UiR.drawable.ic_undo, tr(UiR.string.undo), strokes, onUndo); IconAction(UiR.drawable.ic_clear, tr(R.string.run_clear), strokes, onClear)
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)); IconAction(UiR.drawable.ic_close, tr(R.string.run_scratch_close), onClick = onClose)
    }
}
