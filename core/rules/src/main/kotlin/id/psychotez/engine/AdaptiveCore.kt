package id.psychotez.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

// Formulas of the adaptive practice specification. Its worked examples are the tests of this file.

private val std get() = EngineParams.current

// ---------- response model ----------
fun aEff(v: Double, p: EngineParams = std) = p.irt.a0 / sqrt(1 + p.irt.a0 * p.irt.a0 * v)
fun pCorrect(x: Double, a: Double, c: Double, p: EngineParams = std) = c + (1 - c) / (1 + exp(-p.irt.D * a * x))
fun itemInfo(x: Double, a: Double, c: Double, p: EngineParams = std): Double {
    val q = pCorrect(x, a, c, p)
    return (p.irt.D * a).pow(2) * (1 - q) * (q - c).pow(2) / (q * (1 - c).pow(2))
}
fun scoreGradient(x: Double, a: Double, c: Double, correct: Boolean, p: EngineParams = std): Double {
    val q = pCorrect(x, a, c, p)
    return p.irt.D * a * ((if (correct) 1.0 else 0.0) - q) * (q - c) / (q * (1 - c))
}

// ---------- difficulty offsets for one ladder of levels; they always sum to zero ----------
class LevelOffsets(val offset: DoubleArray, val cov: Array<DoubleArray>) {
    constructor(n: Int, variance: Double) : this(DoubleArray(n), Array(n) { i -> DoubleArray(n) { j -> if (n == 1) 0.0 else variance * n / (n - 1) * ((if (i == j) 1.0 else 0.0) - 1.0 / n) } })
    val size get() = offset.size
    fun variance(level: Int) = cov[level][level]
    fun update(level: Int, g: Double, info: Double, den: Double) {
        val col = DoubleArray(offset.size) { cov[it][level] }
        for (i in offset.indices) offset[i] -= col[i] * g / den
        for (i in offset.indices) for (j in offset.indices) cov[i][j] -= col[i] * col[j] * info / den
    }
}

// ---------- skill rating (Elo with uncertainty) ----------
class SkillRating(var r: Double, var v: Double)

fun updateRating(skill: SkillRating, bank: LevelOffsets, cell: LevelOffsets, level: Int, b0: Double, vItem: Double, c: Double, correct: Boolean, p: EngineParams = std): Double {
    val a = aEff(vItem, p)
    val x = skill.r - (b0 + bank.offset[level] + cell.offset[level])
    val info = itemInfo(x, a, c, p)
    val g = scoreGradient(x, a, c, correct, p)
    val den = 1 + (skill.v + bank.variance(level) + cell.variance(level)) * info
    skill.r += skill.v * g / den
    skill.v = min(p.rating.maxVar, skill.v - skill.v * skill.v * info / den + p.rating.stepVar)
    bank.update(level, g, info, den)
    cell.update(level, g, info, den)
    return pCorrect(x, a, c, p)
}

/** Uncertainty grows while nothing is measured, at one speed for a rating and another for the result of a Check. */
fun drifted(variance: Double, days: Int, perDay: Double, most: Double = std.rating.maxVar) = min(most, variance + perDay * max(0, days))

// ---------- measured ability (EAP on a grid) ----------
class AbilityGrid(mean: Double, variance: Double, private val p: EngineParams = std) {
    private val t = DoubleArray(p.check.gridPoints) { p.check.gridFrom + p.check.gridStep * it }
    private val w = DoubleArray(t.size) { exp(-(t[it] - mean).pow(2) / (2 * variance)) }
    init { normalise() }
    private fun normalise() { val s = w.sum(); for (i in w.indices) w[i] /= s }
    fun update(b: Double, a: Double, c: Double, correct: Boolean) {
        for (i in w.indices) { val q = pCorrect(t[i] - b, a, c, p); w[i] *= if (correct) q else 1 - q }
        normalise()
    }
    fun mean() = w.indices.sumOf { w[it] * t[it] }
    fun se(): Double { val m = mean(); return sqrt(w.indices.sumOf { w[it] * (t[it] - m).pow(2) }) }
}

/** [EXPIRED]: left for too long, or ended by the person. */
enum class Stop { PRECISION, MAX_ITEMS, LOW_INFORMATION, POOL_EMPTY, EXPIRED }
fun stopReason(n: Int, se: Double, bestInfo: Double?, p: EngineParams = std): Stop? = when {
    n >= p.check.max -> Stop.MAX_ITEMS
    bestInfo == null -> Stop.POOL_EMPTY
    n >= p.check.min && se <= p.check.stopSe -> Stop.PRECISION
    n >= p.check.min && bestInfo < p.check.lowInfo -> Stop.LOW_INFORMATION
    else -> null
}

// ---------- mastery (BKT) ----------
fun isEvidence(b: Double, target: Double, correct: Boolean, slow: Boolean, p: EngineParams = std) = when {
    correct && slow -> false
    b < target - p.bkt.bandBelow -> !correct
    b > target + p.bkt.bandAbove -> correct
    else -> true
}
fun bktStep(pL: Double, correct: Boolean, c: Double, p: EngineParams = std): Double {
    val g = max(c, p.bkt.guessFloor); val s = p.bkt.slip
    val post = if (correct) pL * (1 - s) / (pL * (1 - s) + (1 - pL) * g) else pL * s / (pL * s + (1 - pL) * (1 - g))
    return (post + (1 - post) * p.bkt.T).coerceIn(p.bkt.low, p.bkt.high)
}

// ---------- review scheduling (FSRS-6) ----------
class Fsrs(private val p: EngineParams = std) {
    val w = p.fsrs.w
    val decay = -w[20]
    val factor = 0.9.pow(1 / decay) - 1
    fun recall(days: Int, s: Double) = (1 + factor * days / s).pow(decay)
    fun interval(s: Double, target: Double = p.fsrs.retention): Int = round(s / factor * (target.pow(1 / decay) - 1)).toInt().coerceIn(1, p.fsrs.maxInterval)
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
fun trainingDay(at: Instant, p: EngineParams = std): LocalDate = at.atZone(ZoneId.of(p.day.zone)).toLocalDate()
/** When that day is over. */
fun trainingEnd(day: LocalDate, p: EngineParams = std): Instant = day.plusDays(1).atStartOfDay(ZoneId.of(p.day.zone)).toInstant()

/** The day before the newest day in the log still counts as that day. An older one means that the clock was ahead. */
data class ResolvedDay(val day: LocalDate, val redateLaterRows: Boolean)
fun resolveDay(computed: LocalDate, lastDay: LocalDate?, p: EngineParams = std): ResolvedDay = when {
    lastDay == null || computed >= lastDay -> ResolvedDay(computed, false)
    computed >= lastDay.minusDays(p.day.clockBackDays.toLong()) -> ResolvedDay(lastDay, false)
    else -> ResolvedDay(computed, true)
}

enum class DayState { DONE, PENDING, REST, FROZEN, MISSED }
data class Streak(val current: Int, val best: Int, val freezeHalves: Int, val days: Map<LocalDate, DayState>)

/** @param reached the tier of each logged day. The three rules are asked per day, so a change never alters the past. */
fun evaluateStreak(
    reached: Map<LocalDate, Tier?>, today: LocalDate, isRest: (LocalDate) -> Boolean = { false }, minTier: (LocalDate) -> Tier = { Tier.LIGHT }, autoFreeze: (LocalDate) -> Boolean = { true }, p: EngineParams = std,
): Streak {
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
            DayState.DONE -> { cur++; best = max(best, cur); if (tier == Tier.BOLD) halves = min(p.streak.freezeMaxHalves, halves + 1) }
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
enum class Tier { LIGHT, MEDIUM, BOLD }
/** Shares of the time that is left after the blocks. Practice gets the rest. */
data class Mix(val review: Double = std.plan.reviewShare, val stretch: Double = std.plan.stretchShare)
enum class Stage { NEW, LEARN, PRACTISE, MAINTAIN }
/** [FREE] is work outside the plan. It never stands in one. */
enum class Kind { CHECK, REVIEW, EXAMPLE, PRACTICE, STRETCH, SPEED, BLOCK, FREE }
/** @property seconds the usual target time of its questions */
@Serializable data class SkillView(val id: String, val domain: String, val stage: Stage, val r: Double, val target: Double, val seconds: Int, val focus: Double, val practisedYesterday: Boolean)
@Serializable data class Due(val cardId: String, val skillId: String, val recall: Double, val seconds: Int)
data class Slot(val kind: Kind, val ref: String, val targetP: Double, val planned: Int)

fun cost(seconds: Int, p: EngineParams = std) = round(p.plan.costFactor * seconds + p.plan.costFixed).toInt()
fun priority(s: SkillView, p: EngineParams = std): Double {
    val stage = when (s.stage) { Stage.LEARN -> p.plan.learnWeight; Stage.PRACTISE -> p.plan.practiseWeight; Stage.MAINTAIN -> p.plan.maintainWeight; Stage.NEW -> 0.0 }
    val gap = (s.target + p.bkt.gate - s.r).coerceIn(0.0, p.plan.gapMax)
    return s.focus * stage * (p.plan.gapBase + gap) * (if (s.practisedYesterday) p.plan.yesterday else 1.0)
}

/**
 * @param examIn days until the test, or null when no date is set
 * @param tested skills that the layout of the test names, or empty
 */
fun composeDay(
    tier: Tier, skills: List<SkillView>, due: List<Due>, checkDomain: String?, examIn: Int? = null, tested: Set<String> = emptySet(), mix: Mix = Mix(), useBlocks: Boolean = true, p: EngineParams = std,
): List<Slot> {
    val t = p.tier(tier)
    val blocks = if (useBlocks) t.blocks.map { Slot(Kind.BLOCK, it.ref, 0.0, it.seconds) } else emptyList()
    val budget = t.budget - blocks.sumOf { it.planned }          // seconds left for the engine itself
    val review = mutableListOf<Slot>(); var spent = 0
    for (c in due.sortedWith(compareBy({ it.recall }, { it.cardId }))) {
        if (review.isNotEmpty() && spent + cost(c.seconds, p) > budget * mix.review) break
        review += Slot(Kind.REVIEW, c.cardId, p.plan.reviewP, cost(c.seconds, p)); spent += cost(c.seconds, p)
    }
    val speed = List(t.speed / p.speed.drillSeconds) { Slot(Kind.SPEED, "speed-${it + 1}", 0.0, p.plan.drillCost) }
    if (checkDomain != null && tier != Tier.LIGHT) return listOf(Slot(Kind.CHECK, checkDomain, 0.0, p.plan.checkCost)) + review + speed + blocks

    val closing = examIn != null && examIn in 0..p.plan.runUpDays
    val cover = closing && skills.any { it.id in tested }        // short run-up to a known test: cover its skills
    val pool = if (cover) skills.filter { it.id in tested } else skills
    val open = skills.count { it.stage == Stage.LEARN || it.stage == Stage.PRACTISE }
    val started = skills.filter { it.stage != Stage.NEW }.groupingBy { it.domain }.eachCount().toMutableMap()
    val waiting = pool.filter { it.stage == Stage.NEW }.toMutableList()
    val fill = max(0, t.skills - open)                           // a thin start opens several at once
    val backlog = review.size < due.size                         // clear reviews before opening anything new
    val room = when {
        closing && examIn <= 1 -> if (pool.all { it.stage == Stage.NEW }) t.skills else 0
        cover -> (waiting.size + examIn - 2) / (examIn - 1)      // spread what is left over the days left, rounded up
        backlog -> 0
        closing -> min(fill, max(0, t.openCap - open))
        else -> min(max(t.newPerDay, fill), max(0, t.openCap - open))
    }
    val fresh = mutableListOf<SkillView>(); var free = budget * (1 - mix.stretch) - spent - t.speed
    while (fresh.size < room && waiting.isNotEmpty()) {
        val s = waiting.minWith(compareBy({ -it.focus }, { started[it.domain] ?: 0 }, { it.id }))
        val need = p.plan.exampleCost + p.plan.newSkillQuestions * cost(s.seconds, p)
        if (need > free && fresh.isNotEmpty()) break
        free -= need; fresh += s; waiting -= s; started.merge(s.domain, 1, Int::plus)
    }
    val examples = fresh.map { Slot(Kind.EXAMPLE, it.id, 0.0, p.plan.exampleCost) }

    val chosen = fresh.map { it.copy(stage = Stage.LEARN) }.toMutableList()
    for (s in pool.filter { it.stage != Stage.NEW }.sortedWith(compareBy({ -priority(it, p) }, { it.id }))) {
        if (chosen.size >= t.skills || (fresh.isNotEmpty() && cost(s.seconds, p) > free)) break
        chosen += s; free -= cost(s.seconds, p)                  // never at the expense of a new skill
    }
    val stretchable = chosen.filter { it.stage != Stage.LEARN }
    val stretchBudget = if (stretchable.isEmpty()) 0.0 else budget * mix.stretch
    val practiceBudget = budget - spent - t.speed - p.plan.exampleCost * examples.size - stretchBudget
    fun deal(seconds: Double, from: List<SkillView>, kind: Kind): List<Slot> {
        val slots = mutableListOf<Slot>(); var left = seconds; var i = 0
        while (from.isNotEmpty()) {
            val s = from[i++ % from.size]; val cst = cost(s.seconds, p)
            if (left < cst / 2.0) break
            slots += Slot(kind, s.id, if (kind == Kind.STRETCH) p.plan.stretchP else practiceP(tier, s.stage, p), cst); left -= cst
        }
        return slots
    }
    val practice = deal(practiceBudget, chosen, Kind.PRACTICE)
    val stretch = ArrayDeque(deal(stretchBudget, stretchable, Kind.STRETCH))
    val mixed = mutableListOf<Slot>()
    practice.forEachIndexed { i, s -> mixed += s; if ((i + 1) % p.plan.stretchEvery == 0 && stretch.isNotEmpty()) mixed += stretch.removeFirst() }
    mixed += stretch
    return review + examples + mixed + speed + blocks
}

/** How often a practice question should go right. */
fun practiceP(tier: Tier, stage: Stage, p: EngineParams = std) = if (stage == Stage.LEARN || stage == Stage.NEW) p.plan.learnP else p.tier(tier).targetP

/** @param finishedPlanOf the tier whose plan was finished, or null */
fun tierReached(credit: Int, finishedPlanOf: Tier?, p: EngineParams = std): Tier? = Tier.entries.lastOrNull { credit >= p.tier(it).finish || (finishedPlanOf != null && it <= finishedPlanOf) }

// ---------- position readiness ----------
/** Standard normal distribution, Abramowitz and Stegun 26.2.17, with an error below 7.5e-8. */
fun phi(z: Double): Double {
    val t = 1 / (1 + 0.2316419 * abs(z))
    val tail = exp(-z * z / 2) / sqrt(2 * PI) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
    return if (z >= 0) 1 - tail else tail
}
fun focusWeights(weight: DoubleArray, theta: DoubleArray, bar: Double, p: EngineParams = std): DoubleArray {
    val gain = gains(weight, theta, bar, p); val sum = gain.sum()
    return if (sum == 0.0) DoubleArray(weight.size) { 1.0 } else DoubleArray(weight.size) { (p.pos.focusLow + p.pos.focusSlope * gain[it] / sum).coerceIn(p.pos.focusLow, p.pos.focusHigh) }
}
fun gains(weight: DoubleArray, theta: DoubleArray, bar: Double, p: EngineParams = std) = DoubleArray(weight.size) { weight[it] * max(0.0, bar + p.pos.gapMargin - theta[it]) }
data class Composite(val value: Double, val variance: Double)
fun composite(weight: DoubleArray, theta: DoubleArray, se: DoubleArray, speedIndex: Double, timed: Int, timeScored: Boolean, p: EngineParams = std): Composite {
    val z = weight.indices.sumOf { weight[it] * theta[it] }
    val v = weight.indices.sumOf { (weight[it] * se[it]).pow(2) }
    if (!timeScored) return Composite(z, v)
    val zs = (-speedIndex / p.speed.sd).coerceIn(-p.pos.speedClamp, p.pos.speedClamp); val wa = p.pos.accuracyWeight; val ws = p.pos.speedWeight
    return Composite(wa * z + ws * zs, wa * wa * v + ws * ws / timed.coerceIn(1, p.pos.speedCountMax))
}
fun readiness(c: Composite, bar: Double, shift: Double, shiftVar: Double) = phi((c.value + shift - bar) / sqrt(c.variance + shiftVar))
