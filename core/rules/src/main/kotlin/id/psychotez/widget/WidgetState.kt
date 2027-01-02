package id.psychotez.widget

import id.psychotez.engine.trainingDay
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * All that a widget may know. Everybody who sees the phone sees the widget, so this never holds a score, the title of a
 * test, a company, a result of a personality test or a career.
 * @property dayKey the training day that the numbers belong to. It starts at midnight in Jakarta
 * @property tier the tier that was reached today, or null
 * @property lastSeven the last seven training days, today last
 * @property minutes of the same seven days
 * @property open there is still work in today's plan
 * @property done the plan of today is finished, whatever the tier
 */
@Serializable
data class WidgetState(
    val v: Int = 1, val dayKey: String, val language: String,
    val streak: Int = 0, val freezes: Int = 0, val tier: String? = null, val creditSeconds: Int = 0, val goalSeconds: Int = 0, val dueReviews: Int = 0,
    val lastSeven: List<String> = emptyList(), val minutes: List<Int> = emptyList(), val nextDomain: String? = null, val examOpensAt: Long? = null, val canResume: Boolean = false, val open: Boolean = false, val done: Boolean = false,
) {
    fun write(): String = JSON.encodeToString(serializer(), this)
    fun isOld(now: Instant): Boolean = dayKey != trainingDay(now).toString()

    /** The one line that even the smallest widget has room for. Old numbers are never shown as today's. */
    fun line(now: Instant): Line = when {
        isOld(now) -> Line.OLD
        lastSeven.lastOrNull() == "DONE" -> Line.DONE
        streak == 0 -> Line.START
        lastSeven.lastOrNull() == "REST" -> Line.REST
        else -> Line.OPEN
    }
    enum class Line { OPEN, DONE, REST, START, OLD }

    /** Days until the test opens, 0 on its day. Null without a test, and once it is open. */
    fun daysToExam(now: Instant): Int? = examOpensAt?.let(Instant::ofEpochMilli)?.takeIf { it > now }?.let { ChronoUnit.DAYS.between(trainingDay(now), trainingDay(it)).toInt() }

    /** How full the ring is, in tenths. Only a finished plan fills it. */
    val tenths: Int get() = if (done) 10 else if (goalSeconds <= 0) 0 else (creditSeconds * 10 / goalSeconds).coerceIn(0, 9)
    val percent: Int get() = if (done) 100 else if (goalSeconds <= 0) 0 else (creditSeconds * 100 / goalSeconds).coerceIn(0, 99)
    val days: List<LocalDate> get() = LocalDate.parse(dayKey).let { d -> (6 downTo 0).map { d.minusDays(it.toLong()) } }

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        /** Null when there is nothing yet, or nothing that can be read. */
        fun read(text: String?): WidgetState? = text?.takeIf { it.isNotEmpty() }?.let { try { JSON.decodeFromString(serializer(), it) } catch (_: IllegalArgumentException) { null } }
    }
}
