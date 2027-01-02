package com.assessforge.proedge.feature.personality

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import id.psychotez.pack.Both
import id.psychotez.personality.Clarity
import id.psychotez.personality.Flag
import id.psychotez.personality.Instrument
import id.psychotez.personality.Level
import id.psychotez.personality.ScoringData
import id.psychotez.progress.PracticeFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Where this feature leads. The app knows the routes, a feature does not. */
interface PersonalityNavigation {
    fun back()
    fun instrument(i: Instrument)
    fun answer(i: Instrument)
    /** Opens a result. It takes the place of the questions when they were just finished. */
    fun profile(attemptId: String, finished: Boolean)
    fun career()
    fun format(f: PracticeFormat)
    fun library()
    fun find(words: String)
}

internal val data get() = ScoringData.current
@Composable internal fun Both.shown(): String = of(langOf())
@Composable internal fun Instrument.label(): String = data.name(this).shown()
@Composable internal fun scaleName(i: Instrument, code: String): String = data.scale(i, code).shown()
@Composable internal fun date(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))
/** Tenths as a number with one decimal, in the way of the language. */
@Composable internal fun tenths(n: Int): String = String.format(LocalConfiguration.current.locales[0] ?: Locale.ROOT, "%.1f", n / 10.0)

internal val Level.label: Int get() = when (this) { Level.H -> R.string.per_band_h; Level.M -> R.string.per_band_m; Level.L -> R.string.per_band_l }
internal val Clarity.label: Int get() = when (this) { Clarity.SLIGHT -> R.string.per_clarity_1; Clarity.MODERATE -> R.string.per_clarity_2; Clarity.CLEAR -> R.string.per_clarity_3; Clarity.VERY_CLEAR -> R.string.per_clarity_4 }
internal val Flag.label: Int get() = when (this) {
    Flag.CONTRADICT -> R.string.per_flag_contradict; Flag.RUN -> R.string.per_flag_run; Flag.MIDDLE -> R.string.per_flag_middle; Flag.ONE_SIDED -> R.string.per_flag_one_sided; Flag.FLAT -> R.string.per_flag_flat
    Flag.FEW -> R.string.per_flag_few; Flag.MANY -> R.string.per_flag_many; Flag.UNSETTLED -> R.string.per_flag_unsettled; Flag.NO_CORE -> R.string.per_flag_no_core
}
internal val Instrument.how: Int get() = when (this) {
    Instrument.P1 -> R.string.per_p1_how; Instrument.P2 -> R.string.per_p2_how; Instrument.P3 -> R.string.per_p3_how; Instrument.P4 -> R.string.per_p4_sheet1; Instrument.P5 -> R.string.per_p5_how
    Instrument.P6 -> R.string.per_p6_how; Instrument.P7 -> R.string.per_p7_how; Instrument.P8 -> R.string.per_p8_how; Instrument.P9 -> R.string.per_p9_how; Instrument.P10 -> R.string.per_p10_how
}
@Composable internal fun Instrument.minutes(): CharSequence = data.names.getValue(code).minutes.let { tr(R.string.per_minutes, it[0], it[1]) }
