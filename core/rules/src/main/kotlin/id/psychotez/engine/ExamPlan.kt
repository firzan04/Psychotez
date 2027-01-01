package id.psychotez.engine

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** @property shares how much was right in the last runs of this part, newest first */
data class ExamPart(val position: Int, val name: String, val minutes: Int, val shares: List<Double> = emptyList(), val short: Boolean = false)
data class ExamDates(val opens: Instant, val closes: Instant, val zone: ZoneId)

sealed interface ExamAdvice {
    /** One part this week, next to the daily plan. */
    data class Weekly(val part: ExamPart) : ExamAdvice
    data class Daily(val part: ExamPart) : ExamAdvice
    data class AllParts(val oneSitting: Boolean) : ExamAdvice
    /** The mistakes of the last run, then the two weakest parts. */
    data class Repair(val weakest: List<ExamPart>) : ExamAdvice
    /** Short forms for ten minutes at most, and a look at the phone and the room. */
    data object Short : ExamAdvice
    data class Window(val latestStart: Instant) : ExamAdvice
    data object AskResult : ExamAdvice
}

object ExamPlans {
    private const val PER_PART = 10L; private const val RESERVE = 30L
    /** Starting later than this could mean that the test closes before the last part is over. */
    fun latestStart(closes: Instant, minutes: List<Int>): Instant = closes.minus(Duration.ofMinutes(minutes.sum() + PER_PART * minutes.size + RESERVE))
    fun daysLeft(d: ExamDates, now: Instant) = ChronoUnit.DAYS.between(now.atZone(d.zone).toLocalDate(), d.opens.atZone(d.zone).toLocalDate()).toInt()

    /** Parts that were never tried come first, then the one with the lowest share right in its last two runs. */
    fun weakest(parts: List<ExamPart>): List<ExamPart> = parts.sortedWith(compareBy({ it.shares.isNotEmpty() }, { it.shares.take(2).ifEmpty { listOf(0.0) }.average() }, { it.position }))

    fun advice(d: ExamDates, parts: List<ExamPart>, oneSitting: Boolean, resultAsked: Boolean, now: Instant): ExamAdvice? {
        if (now >= d.closes) return if (resultAsked) null else ExamAdvice.AskResult
        if (now >= d.opens) return ExamAdvice.Window(latestStart(d.closes, parts.map { it.minutes }))
        val left = daysLeft(d, now); if (left <= 1) return ExamAdvice.Short; if (parts.isEmpty()) return null
        return when (left) {
            2 -> if (parts.all { it.shares.isEmpty() }) ExamAdvice.Daily(weakest(parts).first()) else ExamAdvice.Repair(weakest(parts).take(2))
            3 -> ExamAdvice.AllParts(oneSitting)
            in 4..14 -> ExamAdvice.Daily(weakest(parts).first())
            else -> ExamAdvice.Weekly(weakest(parts).first())
        }
    }
}
