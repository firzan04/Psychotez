package id.psychotez.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.random.Random

/** Chooses questions. The same memory, day and seed give the same choice, in whatever order the questions arrived. */
class Picker(private val m: EngineMemory) {
    private val p = m.p
    private val library = m.library

    private fun age(i: EngineItem, day: LocalDate): Long? = m.seen[i.id]?.let { ChronoUnit.DAYS.between(it.day, day) }
    private fun fits(i: EngineItem, day: LocalDate) = age(i, day).let { it == null || it >= p.answers.repeatAfterDays }
    /** Whether practice still has a question of this skill. */
    fun hasQuestion(skill: String, day: LocalDate) = library.skills[skill]?.items.orEmpty().any { fits(it, day) }
    /** Questions that practice could still show today. */
    fun left(skill: String, day: LocalDate) = library.skills[skill]?.items.orEmpty().count { fits(it, day) }

    /**
     * The next question of a skill, from the level at which the person gets about [targetP] of them right.
     * @param not questions that this slot showed already
     * @param last the question of this skill before this one. Questions about the same text follow each other
     */
    fun practice(skill: String, targetP: Double, day: LocalDate, rng: Random, not: Set<String> = emptySet(), last: EngineItem? = null): EngineItem? {
        val pool = library.skills[skill]?.items.orEmpty().filter { it.id !in not && fits(it, day) }
        last?.stimulus?.let { s -> library.stimuli[s].orEmpty().firstOrNull { it.skill == skill && it in pool && it.id !in m.seen && it.id != last.id } }?.let { return it }
        return choose(pool, skill, targetP, day, rng)
    }

    /** Another question of the method, or the same word or fact again. */
    fun review(c: Card, day: LocalDate, rng: Random, not: Set<String> = emptySet()): EngineItem? {
        if (c.fact) return library[c.itemId]?.takeIf { it.active }
        val all = library.skills[c.skillId]?.items.orEmpty().filter { it.id !in not }
        val fresh = all.filter { it.id !in m.seen }
        if (fresh.isNotEmpty()) return choose(fresh, c.skillId, p.plan.reviewP, day, rng)
        return all.filter { age(it, day)!! > p.review.repeatGapDays }.ifEmpty { all }.minWithOrNull(compareBy({ m.seen.getValue(it.id).seq }, { it.id }))
    }

    private fun choose(pool: List<EngineItem>, skill: String, targetP: Double, day: LocalDate, rng: Random): EngineItem? {
        if (pool.isEmpty()) return null
        val r = m.rating(skill, day)
        fun expected(h: Hardness) = pCorrect(r.r - h.b, aEff(h.vItem + h.cov + r.v, p), h.guess, p)
        val (_, level) = pool.groupBy(m::hardness).entries.minWith(compareBy({ abs(expected(it.key) - targetP) }, { it.key.b }, { it.key.vItem }, { it.key.guess }))
        val item = oldest(level.filter { it.id !in m.seen }.ifEmpty { level }, rng)
        // A text with several questions starts at its first one.
        return item.stimulus?.let { s -> library.stimuli[s].orEmpty().firstOrNull { it.skill == skill && it in pool && it.id !in m.seen } } ?: item
    }
    /** One of the questions whose kind was seen longest ago. */
    private fun oldest(items: List<EngineItem>, rng: Random): EngineItem {
        val first = items.minOf { m.templates[it.template] ?: -1 }
        return items.filter { (m.templates[it.template] ?: -1) == first }.sortedBy { it.id }.random(rng)
    }

    // ---------- Checks ----------
    private fun checkable(d: AbilityDomain) = library.items(d).filter { it.id !in m.seen && !library.scale.noCheck(it) }
    /** Whether a domain has enough new questions for a whole Check, or for its part of the placement. */
    fun enoughForCheck(d: AbilityDomain, placement: Boolean = false): Boolean {
        val pool = checkable(d); val count = pool.groupBy { it.template }.values.sumOf { minOf(it.size, p.check.poolPerTemplate) }
        return if (placement) count >= 2 * p.check.placement else count >= p.check.minPool && pool.distinctBy { it.skill }.size >= p.check.minSkills
    }

    private data class Cell(val bank: String, val skill: String, val level: Int?, val options: Int, val h: Hardness)
    /** @property bestInfo how much the best question that is left would tell, or null when none is left */
    class Next(val item: EngineItem?, val bestInfo: Double?)
    fun check(c: RunningCheck): Next {
        val rng = Random(c.start.seed * 31 + c.shown.size)
        val shown = c.shown.mapNotNull { library[it] }
        val kinds = shown.groupingBy { it.template }.eachCount(); val texts = shown.mapNotNull { it.stimulus }.groupingBy { it }.eachCount()
        val pool = checkable(c.start.domain).filter { (kinds[it.template] ?: 0) < p.check.maxPerGroup && (it.stimulus == null || (texts[it.stimulus] ?: 0) < p.check.maxPerGroup) }
        if (pool.isEmpty()) return Next(null, null)
        val mean = c.mean
        fun info(h: Hardness) = itemInfo(mean - h.b, aEff(h.vItem + h.cov, p), h.guess, p)
        val cells = pool.groupBy { Cell(it.bank, it.skill, library.scale.rung(it)?.index, it.options, m.hardnessIn(c, it)) }.mapValues { (k, l) -> info(k.h) to l }
        val used = shown.groupingBy { it.skill }.eachCount(); val least = cells.keys.minOf { used[it.skill] ?: 0 }
        val top = cells.entries.filter { (used[it.key.skill] ?: 0) == least }.sortedWith(compareBy({ -it.value.first }, { it.key.toString() })).take(p.check.topCells)
        return Next(oldest(top.random(rng).value.second, rng), cells.values.maxOf { it.first })
    }
    /** Why this Check is over, or null. The placement asks the same number of questions in every domain. */
    fun stop(c: RunningCheck, next: Next): Stop? = when {
        c.start.placement -> if (c.answers.size >= p.check.placement) Stop.MAX_ITEMS else if (next.item == null) Stop.POOL_EMPTY else null
        else -> stopReason(c.answers.size, c.se, next.bestInfo, p)
    }
}
