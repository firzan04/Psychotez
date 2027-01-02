package com.assessforge.proedge.feature.practice.run

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.pack.Calculator
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols

/** Stays above the buttons, so that the question can still be read. Each key is a sign of the sum, and "=" works it out. */
@Composable
fun CalculatorPanel(modifier: Modifier = Modifier) {
    var sum by rememberSaveable { mutableStateOf("") }; var memory by rememberSaveable { mutableStateOf("0") }; var done by rememberSaveable { mutableStateOf(false) }; var wrong by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]; val dot = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    fun shown(n: BigDecimal) = DecimalFormat("0.##########", DecimalFormatSymbols.getInstance(locale)).format(n)
    fun press(key: String) {
        wrong = false
        when (key) {
            "C" -> { sum = ""; done = false }
            "<" -> { sum = if (done) "" else sum.dropLast(1); done = false }
            "=" -> if (sum.isNotEmpty()) Calculator.result(sum).let { r -> if (r == null) wrong = true else { sum = r.stripTrailingZeros().toPlainString().replace('-', '\u2212'); done = true } }
            "M+" -> Calculator.result(sum)?.let { memory = BigDecimal(memory).add(it).toPlainString() } ?: run { wrong = true }
            "MC" -> memory = "0"
            "MR" -> { sum = (if (done) "" else sum) + memory.replace('-', '\u2212'); done = false }
            else -> { sum = (if (done && key[0].isDigit()) "" else sum) + key; done = false }
        }
    }
    Surface(modifier.fillMaxWidth(), color = App.colors.surface, border = BorderStroke(1.dp, App.colors.outline)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val text = if (done) Calculator.result(sum)?.let(::shown) ?: sum else sum.replace('.', dot)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (memory != "0") Words("M", weight = FontWeight.Bold, color = App.colors.accent)
                Words(if (wrong) tr(R.string.calc_wrong) else text.ifEmpty { "0" }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = if (wrong) App.colors.warn else App.colors.ink, style = MaterialTheme.typography.titleLarge.tabular(), align = TextAlign.End, maxLines = 2)
            }
            val rows = if (App.access.leftHanded) listOf("MC MR M+ ( )", "< \u00F7 7 8 9", "C \u00D7 4 5 6", "% \u2212 1 2 3", "+ = 0 .") else listOf("MC MR M+ ( )", "7 8 9 \u00F7 <", "4 5 6 \u00D7 C", "1 2 3 \u2212 %", "0 . = +")
            for (row in rows.map { it.split(" ") }) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (key in row) {
                    val name = when (key) { "<" -> tr(UiR.string.key_delete); "C" -> tr(R.string.calc_clear); "MC" -> tr(R.string.calc_memory_clear); "MR" -> tr(R.string.calc_memory_read); "M+" -> tr(R.string.calc_memory_add); "\u00F7" -> tr(R.string.calc_divide); "\u00D7" -> tr(R.string.calc_times); "\u2212" -> tr(R.string.calc_minus); "+" -> tr(R.string.calc_plus); "=" -> tr(R.string.calc_equals); "." -> tr(UiR.string.key_decimal); else -> key }.toString()
                    Surface(
                        Modifier.weight(if (row.size == 4 && key == "0") 2.12f else 1f).height(46.dp).clickable(role = Role.Button) { press(key) }.semantics { contentDescription = name }, RoundedCornerShape(8.dp), color = if (key == "=") App.colors.accent else App.colors.background, contentColor = if (key == "=") App.colors.onAccent else App.colors.ink,
                        border = BorderStroke(1.dp, App.colors.outline.copy(alpha = 0.6f)),
                    ) { Box(contentAlignment = Alignment.Center) { if (key == "<") Icon(painterResource(UiR.drawable.ic_backspace), null) else Words(if (key == ".") dot.toString() else key, style = MaterialTheme.typography.titleMedium.tabular()) } }
                }
            }
        }
    }
}
