package com.assessforge.proedge.feature.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.letter
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Tier
import id.psychotez.widget.WidgetState
import java.time.Instant
import java.time.format.TextStyle
import java.util.Locale

/**
 * The launcher cannot tell a widget that a text does not fit. So every text is measured here first, and what does not fit
 * is left out in a fixed order. All sizes are in dp.
 */
internal interface Ruler {
    fun width(text: String, sp: Float, bold: Boolean): Float
    fun height(sp: Float): Float
}

internal class PaintRuler(context: Context) : Ruler {
    private val metrics = context.resources.displayMetrics
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG); private val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private fun px(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
    /** A little more than Roboto needs, because other makers bring their own letters. */
    override fun width(text: String, sp: Float, bold: Boolean): Float = (if (bold) this.bold else plain).run { textSize = px(sp); measureText(text) } / metrics.density * 1.06f
    override fun height(sp: Float): Float = plain.run { textSize = px(sp); fontMetricsInt.let { it.bottom - it.top + 1 } } / metrics.density
}

/** @property lines the first one is drawn bold */
internal data class Look(val lines: List<String>, val sp: Float, val height: Float)

private val SIZES = listOf(16f, 14f, 12f)
/** Where the first line has the widget for itself. */
private val BIG = listOf(20f, 16f, 14f, 12f)

/** The fullest of [options] that fits, as large as it fits. Null when even the shortest one does not. */
internal fun Ruler.pick(options: List<List<String>>, width: Float, height: Float, sizes: List<Float> = SIZES, bold: Boolean = true): Look? {
    for (lines in options) for (sp in sizes) { val tall = height(sp) * lines.size; if (tall <= height && lines.withIndex().all { (i, l) -> width(l, sp, bold && i == 0) <= width }) return Look(lines, sp, tall) }
    return null
}
/** The largest size at which all of [texts] fit next to each other, each in its own [width]. */
internal fun Ruler.same(texts: List<String>, width: Float, height: Float, sizes: List<Float> = SIZES): Float? = sizes.firstOrNull { sp -> height(sp) <= height && texts.all { width(it, sp, true) <= width } }

internal enum class Mark { DONE, PENDING, REST, FROZEN, MISSED, NONE }

/** The words of one widget, in the language that the app uses. */
internal class WidgetWords(private val texts: Context, private val s: WidgetState?, private val now: Instant) {
    val locale: Locale = texts.resources.configuration.locales[0]
    val line: WidgetState.Line = s?.line(now) ?: WidgetState.Line.OLD
    val old = line == WidgetState.Line.OLD
    private fun t(id: Int, vararg a: Any) = texts.getString(id, *a)
    private fun n(id: Int, n: Int) = texts.resources.getQuantityString(id, n, n)
    private val days = n(R.plurals.widget_days, s?.streak ?: 0)
    private val sign = when (line) { WidgetState.Line.OPEN -> t(R.string.widget_not_yet); WidgetState.Line.DONE -> t(R.string.widget_done); WidgetState.Line.REST -> t(R.string.widget_rest); else -> "" }
    val full: String = when (line) { WidgetState.Line.START -> t(R.string.widget_start); WidgetState.Line.OLD -> t(R.string.widget_old); else -> "$days · $sign" }
    /** From the fullest to the shortest. The sign beside it always tells how today stands. */
    val head: List<List<String>> = when (line) {
        WidgetState.Line.START -> listOf(listOf(full)) + halves(full) + listOf(listOf(t(R.string.widget_start_short)))
        WidgetState.Line.OLD -> listOf(listOf(full)) + halves(full) + listOf(listOf(t(R.string.widget_old_short)))
        else -> listOf(listOf(full), listOf(days, sign)) + halves(sign).map { listOf(days) + it } + listOf(listOf(days), listOf("${s?.streak ?: 0}"))
    }
    private fun halves(text: String): List<List<String>> = text.indices.filter { text[it] == ' ' }.map { listOf(text.take(it), text.drop(it + 1)) }.sortedBy { it.maxOf(String::length) }

    val exam: String? = if (old) null else s?.daysToExam(now)?.let { if (it == 0) t(R.string.widget_exam_today) else n(R.plurals.widget_exam, it) }
    val next: String? = if (old) null else s?.nextDomain?.let { d -> AbilityDomain.entries.find { it.name == d } }?.let { t(R.string.widget_next, t(it.label)) }
    val due: String? = if (old) null else s?.dueReviews?.takeIf { it > 0 }?.let { n(R.plurals.widget_due, it) }
    val today: String? = if (old || s == null || line == WidgetState.Line.REST && s.creditSeconds == 0) null else Tier.entries.find { it.name == s.tier }?.let { t(R.string.widget_reached, t(it.label)) } ?: (s.creditSeconds / 60).takeIf { it > 0 }?.let { n(R.plurals.widget_credit, it) }
    val share: String = s?.takeUnless { old }?.let { "${it.percent}%" }.orEmpty()
    val marks: List<Mark> = if (old || s == null) emptyList() else s.lastSeven.map { m -> when (m) { "DONE" -> Mark.DONE; "PENDING" -> Mark.PENDING; "REST", "TRAVEL" -> Mark.REST; "FROZEN" -> Mark.FROZEN; "MISSED" -> Mark.MISSED; else -> Mark.NONE } }
    /** One letter for each of the seven days. */
    val letters: List<String> = if (old || s == null) emptyList() else s.days.map { it.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale) }
    /** Empty when nothing was done for seven days. Seven empty bars would say nothing. */
    val minutes: List<Int> = if (old || s == null || s.minutes.all { it == 0 }) emptyList() else s.minutes
    val tiers: List<Pair<String, String>> = Tier.entries.map { t(it.label) to it.letter }
    val go: String = t(if ((s?.creditSeconds ?: 0) > 0 && !old || s?.canResume == true) R.string.widget_continue else R.string.widget_start_button)
    val more: String = t(R.string.widget_more)
    val open: Boolean = old || s?.open != false

    /** What a screen reader says about the whole widget. */
    fun spoken(week: Boolean): String = listOfNotNull(
        full, today, if (week && s != null && minutes.isNotEmpty()) t(R.string.widget_minutes, s.days.zip(s.minutes) { d, m -> "${d.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale)} $m" }.joinToString()) else null, due.takeIf { week }, next, exam,
    ).joinToString(". ")
    fun spokenTier(tier: Tier): String = t(R.string.widget_tier, t(tier.label))
}

/** Where everything goes in the Today widget. Null means that there is no room. */
internal data class TodayLook(val pad: Int, val ring: Float, val ringText: Float?, val head: Look, val mark: Float?, val letters: Float?, val next: Float?, val button: Float, val labels: Float?)

internal fun Ruler.today(w: WidgetWords, width: Float, height: Float): TodayLook {
    val pad = if (height < 140) 8 else PAD; val inner = width - 2 * pad; val button = if (height < 140) 40f else 48f; val top = height - 2 * pad - button - (pad - 2)
    val ring = if (w.old) 0f else top.coerceAtMost(if (height > 300) 112f else 72f).coerceAtMost(inner * 0.32f); val room = inner - (if (ring > 0) ring + 12 else 0f) - SIGN
    val head = pick(w.head, room, top, if (w.old) BIG else SIZES) ?: Look(emptyList(), 12f, 0f); var left = top - head.height
    val slot = (room + SIGN) / 7; val mark = if (w.marks.isNotEmpty() && slot >= 16 && left >= 22) minOf(slot - 2, left - 4, 26f) else null; if (mark != null) left -= mark + 4
    val name = height(12f); val letters = if (mark != null && left >= name && w.letters.all { width(it, 12f, false) <= slot }) { left -= name; 12f } else null
    // Below 180 dp the line with the next field goes first, then the seven days.
    val next = if (width < 180 || mark == null || w.next == null) null else listOf(14f, 12f).firstOrNull { height(it) + 2 <= left && width(w.next, it, false) <= room + SIGN }
    val third = (inner - 2 * GAP) / 3
    return TodayLook(pad, ring, listOf(16f, 14f, 12f).firstOrNull { width(w.share, it, true) <= ring * 0.66f && height(it) <= ring * 0.66f }, head, mark.takeIf { width >= 180 }, letters, next, button, same(w.tiers.map { it.first }, third - 12, button, listOf(14f, 12f)))
}

/** The Week widget. @property facts the lines that fit, each with its size. @property bars the height of the tallest bar, 0 for none */
internal data class WeekLook(val head: Look, val facts: List<String>, val factSp: Float, val bars: Float, val day: Float?, val number: Float?, val labels: Float?)

internal fun Ruler.week(w: WidgetWords, width: Float, height: Float): WeekLook {
    val inner = width - 2 * PAD - 8; var left = height - 2 * PAD - 8 - 48 - GAP
    val head = pick(w.head, inner - SIGN, left / 2, if (w.minutes.isEmpty()) BIG else SIZES) ?: Look(emptyList(), 12f, 0f); left -= head.height + GAP
    val slot = inner / 7; val day = 12f.takeIf { height(12f) < left / 3 && w.letters.all { l -> width(l, 12f, false) <= slot } }; val number = 12f.takeIf { day != null && width("120", 12f, true) <= slot }
    val least = if (w.minutes.isEmpty()) 0f else 40f + (day?.let(::height) ?: 0f) + (number?.let(::height) ?: 0f)
    val sp = 14f; val facts = ArrayList<String>(); for (f in listOfNotNull(w.today, w.exam, w.due, w.next)) if (left - (facts.size + 1) * height(sp) - GAP >= least && width(f, sp, false) <= inner) facts += f
    left -= facts.size * height(sp) + (if (facts.isEmpty()) 0 else GAP)
    val buttons = if (w.open) listOf(w.go, w.more) else listOf(w.more)
    return WeekLook(head, facts, sp, if (w.minutes.isEmpty()) 0f else (left - (least - 40f)).coerceAtMost(160f), day, number, same(buttons, (inner - (buttons.size - 1) * GAP) / buttons.size - 16, 48f, listOf(14f, 12f)))
}

internal data class StreakLook(val head: Look?, val exam: Float?)
internal fun Ruler.streak(w: WidgetWords, width: Float, height: Float): StreakLook {
    val inner = width - 16; val tall = height - 4; val head = pick(w.head, inner - SIGN, tall)
    val exam = w.exam?.let { e -> listOf(14f, 12f).firstOrNull { it <= (head?.sp ?: 12f) && (head?.height ?: 0f) + height(it) <= tall && width(e, it, false) <= inner - SIGN } }
    return StreakLook(head, exam)
}

internal const val PAD = 12; internal const val GAP = 8
/** The sign before the first line, with the space after it. */
internal const val SIGN = 24
