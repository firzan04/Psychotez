package id.psychotez.pack

import id.psychotez.engine.EngineItem
import id.psychotez.engine.EngineParams
import id.psychotez.engine.Scale
import id.psychotez.engine.aEff
import id.psychotez.engine.itemInfo
import kotlin.random.Random

/** Questions with the same bank, skill, level and number of options are equally hard as far as the app knows. */
data class CellKey(val bank: String, val skill: String, val level: Int?, val options: Int)

/** The first guess at how hard a question is, before anybody has answered it. In logits: 0 is average, higher is harder. */
object StartDifficulty {
    private val scale = Scale(EngineParams.current)
    private fun fact(bank: String, skill: String, level: Int?, conflict: Boolean = false) = EngineItem("", bank, skill, level, conflict, steps = level)
    fun of(bank: String, skill: String, level: Int?): Double = scale.b0(fact(bank, skill, level))
    /** How unsure one single question stays, however much is known about its level. */
    fun variance(bank: String, skill: String, level: Int?, conflict: Boolean = false) = scale.vItem(fact(bank, skill, level, conflict))
    fun guess(options: Int) = if (options <= 0) 0.0 else 1.0 / options
    /** Bank name of questions that the app makes, followed by the name of the maker. */
    const val MADE = "made:"
}

/** Chooses the next question of an adaptive part: one of the five cells that say most about somebody at [ability]. */
fun pickCell(cells: Collection<CellKey>, ability: Double, rng: Random, usedSkills: Map<String, Int> = emptyMap()): CellKey? {
    val least = cells.minOfOrNull { usedSkills[it.skill] ?: 0 } ?: return null
    val p = EngineParams.current; val ladders = p.diff.varBank + p.diff.varSkill
    fun says(c: CellKey) = itemInfo(ability - StartDifficulty.of(c.bank, c.skill, c.level), aEff(StartDifficulty.variance(c.bank, c.skill, c.level) + ladders), StartDifficulty.guess(c.options))
    return cells.filter { (usedSkills[it.skill] ?: 0) == least }.sortedWith(compareByDescending<CellKey>(::says).thenBy { it.toString() }).take(p.check.topCells).random(rng)
}
