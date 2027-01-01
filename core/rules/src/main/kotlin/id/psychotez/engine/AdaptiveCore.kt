package id.psychotez.engine
import java.time.*
import kotlin.math.*

// ---------- response model ----------
const val D = 1.702
const val A0 = 1.15

fun aEff(v: Double) = A0 / sqrt(1 + A0 * A0 * v)
fun pCorrect(x: Double, a: Double, c: Double) = c + (1 - c) / (1 + exp(-D * a * x))
fun itemInfo(x: Double, a: Double, c: Double): Double {
    val p = pCorrect(x, a, c)
    return (D * a).pow(2) * (1 - p) * (p - c).pow(2) / (p * (1 - c).pow(2))
}
fun scoreGradient(x: Double, a: Double, c: Double, correct: Boolean): Double {
    val p = pCorrect(x, a, c)
    return D * a * ((if (correct) 1.0 else 0.0) - p) * (p - c) / (p * (1 - c))
}

// ---------- difficulty offsets for one ladder of levels; they always sum to zero ----------
class LevelOffsets(n: Int, variance: Double) {
    val offset = DoubleArray(n)
    val cov = Array(n) { i -> DoubleArray(n) { j ->
        if (n == 1) 0.0 else variance * n / (n - 1) * ((if (i == j) 1.0 else 0.0) - 1.0 / n) } }
    fun variance(level: Int) = cov[level][level]
    fun update(level: Int, g: Double, info: Double, den: Double) {
        val col = DoubleArray(offset.size) { cov[it][level] }
        for (i in offset.indices) offset[i] -= col[i] * g / den
        for (i in offset.indices) for (j in offset.indices) cov[i][j] -= col[i] * col[j] * info / den
    }
}

// ---------- skill rating (Elo with uncertainty) ----------
class SkillRating(var r: Double, var v: Double)

fun updateRating(skill: SkillRating, bank: LevelOffsets, cell: LevelOffsets, level: Int,
                 b0: Double, vItem: Double, c: Double, correct: Boolean): Double {
    val a = aEff(vItem)
    val x = skill.r - (b0 + bank.offset[level] + cell.offset[level])
    val info = itemInfo(x, a, c)
    val g = scoreGradient(x, a, c, correct)
    val den = 1 + (skill.v + bank.variance(level) + cell.variance(level)) * info
    skill.r += skill.v * g / den
    skill.v = min(1.0, skill.v - skill.v * skill.v * info / den + 0.01)
    bank.update(level, g, info, den)
    cell.update(level, g, info, den)
    return pCorrect(x, a, c)
}

// uncertainty grows while nothing is measured: 0.002 a day for a rating, 0.004 a day for a Check result
fun drifted(variance: Double, days: Int, perDay: Double) = min(1.0, variance + perDay * days)

// ---------- measured ability (EAP on a grid) ----------
class AbilityGrid(mean: Double, variance: Double) {
    private val t = DoubleArray(81) { -4.0 + 0.1 * it }
    private val w = DoubleArray(81) { exp(-(t[it] - mean).pow(2) / (2 * variance)) }
    init { normalise() }
    private fun normalise() { val s = w.sum(); for (i in w.indices) w[i] /= s }
    fun update(b: Double, a: Double, c: Double, correct: Boolean) {
        for (i in w.indices) { val p = pCorrect(t[i] - b, a, c); w[i] *= if (correct) p else 1 - p }
        normalise()
    }
    fun mean() = w.indices.sumOf { w[it] * t[it] }
    fun se(): Double { val m = mean(); return sqrt(w.indices.sumOf { w[it] * (t[it] - m).pow(2) }) }
}

enum class Stop { PRECISION, MAX_ITEMS, LOW_INFORMATION, POOL_EMPTY }
fun stopReason(n: Int, se: Double, bestInfo: Double?): Stop? = when {
    n >= 20 -> Stop.MAX_ITEMS
    bestInfo == null -> Stop.POOL_EMPTY
    n >= 10 && se <= 0.45 -> Stop.PRECISION
    n >= 10 && bestInfo < 0.10 -> Stop.LOW_INFORMATION
    else -> null
}

// ---------- mastery (BKT) ----------
fun isEvidence(b: Double, target: Double, correct: Boolean, slow: Boolean) = when {
    correct && slow -> false
    b < target - 0.25 -> !correct
    b > target + 1.0 -> correct
    else -> true
}
fun bktStep(pL: Double, correct: Boolean, c: Double): Double {
    val g = max(c, 0.10); val s = 0.10; val t = 0.10
    val post = if (correct) pL * (1 - s) / (pL * (1 - s) + (1 - pL) * g)
               else pL * s / (pL * s + (1 - pL) * (1 - g))
    return (post + (1 - post) * t).coerceIn(0.02, 0.98)
}

// ---------- review scheduling (FSRS-6) ----------
object Fsrs {
    val w = doubleArrayOf(0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666,
        0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542)
    val decay = -w[20]
    val factor = 0.9.pow(1 / decay) - 1
    fun recall(days: Int, s: Double) = (1 + factor * days / s).pow(decay)
    fun interval(s: Double, target: Double = 0.90): Int =
        round(s / factor * (target.pow(1 / decay) - 1)).toInt().coerceIn(1, 365)
    fun firstS(grade: Int) = w[grade - 1]
    private fun rawD(grade: Int) = w[4] - exp(w[5] * (grade - 1)) + 1
    fun firstD(grade: Int) = rawD(grade).coerceIn(1.0, 10.0)
    fun nextD(d: Double, grade: Int): Double {
        val moved = d + (10 - d) * (-w[6] * (grade - 3)) / 9
        return (w[7] * rawD(4) + (1 - w[7]) * moved).coerceIn(1.0, 10.0)
    }
    fun nextS(d: Double, s: Double, r: Double, grade: Int): Double {
        if (grade == 1) {
            val long = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14])
            return max(0.001, min(long, s / exp(w[17] * w[18])))
        }
        val hard = if (grade == 2) w[15] else 1.0
        val easy = if (grade == 4) w[16] else 1.0
        return s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp((1 - r) * w[10]) - 1) * hard * easy)
    }
}

// ---------- training day and streak ----------
val WIB: ZoneId = ZoneId.of("Asia/Jakarta")
fun trainingDay(at: Instant): LocalDate = at.atZone(WIB).toLocalDate()

// lastDay = newest day in the log. Small backward steps stay on that day; a big one means the clock was ahead.
data class ResolvedDay(val day: LocalDate, val redateLaterRows: Boolean)
fun resolveDay(computed: LocalDate, lastDay: LocalDate?): ResolvedDay = when {
    lastDay == null || computed >= lastDay -> ResolvedDay(computed, false)
    computed == lastDay.minusDays(1) -> ResolvedDay(lastDay, false)
    else -> ResolvedDay(computed, true)
}

enum class DayState { DONE, PENDING, REST, FROZEN, MISSED }
data class Streak(val current: Int, val best: Int, val freezeHalves: Int, val days: Map<LocalDate, DayState>)

// reached = tier reached on each logged day. The three rules are asked per day, so a change never alters the past.
fun evaluateStreak(reached: Map<LocalDate, Tier?>, today: LocalDate, isRest: (LocalDate) -> Boolean = { false },
                   minTier: (LocalDate) -> Tier = { Tier.LIGHT }, autoFreeze: (LocalDate) -> Boolean = { true }): Streak {
    var d = reached.keys.filter { it <= today }.minOrNull() ?: return Streak(0, 0, 0, emptyMap())
    var cur = 0; var best = 0; var halves = 0
    val out = linkedMapOf<LocalDate, DayState>()
    while (d <= today) {
        val tier = reached[d]
        val state = when {
            tier != null && tier >= minTier(d) -> DayState.DONE
            d == today -> DayState.PENDING
            isRest(d) -> DayState.REST
            cur > 0 && halves >= 2 && autoFreeze(d) -> DayState.FROZEN
            else -> DayState.MISSED
        }
        when (state) {
            DayState.DONE -> { cur++; best = max(best, cur); if (tier == Tier.BOLD) halves = min(6, halves + 1) }
            DayState.FROZEN -> halves -= 2
            DayState.MISSED -> cur = 0
            else -> Unit
        }
        out[d] = state
        d = d.plusDays(1)
    }
    return Streak(cur, best, halves, out)
}

// ---------- daily plan ----------
// budget = whole tier. blocks = parts run by other screens. finish = credit that completes the tier.
enum class Tier(val budget: Int, val finish: Int, val blocks: List<Pair<String, Int>>, val speed: Int,
                val skills: Int, val openSkills: Int, val newPerDay: Int, val targetP: Double) {
    LIGHT(600, 300, emptyList(), 60, 2, 4, 1, 0.80),
    MEDIUM(1800, 1620, listOf("sprint" to 420), 120, 3, 6, 1, 0.75),
    BOLD(3600, 3240, listOf("mini-mock" to 1200, "lab" to 600), 240, 4, 8, 2, 0.70)
}
data class Mix(val review: Double = 0.25, val stretch: Double = 0.10)    // practice gets the rest, 0.65
enum class Stage { NEW, LEARN, PRACTISE, MAINTAIN }
enum class Kind { CHECK, REVIEW, EXAMPLE, PRACTICE, STRETCH, SPEED, BLOCK }
data class SkillView(val id: String, val domain: String, val stage: Stage, val r: Double, val target: Double,
                     val seconds: Int, val focus: Double, val practisedYesterday: Boolean)
data class Due(val cardId: String, val skillId: String, val recall: Double, val seconds: Int)
data class Slot(val kind: Kind, val ref: String, val targetP: Double, val planned: Int)

fun cost(seconds: Int) = round(1.2 * seconds + 15).toInt()
fun priority(s: SkillView): Double {
    val stage = when (s.stage) { Stage.LEARN -> 1.2; Stage.PRACTISE -> 1.0; Stage.MAINTAIN -> 0.2; Stage.NEW -> 0.0 }
    val gap = (s.target + 0.30 - s.r).coerceIn(0.0, 2.0)
    return s.focus * stage * (0.2 + gap) * (if (s.practisedYesterday) 0.5 else 1.0)
}

// examIn = days until the test, null when no date is set. tested = skills named in the test layout, or empty.
fun composeDay(tier: Tier, skills: List<SkillView>, due: List<Due>, checkDomain: String?,
               examIn: Int? = null, tested: Set<String> = emptySet(),
               mix: Mix = Mix(), useBlocks: Boolean = true): List<Slot> {
    val blocks = if (useBlocks) tier.blocks.map { Slot(Kind.BLOCK, it.first, 0.0, it.second) } else emptyList()
    val budget = tier.budget - blocks.sumOf { it.planned }       // seconds left for the engine itself
    val review = mutableListOf<Slot>(); var spent = 0
    for (c in due.sortedWith(compareBy({ it.recall }, { it.cardId }))) {
        if (review.isNotEmpty() && spent + cost(c.seconds) > budget * mix.review) break
        review += Slot(Kind.REVIEW, c.cardId, 0.85, cost(c.seconds)); spent += cost(c.seconds)
    }
    val speed = List(tier.speed / 60) { Slot(Kind.SPEED, "speed-${it + 1}", 0.0, 60) }
    if (checkDomain != null && tier != Tier.LIGHT)
        return listOf(Slot(Kind.CHECK, checkDomain, 0.0, 900)) + review + speed + blocks

    val closing = examIn != null && examIn in 0..14
    val cover = closing && skills.any { it.id in tested }        // short run-up to a known test: cover its skills
    val pool = if (cover) skills.filter { it.id in tested } else skills
    val open = skills.count { it.stage == Stage.LEARN || it.stage == Stage.PRACTISE }
    val started = skills.filter { it.stage != Stage.NEW }.groupingBy { it.domain }.eachCount().toMutableMap()
    val waiting = pool.filter { it.stage == Stage.NEW }.toMutableList()
    val fill = max(0, tier.skills - open)                        // a thin start opens several at once
    val backlog = review.size < due.size                         // clear reviews before opening anything new
    val room = when {
        closing && examIn!! <= 1 -> if (pool.all { it.stage == Stage.NEW }) tier.skills else 0
        cover -> (waiting.size + examIn!! - 2) / (examIn - 1)    // spread what is left over the days left, rounded up
        backlog -> 0
        closing -> min(fill, max(0, tier.openSkills - open))
        else -> min(max(tier.newPerDay, fill), max(0, tier.openSkills - open))
    }
    val fresh = mutableListOf<SkillView>(); var free = budget * (1 - mix.stretch) - spent - tier.speed
    while (fresh.size < room && waiting.isNotEmpty()) {
        val s = waiting.minWith(compareBy({ -it.focus }, { started[it.domain] ?: 0 }, { it.id }))
        val need = 60 + 2 * cost(s.seconds)                      // the example and two questions
        if (need > free && fresh.isNotEmpty()) break
        free -= need; fresh += s; waiting -= s; started.merge(s.domain, 1, Int::plus)
    }
    val examples = fresh.map { Slot(Kind.EXAMPLE, it.id, 0.0, 60) }

    val chosen = fresh.map { it.copy(stage = Stage.LEARN) }.toMutableList()
    for (s in pool.filter { it.stage != Stage.NEW }.sortedWith(compareBy({ -priority(it) }, { it.id }))) {
        if (chosen.size >= tier.skills || (fresh.isNotEmpty() && cost(s.seconds) > free)) break
        chosen += s; free -= cost(s.seconds)                     // never at the expense of a new skill
    }
    val stretchable = chosen.filter { it.stage != Stage.LEARN }
    val stretchBudget = if (stretchable.isEmpty()) 0.0 else budget * mix.stretch
    val practiceBudget = budget - spent - tier.speed - 60 * examples.size - stretchBudget
    fun deal(seconds: Double, from: List<SkillView>, kind: Kind): List<Slot> {
        val slots = mutableListOf<Slot>(); var left = seconds; var i = 0
        while (from.isNotEmpty()) {
            val s = from[i++ % from.size]; val cst = cost(s.seconds)
            if (left < cst / 2.0) break
            val p = if (kind == Kind.STRETCH) 0.55 else if (s.stage == Stage.LEARN) 0.85 else tier.targetP
            slots += Slot(kind, s.id, p, cst); left -= cst
        }
        return slots
    }
    val practice = deal(practiceBudget, chosen, Kind.PRACTICE)
    val stretch = ArrayDeque(deal(stretchBudget, stretchable, Kind.STRETCH))
    val mixed = mutableListOf<Slot>()
    practice.forEachIndexed { i, s -> mixed += s; if ((i + 1) % 3 == 0 && stretch.isNotEmpty()) mixed += stretch.removeFirst() }
    mixed += stretch
    return review + examples + mixed + speed + blocks
}

fun tierReached(credit: Int, finishedPlanOf: Tier?): Tier? =
    Tier.entries.lastOrNull { credit >= it.finish || (finishedPlanOf != null && it <= finishedPlanOf) }

// ---------- position readiness ----------
fun phi(z: Double): Double { // standard normal CDF, Abramowitz-Stegun 26.2.17, error below 7.5e-8
    val t = 1 / (1 + 0.2316419 * abs(z))
    val tail = exp(-z * z / 2) / sqrt(2 * PI) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 +
        t * (-1.821255978 + t * 1.330274429))))
    return if (z >= 0) 1 - tail else tail
}
fun focusWeights(weight: DoubleArray, theta: DoubleArray, bar: Double): DoubleArray {
    val gain = DoubleArray(weight.size) { weight[it] * max(0.0, bar + 0.30 - theta[it]) }
    val sum = gain.sum()
    return if (sum == 0.0) DoubleArray(weight.size) { 1.0 }
           else DoubleArray(weight.size) { (0.5 + 0.5 * weight.size * gain[it] / sum).coerceIn(0.5, 1.5) }
}
data class Composite(val value: Double, val variance: Double)
fun composite(weight: DoubleArray, theta: DoubleArray, se: DoubleArray, speedIndex: Double, timed: Int,
              timeScored: Boolean): Composite {
    val z = weight.indices.sumOf { weight[it] * theta[it] }
    val v = weight.indices.sumOf { (weight[it] * se[it]).pow(2) }
    if (!timeScored) return Composite(z, v)
    val zs = (-speedIndex / 0.35).coerceIn(-2.0, 2.0)
    return Composite(0.75 * z + 0.25 * zs, 0.5625 * v + 0.0625 / timed.coerceIn(1, 9))
}
fun readiness(c: Composite, bar: Double, shift: Double, shiftVar: Double) =
    phi((c.value + shift - bar) / sqrt(c.variance + shiftVar))
