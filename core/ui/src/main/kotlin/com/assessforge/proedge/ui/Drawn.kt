package com.assessforge.proedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.psychotez.board.Sign
import id.psychotez.content.model.Block
import java.text.NumberFormat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private fun JsonObject.texts(name: String) = (get(name) as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
private fun sign(name: String) = Sign.entries.find { it.name == name }

/** Drawings that the app makes itself from numbers. */
@Composable
fun DrawnView(block: Block.Drawn, modifier: Modifier = Modifier) {
    val spoken = modifier.clearAndSetSemantics { contentDescription = block.alt }; val p = block.params
    when (block.recipe) {
        "bars" -> Bars(p, block.alt)
        "codes" -> Codes(remember(p) { p.texts("codes") }, spoken)
        "sign" -> remember(p) { sign(p.getValue("sign").jsonPrimitive.content) }?.let { SignView(it, spoken, 34.dp) }
        "latin" -> Latin(p, spoken)
        "sorted" -> Sorted(remember(p) { p.getValue("tables").jsonArray }, spoken)
        "switch" -> Switch(p, spoken)
        "ranks" -> Ranks(remember(p) { p.texts("lines") })
        else -> Muted(block.alt)
    }
}

/** Every sign has the same width, so that two codes can be compared sign by sign. */
@Composable
private fun Codes(codes: List<String>, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    for (code in codes) Text(code, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 2.sp, fontFeatureSettings = "zero"), color = App.colors.ink)
}

/** A square with one shape in each cell. The cell that is asked for has a question mark. */
@Composable
private fun Latin(p: JsonObject, modifier: Modifier) {
    val n = remember(p) { p.getValue("n").jsonPrimitive.int }; val ask = remember(p) { p.getValue("ask").jsonPrimitive.int }; val cells = remember(p) { p.texts("cells").map(::sign) }
    Column(modifier) {
        for (r in 0 until n) Row {
            for (c in 0 until n) { val at = r * n + c
                Box(Modifier.size(52.dp).background(if (at == ask) App.colors.accent.copy(alpha = 0.16f) else App.colors.surface).border(if (at == ask) 2.dp else 0.5.dp, if (at == ask) App.colors.accent else App.colors.outline), contentAlignment = Alignment.Center) {
                    if (at == ask) Text("?", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, color = App.colors.ink) else cells[at]?.let { SignView(it, size = 30.dp) }
                }
            }
        }
    }
}

/** Blue, orange and green. Each colour also has its own lines, for people who see them alike. */
private val LIGHT = listOf(Color(0xFFBBD8F7), Color(0xFFFFD3A1), Color(0xFFBCE3C2)); private val DARK = listOf(Color(0xFF1F4E7E), Color(0xFF7A4A12), Color(0xFF21603A))

@Composable
private fun Sorted(tables: JsonArray, modifier: Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (t in tables) SortedTable(t) }

@Composable
private fun SortedTable(table: JsonElement) {
    val cells = remember(table) { table.jsonArray.map { it.jsonArray.let { (char, colour) -> char.jsonPrimitive.content to colour.jsonPrimitive.int } } }
    val fill = if (App.colors.dark) DARK else LIGHT; val line = App.colors.ink.copy(alpha = 0.35f)
    Column(Modifier.border(1.dp, App.colors.outline)) {
        for (row in cells.chunked(3)) Row {
            for ((char, colour) in row) Box(Modifier.size(34.dp).background(fill[colour]).border(0.5.dp, App.colors.outline).drawBehind {
                val step = size.width / 3
                when (colour) {
                    1 -> for (i in -2..3) drawLine(line, Offset(i * step, size.height), Offset(i * step + size.height, 0f), 1f)
                    2 -> for (i in 0..2) drawLine(line, Offset(0f, (i + 0.5f) * step), Offset(size.width, (i + 0.5f) * step), 1f)
                }
            }, contentAlignment = Alignment.Center) { Text(char, fontWeight = FontWeight.Bold, color = App.colors.ink, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun Switch(p: JsonObject, modifier: Modifier) = Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val first = remember(p) { p.texts("in").map(::sign) }; val last = remember(p) { p.texts("out").map(::sign) }; val codes = remember(p) { p.texts("codes") }
    SignRow(first); Icon(painterResource(R.drawable.ic_down), null, tint = App.colors.inkSoft)
    for (code in codes) {
        Box(Modifier.width(168.dp).clip(RoundedCornerShape(8.dp)).background(if (code == "?") App.colors.accent.copy(alpha = 0.16f) else App.colors.surface).border(if (code == "?") 2.dp else 1.dp, if (code == "?") App.colors.accent else App.colors.outline, RoundedCornerShape(8.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(code, style = MaterialTheme.typography.titleMedium.tabular(), color = App.colors.ink)
        }
        Icon(painterResource(R.drawable.ic_down), null, tint = App.colors.inkSoft)
    }
    SignRow(last)
}
@Composable
private fun SignRow(signs: List<Sign?>, box: Dp = 48.dp) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (s in signs) Box(Modifier.size(box).border(1.dp, App.colors.outline, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) { s?.let { SignView(it) } } }

@Composable
private fun Ranks(lines: List<String>) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { lines.forEachIndexed { i, line -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("${i + 1}.", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium.tabular()); Text(line, style = MaterialTheme.typography.bodyMedium) } } }

@Composable
private fun Bars(params: JsonObject, alt: String) {
    val labels = remember(params) { params.texts("labels") }; val values = remember(params) { params.texts("values").map { it.toDouble() } }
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
