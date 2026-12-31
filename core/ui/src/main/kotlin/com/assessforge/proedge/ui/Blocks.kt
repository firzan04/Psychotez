package com.assessforge.proedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import id.psychotez.content.model.Block
import id.psychotez.content.model.Run
import java.text.NumberFormat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Bits of [Run.s]. */
private const val BOLD = 1; private const val ITALIC = 2; private const val RAISED = 4; private const val LOWERED = 8; private const val MONO = 16; private const val BLANK = 32

fun List<Run>.annotated(): AnnotatedString = buildAnnotatedString {
    for (run in this@annotated) withStyle(
        SpanStyle(
            fontWeight = if (run.s and BOLD != 0) FontWeight.Bold else null,
            fontStyle = if (run.s and ITALIC != 0) FontStyle.Italic else null,
            fontFamily = if (run.s and MONO != 0) FontFamily.Monospace else null,
            baselineShift = if (run.s and RAISED != 0) BaselineShift.Superscript else if (run.s and LOWERED != 0) BaselineShift.Subscript else null,
            fontSize = if (run.s and (RAISED or LOWERED) != 0) 0.75.em else androidx.compose.ui.unit.TextUnit.Unspecified,
            textDecoration = if (run.s and BLANK != 0) TextDecoration.Underline else null,
        ),
    ) { append(run.t) }
}

/** The text, tables and pictures of a question, an option or an explanation, one below the other. */
@Composable
fun BlockView(blocks: List<Block>, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge, grow: Float = 1.6f): Unit = Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
    for (block in blocks) when (block) {
        is Block.Text -> Text(remember(block) { block.runs.annotated() }, style = style)
        is Block.Table -> TableView(block)
        is Block.Figure -> FigureView(block.asset, block.alt, grow = grow)
        is Block.Drawn -> DrawnView(block)
        is Block.Hold -> BlockView(block.blocks, Modifier.border(1.dp, App.colors.outline, RoundedCornerShape(8.dp)).padding(12.dp), style)
    }
}

/** A table that scrolls sideways when it is wider than the screen. TalkBack hears each cell with the name of its column. */
@Composable
fun TableView(table: Block.Table, modifier: Modifier = Modifier) {
    val rows = remember(table) { (if (table.header.isEmpty()) emptyList() else listOf(table.header)) + table.rows }
    val columns = rows.maxOf { it.size }
    val line = App.colors.outline
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Layout(
            content = {
                rows.forEachIndexed { r, cells ->
                    val head = r == 0 && table.header.isNotEmpty()
                    for (c in 0 until columns) {
                        val text = cells.getOrElse(c) { "" }
                        val name = table.header.getOrNull(c)?.takeIf { !head && it.isNotBlank() }
                        Text(
                            text,
                            Modifier.border(0.5.dp, line).let { if (head) it.background(App.colors.outline.copy(alpha = 0.2f)) else it }.padding(horizontal = 10.dp, vertical = 8.dp)
                                .let { m -> if (name != null) m.semantics { contentDescription = "$name: $text" } else m },
                            fontWeight = if (head) FontWeight.SemiBold else null,
                            textAlign = if (c in table.numericCols) TextAlign.End else TextAlign.Start,
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                        )
                    }
                }
            },
        ) { cells, limits ->
            val widest = 220.dp.roundToPx()
            val widths = IntArray(columns) { c -> rows.indices.maxOf { r -> cells[r * columns + c].maxIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(36.dp.roundToPx(), widest) }
            // Spare room goes to all columns alike, so that a small table fills the card.
            val spare = ((limits.minWidth - widths.sum()) / columns).coerceAtLeast(0)
            val full = IntArray(columns) { widths[it] + spare }
            val heights = IntArray(rows.size) { r -> (0 until columns).maxOf { c -> cells[r * columns + c].minIntrinsicHeight(full[c]) } }
            val placed = cells.mapIndexed { i, cell -> cell.measure(androidx.compose.ui.unit.Constraints.fixed(full[i % columns], heights[i / columns])) }
            layout(full.sum(), heights.sum()) {
                var y = 0
                for (r in rows.indices) { var x = 0; for (c in 0 until columns) { placed[r * columns + c].place(x, y); x += full[c] }; y += heights[r] }
            }
        }
    }
}

/** Drawings that the app makes itself from numbers. */
@Composable
fun DrawnView(block: Block.Drawn) = when (block.recipe) {
    "bars" -> Bars(block.params, block.alt)
    else -> Muted(block.alt)
}

@Composable
private fun Bars(params: JsonObject, alt: String) {
    val labels = remember(params) { (params["labels"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content } }
    val values = remember(params) { (params["values"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content.toDouble() } }
    val highest = values.maxOrNull()?.takeIf { it > 0 } ?: return
    val format = remember { NumberFormat.getNumberInstance() }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = alt + ". " + labels.zip(values).joinToString { (l, v) -> "$l: ${format.format(v)}" } }) {
        Row(Modifier.fillMaxWidth().height(180.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, value) in labels.zip(values)) Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                val part = (value / highest).toFloat().coerceIn(0.01f, 1f)
                if (part < 0.99f) Spacer(Modifier.weight(1f - part))
                Text(format.format(value), style = MaterialTheme.typography.bodyMedium.tabular(), maxLines = 1)
                Box(Modifier.weight(part).width(36.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(App.colors.accent))
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
    }
}
