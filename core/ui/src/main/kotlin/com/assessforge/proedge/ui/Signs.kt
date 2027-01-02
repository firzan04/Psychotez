package com.assessforge.proedge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.psychotez.board.Sign
import kotlin.math.cos
import kotlin.math.sin

/** The outline of a sign in a box from -0.5 to 0.5. Fonts draw these signs at different sizes, so the app draws them itself. */
private val PATHS: Map<Sign, Path> = Sign.entries.associateWith { sign ->
    fun round(points: List<Pair<Double, Double>>) = Path().apply { points.forEachIndexed { i, (r, degrees) -> val a = Math.toRadians(degrees - 90); val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
    fun lines(vararg l: FloatArray) = Path().apply { for ((a, b, c, d) in l.map { it.toList() }) { moveTo(a, b); lineTo(c, d) } }
    fun circle(r: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, r)) }
    when (sign) {
        Sign.SQUARE -> Path().apply { addRect(androidx.compose.ui.geometry.Rect(-0.36f, -0.36f, 0.36f, 0.36f)) }
        Sign.TRIANGLE -> round(List(3) { 0.48 to it * 120.0 })
        Sign.CIRCLE -> circle(0.40f)
        Sign.DOT -> circle(0.20f)
        Sign.STAR -> round(List(10) { (if (it % 2 == 0) 0.48 else 0.20) to it * 36.0 })
        Sign.DIAMOND -> round(listOf(0.48 to 0.0, 0.32 to 90.0, 0.48 to 180.0, 0.32 to 270.0))
        Sign.DAGGER -> lines(floatArrayOf(0f, -0.45f, 0f, 0.45f), floatArrayOf(-0.24f, -0.17f, 0.24f, -0.17f))
        Sign.ASTERISK -> Path().apply { for (d in listOf(0.0, 60.0, 120.0)) { val a = Math.toRadians(d - 90); val x = (0.42 * cos(a)).toFloat(); val y = (0.42 * sin(a)).toFloat(); moveTo(-x, -y); lineTo(x, y) } }
        Sign.BARS -> lines(floatArrayOf(-0.36f, -0.22f, 0.36f, -0.22f), floatArrayOf(-0.36f, 0f, 0.36f, 0f), floatArrayOf(-0.36f, 0.22f, 0.36f, 0.22f))
    }
}

/** @param box the width of the square that the sign fills */
fun DrawScope.drawSign(sign: Sign, center: Offset, box: Float, color: Color) {
    val thick = if (sign == Sign.DAGGER || sign == Sign.ASTERISK || sign == Sign.BARS) 1.6f else 1f
    translate(center.x, center.y) { scale(box, Offset.Zero) { if (sign == Sign.DOT) drawPath(PATHS.getValue(sign), color) else drawPath(PATHS.getValue(sign), color, style = Stroke(thick / 15f, join = StrokeJoin.Round, cap = StrokeCap.Butt)) } }
}

/** Without a description for TalkBack. The place that uses it says what it is. */
@Composable
fun SignView(sign: Sign, modifier: Modifier = Modifier, size: Dp = 30.dp, color: Color = App.colors.ink) {
    val shown = remember(sign) { sign }
    Canvas(modifier.size(size)) { drawSign(shown, center, this.size.minDimension, color) }
}

/** The name of a sign in the language of the app. */
val Sign.label: Int get() = when (this) {
    Sign.SQUARE -> R.string.sign_square; Sign.TRIANGLE -> R.string.sign_triangle; Sign.CIRCLE -> R.string.sign_circle; Sign.DOT -> R.string.sign_dot; Sign.STAR -> R.string.sign_star
    Sign.DIAMOND -> R.string.sign_diamond; Sign.DAGGER -> R.string.sign_dagger; Sign.ASTERISK -> R.string.sign_asterisk; Sign.BARS -> R.string.sign_bars
}
