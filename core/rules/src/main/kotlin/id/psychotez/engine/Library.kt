package id.psychotez.engine

import kotlin.math.sqrt

/**
 * What the engine must know about a question.
 * @property level the printed level from 1, or null
 * @property steps how many operators a question with made-up operators has
 * @property options 0 for an open answer
 * @property exact a word or a fact: the same question comes back, not another one of its kind
 * @property template questions that differ only in their numbers share it. A question without such a group is its own
 * @property explained whether its solution is written out
 * @property active false once it was taken out of practice
 * @property badKey it was taken out because its answer was wrong, so old answers to it say nothing
 */
data class EngineItem(
    val id: String, val bank: String, val skill: String, val level: Int? = null, val conflict: Boolean = false, val steps: Int? = null, val options: Int = 0, val seconds: Int = 60,
    val exact: Boolean = false, val template: String = id, val stimulus: String? = null, val ordinal: Int? = null, val explained: Boolean = false, val active: Boolean = true, val badKey: Boolean = false,
)

/** Where a question stands on a ladder of levels. Questions of one rung are equally hard as far as the app knows. */
data class Rung(val bank: String, val skill: String, val index: Int, val size: Int, val b0: Double) { val skillScope get() = "$bank|$skill" }

/** The first guess at how hard questions are. */
class Scale(private val p: EngineParams) {
    private fun EngineParams.Ladder.fits(bank: String, skill: String) = (if (this.bank.endsWith("*")) bank.startsWith(this.bank.dropLast(1)) else bank == this.bank) && (this.skill == null || this.skill == skill)
    fun ladder(bank: String, skill: String): EngineParams.Ladder? = p.diff.ladders.find { it.fits(bank, skill) }
    private fun flat(bank: String, skill: String) = p.diff.flat.find { it.bank == bank && (it.skills.isEmpty() || skill in it.skills) }

    /** Null when nobody printed a level. */
    fun rung(i: EngineItem): Rung? {
        val l = ladder(i.bank, i.skill) ?: return null; val at = (if (l.bySteps) i.steps else i.level) ?: return null
        return l.b.getOrNull(at - 1)?.let { Rung(i.bank, i.skill, at - 1, l.b.size, it) }
    }
    fun b0(i: EngineItem): Double = rung(i)?.b0 ?: flat(i.bank, i.skill)?.b ?: p.diff.other
    fun vItem(i: EngineItem): Double = if (rung(i) != null && !i.conflict) p.diff.varItem else p.diff.varItemUnknown
    fun guess(i: EngineItem): Double = if (i.options <= 0) 0.0 else 1.0 / i.options
    /** Too open for a choice of answers to measure. */
    fun noCheck(i: EngineItem) = p.diff.flat.any { it.noCheck && it.bank == i.bank && i.skill in it.skills }
}

/** @property hardest the starting difficulty of its hardest level */
class SkillFacts(val id: String, val domain: AbilityDomain, val items: List<EngineItem>, val templates: Int, val hardest: Double, val seconds: Int)

/** All questions that the engine may know, and the skills that can be practised. */
class Library(items: Collection<EngineItem>, val p: EngineParams) {
    val scale = Scale(p)
    private val byId = items.associateBy { it.id }
    val skills: Map<String, SkillFacts> = items.filter { it.active }.groupBy { it.skill }.mapNotNull { (id, all) ->
        val domain = p.domainOf(id) ?: return@mapNotNull null; val s = all.sortedBy { it.id }
        SkillFacts(id, domain, s, s.distinctBy { it.template }.size, s.maxOf(scale::b0), s.map { it.seconds }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 })
    }.associateBy { it.id }
    val stimuli: Map<String, List<EngineItem>> = items.filter { it.active && it.stimulus != null }.groupBy { it.stimulus!! }.mapValues { (_, l) -> l.sortedWith(compareBy({ it.ordinal ?: Int.MAX_VALUE }, { it.id })) }
    operator fun get(id: String?): EngineItem? = id?.let { byId[it] }
    val size get() = byId.size

    fun items(d: AbilityDomain) = skills.values.filter { it.domain == d }.flatMap { it.items }
}

internal fun sd(v: Double) = sqrt(v)
