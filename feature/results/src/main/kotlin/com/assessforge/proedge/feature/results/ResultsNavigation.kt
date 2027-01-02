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
    /** @param at opens one of its questions */
    fun sitting(id: String, at: Int? = null)
    /** Questions of one book, or of one section of it, once more. */
    fun practiseAgain(bank: String, section: String?)
    fun result(runner: Runner, runId: String)
    fun run(runner: Runner, runId: String)
    fun daily()
    fun trends()
    fun mistakes()
    /** The page of one kind of question. With [session] and [at] it waits for a note about that answer. */
    fun skill(id: String, session: String? = null, at: Int? = null)
    fun practise(skill: String)
    fun position()
    fun layout()
    fun exam()
    fun library()
    fun question(id: String)
    fun engine()
}

/** A value on the scale of this app, from 0 to 100. */
internal fun on(x: Double) = (50 + 20 * x).coerceIn(0.0, 100.0)

/** Ability on the scale of this app, from 0 to 100, with the range that it lies in with a chance of 95 percent. */
internal class Shown(mean: Double, variance: Double) {
    private val half = 1.96 * sqrt(variance); val value = on(mean); val from = on(mean - half); val to = on(mean + half)
    /** Two results differ only when their ranges do not touch. */
    fun differs(other: Shown) = from > other.to || to < other.from
    @Composable fun text(): CharSequence = tr(R.string.score_text, value.roundToInt(), from.roundToInt(), to.roundToInt())
    companion object { fun of(c: CheckRow) = c.mean?.let { m -> c.se?.let { Shown(m, it * it) } } }
}

@Composable
internal fun LocalDate.shown(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))
/** Without the year, for the lower edge of a chart. */
@Composable
internal fun LocalDate.brief(): String = format(DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0]))
@Composable
internal fun dayAndTime(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))
