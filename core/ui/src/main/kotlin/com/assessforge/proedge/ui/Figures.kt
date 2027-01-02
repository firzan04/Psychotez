package com.assessforge.proedge.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import id.psychotez.content.model.VectorFigure
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A drawing or picture of a question, ready for the screen. */
sealed interface LoadedFigure {
    val width: Float
    val height: Float
    /** Strokes of a drawing, in points. */
    class Vector(val figure: VectorFigure) : LoadedFigure { override val width get() = figure.w; override val height get() = figure.h; internal val paths = figure.ops.map { op -> if (op.t == null) PathParser().parsePathString(op.d).toPath() else Path() } }
    /** A piece of a page, [width] and [height] in points. */
    class Picture(val image: ImageBitmap, override val width: Float, override val height: Float) : LoadedFigure
}

/** Finds figures by their hash. The question database gives one, and so do the previews. */
@Stable
fun interface FigureSource { suspend fun figure(sha256: String): LoadedFigure? }

val LocalFigures = staticCompositionLocalOf { FigureSource { null } }

suspend fun loadPicture(file: File, width: Float, height: Float): LoadedFigure? = withContext(Dispatchers.IO) {
    BitmapFactory.decodeFile(file.path)?.let { LoadedFigure.Picture(it.asImageBitmap(), width, height) }
}

/**
 * Shows a figure as large as [largest] allows. One point becomes at least one dp, so that small print stays readable.
 * @param grow how many dp a point may take. Without it a small drawing grows more than a large one, which would fill the screen
 */
@Composable
fun FigureView(sha256: String, description: String, modifier: Modifier = Modifier, largest: Dp = 420.dp, grow: Float? = null) {
    val source = LocalFigures.current
    val loaded by produceState<LoadedFigure?>(null, sha256, source) { value = source.figure(sha256) }
    val figure = loaded
    BoxWithConstraints(modifier) {
        if (figure == null) { Box(Modifier.width(48.dp).aspectRatio(1f)); return@BoxWithConstraints }
        val width = min(min(maxWidth, largest), (figure.width * (grow ?: (HIGHEST / figure.height).coerceIn(1.6f, 2.4f))).dp)
        val place = Modifier.width(width).aspectRatio((figure.width / figure.height).coerceIn(0.05f, 20f)).semantics { contentDescription = description }
        when (figure) {
            is LoadedFigure.Picture -> Image(figure.image, contentDescription = null, place, contentScale = ContentScale.Fit)
            is LoadedFigure.Vector -> VectorView(figure, place)
        }
    }
}

private const val HIGHEST = 260f

/** Black becomes the text colour and white the ground, so that a drawing also works at night. Other colours stay. */
@Composable
private fun VectorView(figure: LoadedFigure.Vector, modifier: Modifier) {
    val ink = App.colors.ink; val ground = App.colors.surface
    val measurer = rememberTextMeasurer()
    fun color(code: String?): Color? = when (code) { null -> null; "000000" -> ink; "FFFFFF" -> ground; else -> Color(0xFF000000 or code.toLong(16)) }
    val colors = remember(figure, ink, ground) { figure.figure.ops.map { color(it.f) to color(it.s) } }
    Canvas(
        modifier.drawWithCache {
            val scale = size.width / figure.width
            val strokes = figure.figure.ops.map { op -> Stroke(op.sw.coerceAtLeast(0.4f), pathEffect = if (op.da.size >= 2) PathEffect.dashPathEffect(floatArrayOf(op.da[0], op.da[1].coerceAtLeast(0.1f))) else null) }
            // Letters are measured in pixels here, whatever text size the phone uses, because they belong to the drawing.
            val letters = figure.figure.ops.map { op -> op.t?.let { measurer.measure(it, TextStyle(fontSize = TextUnit(op.ts * scale / density / fontScale, TextUnitType.Sp))) } }
            val spots = figure.figure.ops.map { op -> if (op.t == null) Offset.Zero else op.d.drop(1).trim().split(' ', ',').filter { it.isNotEmpty() }.let { (x, y) -> Offset(x.toFloat() * scale, y.toFloat() * scale) } }
            onDrawBehind {
                scale(scale, Offset.Zero) {
                    figure.figure.ops.forEachIndexed { i, op ->
                        if (op.t != null) return@forEachIndexed
                        val (fill, line) = colors[i]
                        fill?.let { drawPath(figure.paths[i], it) }
                        line?.let { drawPath(figure.paths[i], it, style = strokes[i]) }
                    }
                }
                letters.forEachIndexed { i, text -> if (text != null) drawText(text, colors[i].first ?: ink, spots[i] - Offset(0f, text.firstBaseline)) }
            }
        },
    ) {}
}
