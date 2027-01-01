package id.psychotez.review

import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// What one result may say. Every number comes from saved answers, and nothing compares the user with other people.

/** How many of the answers were right. */
data class Share(val right: Int, val all: Int) { val value get() = if (all == 0) 0.0 else right.toDouble() / all }

/**
 * The same test for the second time.
 * @property points percentage points, more than 0 when it went better
 * @property z how far the two shares lie apart, measured by what chance alone would do. Null when both are 0 or both are 1
 * @property seconds change of the time for one question, less than 0 when it went faster
 */
data class Change(val points: Int, val z: Double?, val seconds: Int?) {
    /** Chance alone would seldom do that. */
    val clear get() = z != null && abs(z) >= CLEAR
    private companion object { const val CLEAR = 2.0 }
}

/** Null when one of the two runs has no question with a right answer. */
fun compare(before: Share, now: Share, secondsBefore: Double? = null, secondsNow: Double? = null): Change? {
    if (before.all == 0 || now.all == 0) return null
    val p = (before.right + now.right).toDouble() / (before.all + now.all)
    val z = if (p == 0.0 || p == 1.0) null else (now.value - before.value) / sqrt(p * (1 - p) * (1.0 / before.all + 1.0 / now.all))
    return Change(((now.value - before.value) * 100).roundToInt(), z, if (secondsBefore == null || secondsNow == null) null else (secondsNow - secondsBefore).roundToInt())
}

/** The four kinds of answers when right or wrong meets fast or slow. */
enum class Pace { SECURE, SLOW, HASTY, NOT_YET }

/**
 * One question of a result.
 * @property right null when nothing can be right or wrong
 * @property target the seconds that it should take, or null when nobody knows
 * @property skill the kind of question
 */
data class Timed(val at: Int, val right: Boolean?, val empty: Boolean, val millis: Long, val target: Int?, val skill: String = "") {
    val ratio: Double? get() = target?.takeIf { it > 0 }?.let { millis / 1000.0 / it }
    val pace: Pace? get() { val r = ratio ?: return null; return if (right == null || empty) null else if (right) (if (r <= 1) Pace.SECURE else Pace.SLOW) else if (r <= 1) Pace.HASTY else Pace.NOT_YET }
    /** It took at least twice as long as it should. */
    val sink get() = (ratio ?: 0.0) >= 2.0
}

/**
 * The seconds for one question: what the clock of the test leaves for it, or without a clock the usual time of the question.
 * @param at the place inside the part
 */
fun Pack.target(part: Int, at: Int, own: Int?): Int? {
    val s = sections.getOrNull(part)
    return when (clock) {
        ClockKind.ITEM -> s?.itemSeconds(at)
        ClockKind.SECTION -> s?.seconds?.let { all -> s.count?.takeIf { it > 0 }?.let { (all.toDouble() / it).roundToInt() } }
        ClockKind.TOTAL -> seconds?.let { all -> questions?.takeIf { it > 0 }?.let { (all.toDouble() / it).roundToInt() } }
        ClockKind.NONE -> null
    }?.coerceAtLeast(1) ?: own?.takeIf { it > 0 }
}
