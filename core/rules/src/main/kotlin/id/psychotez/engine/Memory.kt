package id.psychotez.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.TreeMap
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** What an answer may be used for. The earlier class wins when several fit: VOID, AIDED, REPEAT, RAPID, SCORED. */
enum class AnswerClass { SCORED, REPEAT, AIDED, RAPID, VOID }

/** The chance that the engine expected, and what it was worked out from. */
data class Prediction(val p: Double, val rating: Double?, val difficulty: Double, val variance: Double)

/**
 * One row of the log. Nothing in it is ever changed.
 * @property itemId null for a worked example, a drill and the closing row of a block
 * @property seconds the target time of the question
 * @property credit more than 0 only when this row closes a slot, a block or free practice
 */
data class Attempt(
    val id: String, val seq: Long, val kind: Kind, val day: LocalDate, val at: Long,
    val itemId: String? = null, val skillId: String? = null, val cardId: String? = null, val slotId: String? = null, val checkId: String? = null,
    val cls: AnswerClass = AnswerClass.SCORED, val correct: Boolean? = null, val guessed: Boolean = false, val drillRight: Int? = null, val drillWrong: Int? = null,
    val millis: Long = 0, val seconds: Int = 0, val credit: Int = 0, val planFinished: Tier? = null, val before: Prediction? = null,
)

fun classify(broken: Boolean, aided: Boolean, seen: Boolean, millis: Long, seconds: Int, p: EngineParams) = when {
    broken -> AnswerClass.VOID
    aided -> AnswerClass.AIDED
    seen -> AnswerClass.REPEAT
    millis < max(p.answers.rapidFloorMs.toDouble(), p.answers.rapidShare * seconds * 1000) -> AnswerClass.RAPID
    else -> AnswerClass.SCORED
}

/** @property templates kinds of questions that already counted on [evidenceDay] */
data class SkillState(
    val id: String, val rating: Double, val ratingVar: Double, val pLearned: Double, val stage: Stage, val evidence: Int = 0, val evidenceDays: Int = 0, val evidenceDay: LocalDate? = null, val templates: Set<String> = emptySet(),
    val lastFour: String = "", val speed: Double = 0.0, val speedCount: Int = 0, val lastDay: LocalDate? = null,
)
data class AbilityState(val domain: AbilityDomain, val mean: Double, val variance: Double, val day: LocalDate, val at: Long, val checkId: String)
/** @property missSlot the slot in which its question was missed and a second one decides */
data class Card(val id: String, val fact: Boolean, val skillId: String, val itemId: String?, val stability: Double, val difficulty: Double, val lastDay: LocalDate, val interval: Int, val reps: Int = 1, val lapses: Int = 0, val missSlot: String? = null) {
    val due: LocalDate get() = lastDay.plusDays(interval.toLong())
    companion object { fun method(skill: String) = "M:$skill"; fun fact(item: String) = "F:$item" }
}
data class DayLog(val credit: Int = 0, val finished: Tier? = null, val lastAt: Long = 0, val redated: Boolean = false)
data class Seen(val day: LocalDate, val seq: Long)

data class CheckStart(val id: String, val domain: AbilityDomain, val placement: Boolean, val seed: Long, val day: LocalDate)
data class CheckAnswer(val itemId: String, val b: Double, val variance: Double, val guess: Double, val correct: Boolean, val cls: AnswerClass, val mean: Double, val se: Double)
/** @property used whether it changed the measured ability */
data class CheckResult(val start: CheckStart, val reason: Stop, val answers: List<CheckAnswer>, val mean: Double, val se: Double, val lowEffort: Boolean, val used: Boolean)

/** How hard a question is now. @property cov what is still unknown about its level */
data class Hardness(val b: Double, val vItem: Double, val cov: Double, val guess: Double)

/** A Check that is running. Difficulties are read once, when it starts. */
class RunningCheck internal constructor(val start: CheckStart, prior: Pair<Double, Double>, internal val frozen: Map<String, LevelOffsets>, private val p: EngineParams) {
    private val grid = AbilityGrid(prior.first, prior.second, p)
    val answers = mutableListOf<CheckAnswer>()
    internal val rows = mutableListOf<Attempt>()
    val mean get() = grid.mean(); val se get() = grid.se()
    /** Questions that were shown, also those that had to be replaced. */
    val shown = linkedSetOf<String>()
    val lowEffort get() = answers.count { it.cls == AnswerClass.RAPID } >= p.check.lowEffort
    internal fun answer(a: Attempt, h: Hardness) {
        val v = h.vItem + h.cov; val right = a.correct == true
        grid.update(h.b, aEff(v, p), h.guess, right)
        answers += CheckAnswer(a.itemId!!, h.b, v, h.guess, right, a.cls, mean, se); rows += a
    }
}

/**
 * Everything the engine knows about one person. It changes only through [apply], [startCheck], [endCheck] and [aim], in the order of the
 * log. That is why working through the whole log again gives the same state.
 */
class EngineMemory(val library: Library) {
    val p = library.p
    private val fsrs = Fsrs(p)
    /** Corrections of the levels of a bank, and of one skill in a bank under `bank|skill`. */
    val ladders = HashMap<String, LevelOffsets>()
    val skills = HashMap<String, SkillState>()
    val abilities = HashMap<AbilityDomain, AbilityState>()
    val cards = HashMap<String, Card>()
    val days = TreeMap<LocalDate, DayLog>()
    /** When a question, and when a kind of question, was shown last. */
    val seen = HashMap<String, Seen>()
    val templates = HashMap<String, Long>()
    /** Results of the Checks that are over. Kept until [results] is emptied by the one who saves them. */
    val results = mutableListOf<CheckResult>()
    var check: RunningCheck? = null
    /** The hardest level that counts as learned: the bar of the chosen position, or null. */
    var bar: Double? = null

    /** What changed since somebody last cleared it. */
    class Touched { val ladders = mutableSetOf<String>(); val skills = mutableSetOf<String>(); val abilities = mutableSetOf<AbilityDomain>(); val cards = mutableSetOf<String>(); val days = mutableSetOf<LocalDate>(); fun clear() { ladders.clear(); skills.clear(); abilities.clear(); cards.clear(); days.clear() } }
    val touched = Touched()

    // ---------- difficulty ----------
    private fun ladder(scope: String, size: Int, variance: Double) = ladders[scope] ?: LevelOffsets(size, variance)
    private fun bank(r: Rung) = ladder(r.bank, r.size, p.diff.varBank)
    private fun cell(r: Rung) = ladder(r.skillScope, r.size, p.diff.varSkill)
    fun hardness(i: EngineItem): Hardness = hardness(i, null)
    private fun hardness(i: EngineItem, frozen: Map<String, LevelOffsets>?): Hardness {
        val r = library.scale.rung(i); val v = library.scale.vItem(i); val c = library.scale.guess(i)
        if (r == null) return Hardness(library.scale.b0(i), v, 0.0, c)
        val g = frozen?.get(r.bank) ?: if (frozen != null) LevelOffsets(r.size, p.diff.varBank) else bank(r)
        val d = frozen?.get(r.skillScope) ?: if (frozen != null) LevelOffsets(r.size, p.diff.varSkill) else cell(r)
        return Hardness(r.b0 + g.offset[r.index] + d.offset[r.index], v, g.variance(r.index) + d.variance(r.index), c)
    }
    fun hardnessIn(c: RunningCheck, i: EngineItem) = hardness(i, c.frozen)

    /** The difficulty at which a skill counts as learned. */
    fun target(skill: String): Double = min((bar ?: p.bkt.target).let { if (bar == null) it else it.coerceIn(p.bkt.targetFrom, p.bkt.targetTo) }, library.skills[skill]?.hardest ?: Double.MAX_VALUE)

    /** The rating of a skill on a day, or the one it would start with. */
    fun rating(skill: String, day: LocalDate): SkillRating = skills[skill]?.let { SkillRating(it.rating, drifted(it.ratingVar, idle(it.lastDay, day), p.rating.driftVar, p.rating.maxVar)) } ?: startRating(skill, day)
    private fun startRating(skill: String, day: LocalDate): SkillRating {
        val a = p.domainOf(skill)?.let { abilities[it] } ?: return SkillRating(p.rating.startOffset, p.rating.startVar)
        return SkillRating(a.mean + p.rating.startOffset, min(p.rating.maxVar, abilityVariance(a, day) + p.rating.addedVar))
    }
    /** Days on which nothing was practised between two days. */
    private fun idle(last: LocalDate?, day: LocalDate) = if (last == null) 0 else max(0, between(last, day) - 1)
    private fun between(a: LocalDate, b: LocalDate) = ChronoUnit.DAYS.between(a, b).toInt()
    fun abilityVariance(a: AbilityState, day: LocalDate) = drifted(a.variance, between(a.day, day), p.check.driftVar, p.check.priorVar)

    /** The chance that the next answer to this question is right, with everything that is unsure taken into account. */
    fun predict(i: EngineItem, day: LocalDate): Prediction {
        val h = hardness(i); val r = rating(i.skill, day); val v = h.vItem + h.cov + r.v
        return Prediction(pCorrect(r.r - h.b, aEff(v, p), h.guess, p), r.r, h.b, v)
    }

    // ---------- the log ----------
    fun apply(row: Attempt) {
        val item = library[row.itemId]
        val a = if (item?.badKey == true) row.copy(cls = AnswerClass.VOID) else row
        log(a)
        if (a.itemId != null) { seen[a.itemId] = Seen(a.day, a.seq); templates[item?.template ?: a.itemId] = a.seq }
        when (a.kind) {
            Kind.CHECK -> check?.takeIf { it.start.id == a.checkId && a.itemId != null }?.let { c ->
                c.shown += a.itemId!!
                if (item != null && (a.cls == AnswerClass.SCORED || a.cls == AnswerClass.RAPID)) c.answer(a, hardnessIn(c, item))
            }
            Kind.EXAMPLE -> a.skillId?.let { open(it, a.day) }
            Kind.SPEED -> drill(a)
            Kind.PRACTICE, Kind.STRETCH -> {
                if (a.cls == AnswerClass.SCORED && item != null) { learn(item, a); cardsAfter(item, a); pace(item.skill, a) } else touch(a)
            }
            Kind.REVIEW -> review(a, item)
            Kind.BLOCK, Kind.FREE -> Unit
        }
    }

    /** Adds the credit to its day. A day earlier than the one before means that the clock was ahead, so later days are moved here. */
    private fun log(a: Attempt) {
        var redated = false; var old = days[a.day] ?: DayLog()
        while (days.isNotEmpty() && days.lastKey() > a.day) {
            val (day, e) = days.pollLastEntry()!!; touched.days += day; redated = true
            old = DayLog(old.credit + e.credit, listOfNotNull(old.finished, e.finished).maxOrNull(), max(old.lastAt, e.lastAt), true)
        }
        days[a.day] = DayLog(old.credit + a.credit, listOfNotNull(old.finished, a.planFinished).maxOrNull(), a.at, old.redated || redated); touched.days += a.day
        if (redated) moveBack(a.day)
    }
    private fun moveBack(day: LocalDate) {
        skills.values.filter { (it.lastDay ?: day) > day || (it.evidenceDay ?: day) > day }.forEach { put(it.copy(lastDay = it.lastDay?.coerceAtMost(day), evidenceDay = it.evidenceDay?.coerceAtMost(day))) }
        cards.values.filter { it.lastDay > day }.forEach { put(it.copy(lastDay = day)) }
        abilities.values.filter { it.day > day }.forEach { abilities[it.domain] = it.copy(day = day); touched.abilities += it.domain }
        seen.entries.filter { it.value.day > day }.forEach { it.setValue(it.value.copy(day = day)) }
    }

    private fun put(s: SkillState) { skills[s.id] = s; touched.skills += s.id }
    private fun put(c: Card) { cards[c.id] = c; touched.cards += c.id }

    /** Opens a skill. It starts a little below the measured ability of its domain, because the format is new. */
    private fun open(skill: String, day: LocalDate): SkillState {
        skills[skill]?.takeIf { it.stage != Stage.NEW }?.let { s -> return s.copy(ratingVar = rating(skill, day).v, lastDay = day).also(::put) }
        val r = startRating(skill, day)
        return SkillState(skill, r.r, r.v, p.bkt.L0, Stage.LEARN, lastDay = day).also(::put)
    }
    /** Practice that says nothing about ability still counts as practice. */
    private fun touch(a: Attempt) { val s = skills[a.skillId ?: return] ?: return; if (a.cls == AnswerClass.REPEAT || a.cls == AnswerClass.AIDED) put(s.copy(ratingVar = rating(s.id, a.day).v, lastDay = a.day)) }

    /** Rating and difficulty first, then mastery with the new rating as the gate. */
    private fun learn(item: EngineItem, a: Attempt) {
        val s = open(item.skill, a.day); val right = a.correct == true; val h = hardness(item)
        val rating = SkillRating(s.rating, s.ratingVar); val r = library.scale.rung(item)
        if (r == null) updateRating(rating, LevelOffsets(1, 0.0), LevelOffsets(1, 0.0), 0, library.scale.b0(item), h.vItem, h.guess, right, p)
        else {
            val g = bank(r); val d = cell(r)
            updateRating(rating, g, d, r.index, r.b0, h.vItem, h.guess, right, p)
            ladders[r.bank] = g; ladders[r.skillScope] = d; touched.ladders += r.bank; touched.ladders += r.skillScope
        }
        val target = target(item.skill); val slow = a.seconds > 0 && a.millis > p.bkt.slow * a.seconds * 1000
        val today = if (s.evidenceDay == a.day) s.templates else emptySet()
        val counts = isEvidence(h.b, target, right, slow, p) && (p.bkt.perTemplate <= 0 || item.template !in today)
        var n = s.copy(rating = rating.r, ratingVar = rating.v, lastFour = (s.lastFour + if (right) '1' else '0').takeLast(p.bkt.learnOf))
        if (counts) n = n.copy(pLearned = bktStep(s.pLearned, right, h.guess, p), evidence = s.evidence + 1, evidenceDays = s.evidenceDays + if (s.evidenceDay == a.day) 0 else 1, evidenceDay = a.day, templates = today + item.template)
        n = when (n.stage) {
            Stage.NEW, Stage.LEARN -> if (n.lastFour.count { it == '1' } >= p.bkt.learnRight) n.copy(stage = Stage.PRACTISE) else n
            Stage.PRACTISE -> if (n.pLearned >= p.bkt.mastery && n.rating >= target + p.bkt.gate && n.evidence >= enough(item.skill) && n.evidenceDays >= p.bkt.minDays) n.copy(stage = Stage.MAINTAIN) else n
            Stage.MAINTAIN -> if (n.pLearned < p.bkt.lapse) n.copy(stage = Stage.PRACTISE) else n
        }
        put(n)
    }
    /** Answers that must have counted before a skill is learned. A skill with few kinds of questions needs fewer. */
    fun enough(skill: String): Int = (library.skills[skill]?.templates ?: 0).let { if (it < p.bkt.thinTemplates) (it / 2).coerceIn(p.bkt.thinMin, p.bkt.minEvidence) else p.bkt.minEvidence }

    /** Correct answers after the first stage show how fast the person is. */
    private fun pace(skill: String, a: Attempt) {
        val s = skills[skill] ?: return
        if (a.correct != true || s.stage == Stage.LEARN || a.seconds <= 0) return
        put(s.copy(speed = pace(s.speed, a.millis / 1000.0 / a.seconds), speedCount = s.speedCount + 1))
    }
    private fun pace(old: Double, ratio: Double) = (1 - p.speed.weight) * old + p.speed.weight * ln(max(ratio, 1e-6)).coerceIn(-p.speed.clamp, p.speed.clamp)
    private fun drill(a: Attempt) {
        val s = skills[a.skillId ?: return] ?: startRating(a.skillId, a.day).let { SkillState(a.skillId, it.r, it.v, p.bkt.L0, Stage.NEW) }
        val net = max(1, (a.drillRight ?: 0) - (a.drillWrong ?: 0))
        put(if (a.seconds <= 0 || a.cls == AnswerClass.VOID) s.copy(lastDay = a.day) else s.copy(speed = pace(s.speed, p.speed.drillSeconds.toDouble() / (net * a.seconds)), speedCount = s.speedCount + 1, lastDay = a.day))
    }

    // ---------- reviews ----------
    private fun cardsAfter(item: EngineItem, a: Attempt) {
        fact(item, a)
        val id = Card.method(item.skill); if (id in cards) return
        if (a.correct != true) put(newCard(id, false, item.skill, null, 1, a.day)) else if (skills[item.skill]?.stage == Stage.MAINTAIN) put(newCard(id, false, item.skill, null, 3, a.day))
    }
    private fun fact(item: EngineItem, a: Attempt) {
        if (!item.exact || Card.fact(item.id) in cards || (a.correct == true && !a.guessed)) return
        put(newCard(Card.fact(item.id), true, item.skill, item.id, if (a.correct == true) 2 else 1, a.day))
    }
    private fun newCard(id: String, fact: Boolean, skill: String, item: String?, grade: Int, day: LocalDate) = fsrs.firstS(grade).let { Card(id, fact, skill, item, it, fsrs.firstD(grade), day, fsrs.interval(it), lapses = if (grade == 1) 1 else 0) }

    private fun review(a: Attempt, item: EngineItem?) {
        if (a.cls == AnswerClass.RAPID || a.cls == AnswerClass.VOID) return
        if (a.cls == AnswerClass.SCORED && item != null) { learn(item, a); fact(item, a); pace(item.skill, a) } else touch(a)
        val c = cards[a.cardId ?: return] ?: return
        val right = a.correct == true; val slow = a.seconds > 0 && a.millis > p.review.hard * a.seconds * 1000; val confirming = !c.fact && c.missSlot != null && c.missSlot == a.slotId
        val grade = when {
            a.cls == AnswerClass.AIDED -> 1
            !right -> if (c.fact || confirming) 1 else { put(c.copy(missSlot = a.slotId)); return }
            confirming || slow || a.guessed -> 2
            c.fact && a.seconds > 0 && a.millis <= p.review.easy * a.seconds * 1000 -> 4
            else -> 3
        }
        grade(c, grade, a.day)
    }
    /** A missed question of a method brings one more from the same skill before the card is graded. */
    fun needsSecond(cardId: String?, slotId: String?) = cardId != null && slotId != null && cards[cardId]?.missSlot == slotId
    fun recall(c: Card, day: LocalDate) = fsrs.recall(max(0, between(c.lastDay, day)), c.stability)
    private fun grade(c: Card, grade: Int, day: LocalDate) {
        val t = between(c.lastDay, day)
        if (t <= 0) { put(c.copy(missSlot = null)); return }           // one grade a day
        val s = fsrs.nextS(c.difficulty, c.stability, fsrs.recall(t, c.stability), grade)
        put(c.copy(stability = s, difficulty = fsrs.nextD(c.difficulty, grade), lastDay = day, interval = fsrs.interval(s), reps = c.reps + 1, lapses = c.lapses + if (grade == 1) 1 else 0, missSlot = null))
    }

    // ---------- measuring ----------
    fun startCheck(s: CheckStart): RunningCheck {
        val prior = abilities[s.domain]?.let { it.mean to abilityVariance(it, s.day) } ?: (p.check.priorMean to p.check.priorVar)
        return RunningCheck(s, prior, ladders.mapValues { (_, l) -> LevelOffsets(l.offset.copyOf(), Array(l.size) { l.cov[it].copyOf() }) }, p).also { check = it }
    }
    /** Ends the running Check, gives its answers to practice, and returns its result. */
    fun endCheck(reason: Stop, at: Long): CheckResult? {
        val c = check ?: return null; check = null
        val enough = c.answers.size >= (if (c.start.placement) p.check.placement else p.check.min) || (reason == Stop.POOL_EMPTY && c.answers.isNotEmpty())
        val result = CheckResult(c.start, reason, c.answers.toList(), c.mean, c.se, c.lowEffort, enough && !c.lowEffort)
        val day = c.rows.lastOrNull()?.day ?: c.start.day
        if (result.used) { abilities[c.start.domain] = AbilityState(c.start.domain, result.mean, result.se * result.se, day, at, c.start.id); touched.abilities += c.start.domain }
        for (a in c.rows) { val item = library[a.itemId] ?: continue; if (a.cls == AnswerClass.SCORED && item.skill in skills) { learn(item, a); pace(item.skill, a) } }
        results += result
        return result
    }
    /** A new target position, or none. */
    fun aim(bar: Double?) { this.bar = bar }
}
