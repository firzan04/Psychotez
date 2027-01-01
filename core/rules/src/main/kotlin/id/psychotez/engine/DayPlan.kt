package id.psychotez.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/** The rules of training that hold from a day on. */
@Serializable
data class TrainingRule(
    val tier: Tier = Tier.MEDIUM, val review: Double = EngineParams.current.plan.reviewShare, val stretch: Double = EngineParams.current.plan.stretchShare, val blocks: Boolean = true,
    /** 1 is Monday, 7 is Sunday. */
    val rest: Set<Int> = emptySet(), val minTier: Tier = Tier.LIGHT, val autoFreeze: Boolean = true,
)

/** Everything a plan is made from. It is saved with the plan, so that another tier can be worked out later on the same day. */
@Serializable
data class PlanInput(
    val skills: List<SkillView>, val due: List<Due>, val check: AbilityDomain? = null, val examIn: Int? = null, val tested: Set<String> = emptySet(), val review: Double, val stretch: Double, val blocks: Boolean, val drills: List<String>,
)

enum class SlotState { OPEN, DONE, CLOSED }
/**
 * @property itemId the question that this slot shows now
 * @property extra added by "Do more", so the plan can be finished without it
 * @property replaced how many of its questions were broken or tapped away
 * @property credited seconds that it brought so far
 */
data class PlanSlot(val id: String, val day: LocalDate, val position: Int, val kind: Kind, val ref: String, val targetP: Double, val planned: Int, val state: SlotState = SlotState.OPEN, val itemId: String? = null, val extra: Boolean = false, val replaced: Int = 0, val credited: Int = 0)

class Planner(private val m: EngineMemory, private val meter: PositionMeter = PositionMeter(m), private val picker: Picker = Picker(m)) {
    private val p = m.p

    fun views(day: LocalDate, focus: Map<AbilityDomain, Double>): List<SkillView> = m.library.skills.values.filter { it.domain != AbilityDomain.SPEED }.mapNotNull { f ->
        val s = m.skills[f.id]; val stage = s?.stage ?: Stage.NEW
        if (stage == Stage.NEW && f.items.size < p.plan.minActive || !picker.hasQuestion(f.id, day)) return@mapNotNull null
        SkillView(f.id, f.domain.name, stage, m.rating(f.id, day).r, m.target(f.id), f.seconds, focus.getValue(f.domain), s?.lastDay == day.minusDays(1))
    }.sortedBy { it.id }

    /** Cards that are due, weakest memory first. A method rests while its skill has no question, and a fact while its question is out of use. */
    fun due(day: LocalDate): List<Due> = m.cards.values.filter { it.due <= day && (if (it.fact) m.library[it.itemId]?.active == true else m.library.skills[it.skillId] != null) }
        .map { c -> Due(c.id, c.skillId, m.recall(c, day), if (c.fact) m.library[c.itemId]!!.seconds else m.library.skills.getValue(c.skillId).seconds) }.sortedWith(compareBy({ it.recall }, { it.cardId }))

    /** @param check the domain of the Check that the person accepted for today */
    fun input(day: LocalDate, rule: TrainingRule, target: Target?, check: AbilityDomain? = null): PlanInput {
        val exam = target?.exam?.let { ChronoUnit.DAYS.between(day, it).toInt() }?.takeIf { it >= 0 }
        return PlanInput(views(day, meter.focus(target)), due(day), check, exam, target?.tested.orEmpty(), rule.review, rule.stretch, rule.blocks, drillOrder())
    }
    /** Least recently done first. */
    fun drillOrder(): List<String> = DRILLS.sortedWith(compareBy({ m.skills[it]?.lastDay ?: LocalDate.MIN }, { m.skills[it]?.speedCount ?: 0 }, { DRILLS.indexOf(it) }))

    fun slots(input: PlanInput, tier: Tier): List<Slot> {
        var drill = 0
        return composeDay(tier, input.skills, input.due, input.check?.name, input.examIn, input.tested, Mix(input.review, input.stretch), input.blocks, p)
            .map { if (it.kind == Kind.SPEED) it.copy(ref = input.drills[drill++ % input.drills.size]) else it }
    }
    fun plan(day: LocalDate, input: PlanInput, tier: Tier, id: () -> String): List<PlanSlot> = slots(input, tier).mapIndexed { i, s -> PlanSlot(id(), day, i, s.kind, s.ref, s.targetP, s.planned) }

    /** The plan of another tier, in which everything that was finished stays finished. */
    fun change(day: LocalDate, input: PlanInput, tier: Tier, old: List<PlanSlot>, id: () -> String): List<PlanSlot> {
        val left = old.sortedWith(compareBy({ it.state == SlotState.OPEN }, { it.itemId == null }, { it.position })).toMutableList()
        val fresh = slots(input, tier).mapIndexed { i, s ->
            val same = left.firstOrNull { it.kind == s.kind && it.ref == s.ref && (it.state != SlotState.OPEN || !it.extra) }?.also { left -= it }
            same?.copy(position = i, targetP = s.targetP, planned = s.planned, extra = false) ?: PlanSlot(id(), day, i, s.kind, s.ref, s.targetP, s.planned)
        }
        val kept = left.filter { it.state != SlotState.OPEN || it.extra }.sortedBy { it.position }
        return fresh + kept.mapIndexed { i, s -> s.copy(position = fresh.size + i, extra = true) }
    }

    /** More practice after the plan, for about five minutes. */
    fun more(day: LocalDate, tier: Tier, target: Target?, from: Int, id: () -> String): List<PlanSlot> {
        val skills = views(day, meter.focus(target)).filter { it.stage != Stage.NEW }.sortedWith(compareBy({ -priority(it, p) }, { it.id })).take(p.tier(tier).skills); if (skills.isEmpty()) return emptyList()
        val out = mutableListOf<PlanSlot>(); var left = p.plan.moreSeconds
        while (left > 0) { val s = skills[out.size % skills.size]; val c = cost(s.seconds, p); out += PlanSlot(id(), day, from + out.size, Kind.PRACTICE, s.id, practiceP(tier, s.stage, p), c, extra = true); left -= c }
        return out
    }

    /** The skill that helps out when the one of a slot has no question left. */
    fun instead(day: LocalDate, target: Target?, not: Set<String>): String? = views(day, meter.focus(target)).filter { it.stage != Stage.NEW && it.id !in not }.minWithOrNull(compareBy({ -priority(it, p) }, { it.id }))?.id

    /** The domain to offer a Check in, when enough days were trained since the last one. */
    fun checkOffer(day: LocalDate, target: Target?, measured: Collection<Measured>): AbilityDomain? {
        if (target?.exam != null && ChronoUnit.DAYS.between(day, target.exam) in 0..p.plan.runUpDays) return null
        val last = measured.maxOfOrNull { it.day }
        if (m.days.count { (d, l) -> (last == null || d > last) && (l.finished ?: tierReached(l.credit, null, p))?.let { it >= Tier.MEDIUM } == true } < p.check.everyDays) return null
        return checkable(day, measured).maxWithOrNull(compareBy({ meter.focus(target).getValue(it) * sqrt(m.abilities[it]?.let { a -> m.abilityVariance(a, day) } ?: p.check.priorVar) }, { -it.ordinal }))
    }
    /** Domains that can be measured today: enough new questions, and no Check in them lately. */
    fun checkable(day: LocalDate, measured: Collection<Measured>): List<AbilityDomain> = AbilityDomain.entries.filter { d -> d.measured && measured.none { it.domain == d && ChronoUnit.DAYS.between(it.day, day) < p.check.domainGapDays } && picker.enoughForCheck(d) }

    /** How many skills of the layout each tier would open by the day of the test, without reviews in the way. */
    fun forecast(input: PlanInput, tier: Tier): Int {
        var skills = input.skills; var opened = 0
        for (left in (input.examIn ?: return 0) downTo 1) {
            val fresh = composeDay(tier, skills, emptyList(), null, left, input.tested, Mix(input.review, input.stretch), input.blocks, p).filter { it.kind == Kind.EXAMPLE }.map { it.ref }.toSet()
            opened += fresh.count { it in input.tested || input.tested.isEmpty() }; skills = skills.map { if (it.id in fresh) it.copy(stage = Stage.LEARN) else it }
        }
        return opened
    }

    companion object { val DRILLS = listOf("spd.compare", "spd.scan", "spd.symbol_code") }
}

/** The tier that a finished plan earns: every slot is over, and most of its seconds were credited. */
fun finishedPlan(slots: List<PlanSlot>, tier: Tier, p: EngineParams): Tier? {
    val own = slots.filter { !it.extra }
    return tier.takeIf { own.isNotEmpty() && own.none { it.state == SlotState.OPEN } && slots.sumOf { it.credited } >= p.plan.finishedPlan * own.sumOf { it.planned } }
}

/** @property leftover reviews that were due and did not fit, or were not done */
data class PastDay(val chosen: Tier, val reached: Tier?, val leftover: Int, val practiceRight: Int, val practiceAll: Int)
/** Another tier that would suit the last days better. The app only suggests it. */
fun suggestTier(days: List<PastDay>, p: EngineParams): Tier? {
    val last = days.takeLast(p.plan.suggestDays); if (last.size < p.plan.suggestDays) return null
    val now = last.last().chosen; val hit = last.count { d -> d.reached?.let { it >= d.chosen } == true }; val all = last.sumOf { it.practiceAll }
    return when {
        hit <= p.plan.suggestLower -> Tier.entries.getOrNull(now.ordinal - 1)
        hit >= p.plan.suggestHigher && last.all { it.leftover == 0 } && all > 0 && last.sumOf { it.practiceRight } >= p.plan.suggestSuccess * all -> Tier.entries.getOrNull(now.ordinal + 1)
        else -> null
    }
}

/** What free practice and blocks may count: never more than three times the usual time of a question. */
fun activeCredit(millis: Long, seconds: Int?, p: EngineParams): Int = (millis / 1000.0).coerceAtMost(if (seconds != null && seconds > 0) p.credit.questionFactor * seconds else p.credit.questionSeconds.toDouble()).let { max(0, it.toInt()) }

/** How honest the predictions are: the mean squared error, and the average gap between predicted and real success in equal bins. */
data class Honesty(val count: Int, val brier: Double, val error: Double, val alarm: Boolean, val bins: List<Triple<Double, Double, Int>>)
fun honesty(predictions: List<Pair<Double, Boolean>>, p: EngineParams): Honesty {
    val last = predictions.takeLast(p.mon.window); if (last.isEmpty()) return Honesty(0, 0.0, 0.0, false, emptyList())
    val bins = last.groupBy { (it.first * p.mon.bins).toInt().coerceIn(0, p.mon.bins - 1) }.toSortedMap().values.map { b -> Triple(b.map { it.first }.average(), b.count { it.second }.toDouble() / b.size, b.size) }
    val error = bins.sumOf { (q, hit, n) -> n * kotlin.math.abs(q - hit) } / last.size
    return Honesty(last.size, last.sumOf { (q, right) -> (q - if (right) 1 else 0).let { it * it } } / last.size, error, error > p.mon.alarm, bins)
}
