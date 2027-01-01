package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.tr

/** A field of a board that can be tapped. [spoken] is what TalkBack says instead of the drawing. */
@Composable
fun BoardCell(
    spoken: CharSequence, modifier: Modifier = Modifier, mark: Mark = Mark.NONE, open: Boolean = true, fill: Color = App.colors.surface, shape: Shape = RoundedCornerShape(8.dp),
    selected: Boolean = mark == Mark.CHOSEN, border: BorderStroke? = null, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit,
) {
    val word = mark.word?.let { tr(it).toString() }; val line = border ?: BorderStroke(if (mark == Mark.NONE) 1.dp else 3.dp, mark.color()); val dashed = mark == Mark.MISSED; val color = mark.color()
    Box(
        modifier.clip(shape).background(fill).then(if (dashed) Modifier.dashed(color, 3.dp) else Modifier.border(line, shape))
            .clickable(open, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = spoken.toString(); this.selected = selected; if (word != null) stateDescription = word },
        contentAlignment = Alignment.Center,
    ) {
        content()
        mark.icon?.let { Icon(painterResource(it), null, Modifier.align(Alignment.TopEnd).size(18.dp), tint = color) }
    }
}

fun Modifier.dashed(color: Color, width: Dp, corner: Dp = 8.dp) = drawBehind {
    val w = width.toPx(); drawRoundRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(corner.toPx()), Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * w, 2 * w))))
}

/** A size of text that does not follow the text setting, for marks inside a drawing. */
@Composable
fun fixed(height: Dp): TextUnit = with(LocalDensity.current) { height.toSp() }

/** A round number on a drawing. */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = App.colors.accent, onColor: Color = App.colors.onAccent) = Box(modifier.size(22.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
    Text(text, color = onColor, fontWeight = FontWeight.Bold, fontSize = fixed(13.dp), lineHeight = fixed(14.dp))
}
