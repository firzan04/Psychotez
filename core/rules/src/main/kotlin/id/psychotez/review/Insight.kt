package id.psychotez.review

import kotlin.math.roundToInt
import kotlin.math.sqrt

// What a session says about the next one. It follows from saved answers and times alone, so it can be worked out for old
// sessions too. Nothing here is a forecast, and nothing compares the user with other people.

/** What stands behind the questions of a session, and with it what their right answers can say. */
enum class Basis {
    /** The same questions for everybody, or questions that the user picked. */
    FIXED,
    /** Questions of the day's plan. They grow harder as they go well, so a course over the session says nothing. */
    PLANNED,
    /** Questions of a Check. They are picked so that about half of them go right. Only the time can be judged. */
    MEASURED,
}

/**
 * How one kind of question went in a session.
 * @property at the questions that were not right
 * @property seconds the time for one question on average. @property target the time that it should take on average, if that is known
 * @property earlier the same kind in the time before this session, or null when there was none
 */
data class KindResult(val skill: String, val share: Share, val at: List<Int>, val seconds: Int, val target: Int?, val earlier: Share? = null)

/** The kinds of questions with a right answer, the weakest first. */
fun kinds(timed: List<Timed>, earlier: Map<String, Share> = emptyMap()): List<KindResult> = timed.filter { it.right != null && it.skill.isNotEmpty() }.groupBy { it.skill }.map { (skill, all) ->
    val known = all.filter { it.target != null }
    KindResult(skill, share(all), all.filter { it.right == false }.map { it.at }, (all.sumOf { it.millis } / 1000.0 / all.size).roundToInt(), if (known.size < all.size) null else known.map { it.target!! }.average().roundToInt(), earlier[skill]?.takeIf { it.all > 0 })
}.sortedWith(compareBy({ it.share.value }, { -it.share.all }, { it.skill }))

/** A stretch of a session. @property from and [to] the first and the last question */
data class Stretch(val from: Int, val to: Int, val share: Share, val seconds: Int)
/** A session in four parts of the same length. Empty when it is too short for that. */
fun course(timed: List<Timed>): List<Stretch> {
    val all = timed.filter { it.right != null }; if (all.size < LONG) return emptyList()
    return (0 until PARTS).map { p -> all.subList(all.size * p / PARTS, all.size * (p + 1) / PARTS).let { s -> Stretch(s.first().at, s.last().at, share(s), (s.sumOf { it.millis } / 1000.0 / s.size).roundToInt()) } }
}

/** One session among others with the same questions or the same kinds of questions. @property seconds the time for one question */
data class SessionPoint(val id: String, val at: Long, val share: Share, val seconds: Double)

/** One thing that the session shows. Each comes with one thing to do about it. */
sealed interface Finding {
    /** The questions that it is about. */
    val at: List<Int> get() = emptyList()

    /** Less than half was right, so the basics come before the clock. */
    data class Basics(val share: Share) : Finding
    /** One kind went clearly worse than all others together. */
    data class Weak(val skill: String, val share: Share, override val at: List<Int>) : Finding
    /** Questions without an answer. @property costs a wrong answer takes points away */
    data class Open(override val at: List<Int>, val costs: Boolean) : Finding
    /** Questions that took at least twice their time. @property extra the seconds over their time. @property wrong how many were not right after all */
    data class Sinks(override val at: List<Int>, val wrong: Int, val extra: Int) : Finding
    /** Wrong answers in less than half of the time. */
    data class Rushed(override val at: List<Int>) : Finding
    /** The second half went clearly worse than the first. */
    data class Fading(val first: Share, val second: Share) : Finding
    /** Right, but later than it should be. */
    data class Slow(override val at: List<Int>, val right: Int) : Finding
    /** Most was right, and nothing stands out. */
    data class Good(val share: Share) : Finding
    /** The mistakes are spread, and nothing stands out. */
    data class Even(override val at: List<Int>, val share: Share) : Finding
    /** Only the time can be judged, and that was fine. */
    data object InTime : Finding
}

/**
 * At most [most] findings, the most useful first. There is always one where anything can be judged.
 * @param costs a wrong answer takes points away
 */
fun findings(timed: List<Timed>, basis: Basis, costs: Boolean = false, most: Int = 3): List<Finding> {
    if (timed.none { !it.empty }) return emptyList()
    val keyed = timed.filter { it.right != null }; val all = share(keyed); val judged = basis != Basis.MEASURED && all.all > 0
    val found = buildList {
        if (judged && all.all >= FEW && all.value < 0.5) add(Finding.Basics(all))
        if (judged) kinds(timed).filter { k -> val rest = Share(all.right - k.share.right, all.all - k.share.all); k.share.all >= 3 && rest.all >= 3 && k.share.value < 0.7 && k.share.value <= rest.value - 0.15 }.take(2).forEach { add(Finding.Weak(it.skill, it.share, it.at)) }
        if (basis != Basis.PLANNED) timed.filter { it.empty }.takeIf { it.isNotEmpty() }?.let { e -> add(Finding.Open(e.map { it.at }, costs)) }
        timed.filter { it.sink }.takeIf { it.isNotEmpty() }?.let { s -> add(Finding.Sinks(s.map { it.at }, s.count { it.right == false }, s.sumOf { it.millis / 1000.0 - it.target!! }.roundToInt())) }
        if (judged) timed.filter { it.right == false && !it.empty && (it.ratio ?: 1.0) < 0.5 }.takeIf { it.size >= 2 }?.let { r -> add(Finding.Rushed(r.map { it.at })) }
        if (basis == Basis.FIXED && keyed.size >= LONG) { val half = keyed.size / 2; val a = share(keyed.take(half)); val b = share(keyed.drop(half)); if ((compare(a, b)?.z ?: 0.0) <= -1.5) add(Finding.Fading(a, b)) }
        if (judged) keyed.filter { it.pace == Pace.SLOW && !it.sink }.takeIf { it.size >= 3 && it.size >= 0.4 * all.right }?.let { s -> add(Finding.Slow(s.map { it.at }, all.right)) }
    }
    if (found.isEmpty() && !judged) return if (timed.any { it.ratio != null }) listOf(Finding.InTime) else emptyList()
    return found.take(most).ifEmpty { listOf(if (all.value >= 0.8) Finding.Good(all) else Finding.Even(keyed.filter { it.right == false }.map { it.at }, all)) }
}

/**
 * Everything that the end of a session shows besides its points.
 * @property course a picture of the session in four parts, or empty
 * @property answers the questions that could be marked
 * @property sessions this session and those before it, the oldest first. @property sameTest they are all runs of one test, and not only of the same kinds
 */
class Insight(val basis: Basis, val findings: List<Finding>, val answers: Int, val kinds: List<KindResult>, val course: List<Stretch>, val sessions: List<SessionPoint>, val sameTest: Boolean) {
    /** With so few answers chance plays a large part. */
    val few get() = basis != Basis.MEASURED && answers in 1 until 10
}

private fun share(all: List<Timed>) = Share(all.count { it.right == true }, all.size)
private const val FEW = 5; private const val LONG = 12; private const val PARTS = 4
