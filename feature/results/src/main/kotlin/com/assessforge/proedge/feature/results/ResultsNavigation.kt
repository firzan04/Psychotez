package com.assessforge.proedge.feature.results

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.assessforge.proedge.ui.tr
import id.psychotez.engine.AbilityDomain
import id.psychotez.pack.Runner
import id.psychotez.progress.CheckRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Where this feature leads. The app knows the routes, a feature does not. */
interface ResultsNavigation {
    fun back()
    fun check(domain: AbilityDomain, placement: Boolean)
    fun checkOver(checkId: String)
    fun checkResult(checkId: String)
    fun skills(domain: AbilityDomain?)
    fun history(day: LocalDate?)
    fun sitting(id: String)
    fun result(runner: Runner, runId: String)
    fun position()
    fun layout()
    fun exam()
    fun library()
    fun question(id: String)
    fun engine()
}

/** Ability on the scale of this app, from 0 to 100, with the range that it lies in with a chance of 95 percent. */
internal class Shown(mean: Double, variance: Double) {
    private val half = 1.96 * sqrt(variance); val value = on(mean); val from = on(mean - half); val to = on(mean + half)
    private fun on(x: Double) = (50 + 20 * x).coerceIn(0.0, 100.0)
    /** Two results differ only when their ranges do not touch. */
    fun differs(other: Shown) = from > other.to || to < other.from
    @Composable fun text(): CharSequence = tr(R.string.score_text, value.roundToInt(), from.roundToInt(), to.roundToInt())
    companion object { fun of(c: CheckRow) = c.mean?.let { m -> c.se?.let { Shown(m, it * it) } } }
}

@Composable
internal fun LocalDate.shown(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))
@Composable
internal fun dayAndTime(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))
