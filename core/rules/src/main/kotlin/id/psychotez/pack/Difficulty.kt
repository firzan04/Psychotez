package id.psychotez.pack

import id.psychotez.engine.aEff
import id.psychotez.engine.itemInfo
import kotlin.random.Random

/** Questions with the same bank, skill, level and number of options are equally hard as far as the app knows. */
data class CellKey(val bank: String, val skill: String, val level: Int?, val options: Int)

/** The first guess at how hard a question is, before anybody has answered it. In logits: 0 is average, higher is harder. */
object StartDifficulty {
    private val LADDER = listOf(-1.0, -0.25, 0.5, 1.25, 2.0)
    private val MOCK = listOf(0.5, 1.0, 1.5, 2.0, 2.5)
    /** Families that the book itself calls hard to measure with one choice. */
    val OPEN_ENDED = setOf("log.new_system", "log.causal_loop", "num.expected_value", "log.synthesis", "log.proof")

    /** Null when the bank does not order its questions by level. */
    fun ladder(bank: String, skill: String): List<Double>? = when {
        skill == "num.custom_operator" && bank == "b51" -> listOf(-1.0, 0.0, 2.0)
        bank == "iqs" -> MOCK
        bank == "adu" || bank == "demo" || bank.startsWith(MADE) -> LADDER
        else -> null
    }
    fun of(bank: String, skill: String, level: Int?): Double = level?.let { l -> ladder(bank, skill)?.getOrNull(l - 1) } ?: if (bank == "ugb") (if (skill in OPEN_ENDED) 1.5 else 0.5) else 0.0
    /** How unsure one single question stays, however much is known about its level. */
    fun variance(bank: String, skill: String, level: Int?, conflict: Boolean = false) = if (level != null && !conflict && ladder(bank, skill)?.indices?.contains(level - 1) == true) 0.16 else 0.41
    fun guess(options: Int) = if (options <= 0) 0.0 else 1.0 / options
    /** Bank name of questions that the app makes, followed by the name of the maker. */
    const val MADE = "made:"
}

/** Chooses the next question of an adaptive part: one of the five cells that say most about somebody at [ability]. */
fun pickCell(cells: Collection<CellKey>, ability: Double, rng: Random, usedSkills: Map<String, Int> = emptyMap()): CellKey? {
    val least = cells.minOfOrNull { usedSkills[it.skill] ?: 0 } ?: return null
    // Starting variances of the bank and the skill corrections: 0.16 and 0.09.
    return cells.filter { (usedSkills[it.skill] ?: 0) == least }.sortedWith(compareByDescending<CellKey> { c -> itemInfo(ability - StartDifficulty.of(c.bank, c.skill, c.level), aEff(StartDifficulty.variance(c.bank, c.skill, c.level) + 0.25), StartDifficulty.guess(c.options)) }.thenBy { it.toString() }).take(5).random(rng)
}
