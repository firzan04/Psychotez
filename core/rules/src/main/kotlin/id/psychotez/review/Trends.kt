package id.psychotez.review

import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.DayLog
import id.psychotez.engine.Library
import id.psychotez.engine.LogEvent
import id.psychotez.engine.SkillState
import id.psychotez.engine.Stage
import id.psychotez.engine.Tier
import id.psychotez.engine.replay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** The stretch of time that the charts show. Three months are shown by the week, because ninety bars do not fit a phone. */
enum class Span(val days: Int) { WEEK(7), MONTH(30), QUARTER(90); val byWeek get() = this == QUARTER; fun from(today: LocalDate): LocalDate = today.minusDays(days - 1L) }

/** The Monday of the week. */
fun LocalDate.week(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/**
 * @property from the day, or the Monday of the week. @property days how many days of it lie in the chart
 * @property tier the tier that was reached on the day
 */
data class Minutes(val from: LocalDate, val minutes: Int, val tier: Tier?, val days: Int = 1)
data class WeekShare(val monday: LocalDate, val share: Share)
data class WeekCount(val monday: LocalDate, val count: Int)
/** @property index 0 means exactly the expected time, below 0 is faster */
data class Speed(val domain: AbilityDomain, val index: Double, val answers: Int)

object Trends {
    fun minutes(days: Map<LocalDate, DayLog>, reached: (LocalDate) -> Tier?, today: LocalDate, span: Span): List<Minutes> {
        val all = generateSequence(span.from(today)) { it.plusDays(1) }.takeWhile { it <= today }.toList()
        fun sum(d: List<LocalDate>) = d.sumOf { days[it]?.credit ?: 0 } / 60
        return if (!span.byWeek) all.map { Minutes(it, sum(listOf(it)), reached(it)) } else all.groupBy { it.week() }.map { (monday, d) -> Minutes(monday, sum(d), null, d.size) }
    }

    /** The share of right answers in practice for each week that has some. Checks and tests are left out, because they follow other rules. */
    fun success(days: List<Triple<LocalDate, Int, Int>>): List<WeekShare> = days.groupBy { it.first.week() }.toSortedMap().map { (monday, d) -> WeekShare(monday, Share(d.sumOf { it.second }, d.sumOf { it.third })) }.filter { it.share.all > 0 }

    /** How many skills were learned at the end of each week, up to this week. It works through the whole log, so it needs no table of its own. */
    fun learned(library: Library, log: Collection<LogEvent>, today: LocalDate): List<WeekCount> {
        val out = ArrayList<WeekCount>(); var week: LocalDate? = null
        fun close(until: LocalDate, count: Int) { var w = week ?: return; while (w < until) { out += WeekCount(w, count); w = w.plusWeeks(1) }; week = until }
        val end = replay(library, log) { e, m ->
            val day = (e as? LogEvent.Row)?.row?.day?.week() ?: return@replay
            if (week == null) week = day else if (day > week!!) close(day, m.skills.values.count { it.stage == Stage.MAINTAIN })
        }
        val last = end.skills.values.count { it.stage == Stage.MAINTAIN }; close(maxOf(today.week(), week ?: return emptyList()), last)
        return out + WeekCount(week!!, last)
    }

    /** One number for each field: its skills together, each as heavy as the answers behind it, up to twenty. */
    fun speed(skills: Collection<SkillState>, domainOf: (String) -> AbilityDomain?, least: Int): List<Speed> =
        skills.filter { it.speedCount >= least }.groupBy { domainOf(it.id) }.mapNotNull { (d, s) -> d?.let { val w = s.sumOf { k -> minOf(k.speedCount, MOST) }; Speed(d, s.sumOf { k -> k.speed * minOf(k.speedCount, MOST) } / w, s.sumOf { k -> k.speedCount }) } }.sortedBy { it.domain }
    private const val MOST = 20

    /** Whether the same skill is rated higher, lower or about the same as at the start of [points]. Less than [NOISE] is no news. */
    fun direction(points: List<Double>): Int = if (points.size < 3) 0 else (points.last() - points.first()).let { if (it > NOISE) 1 else if (it < -NOISE) -1 else 0 }
    private const val NOISE = 0.15

    fun weeksBetween(a: LocalDate, b: LocalDate) = ChronoUnit.WEEKS.between(a.week(), b.week()).toInt()
}
