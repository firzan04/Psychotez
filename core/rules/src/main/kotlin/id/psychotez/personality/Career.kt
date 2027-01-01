package id.psychotez.personality

import kotlin.math.abs
import kotlin.math.sign

enum class CareerState { REPEAT, TOO_FEW, WEAK, CLEAR }
/** @property fits 2 matches, 1 partly, 0 does not match, by instrument
 *  @property lowered the scale under pressure that took a point away */
data class ClusterFit(val cluster: String, val total: Int, val max: Int, val core: Int, val fits: Map<Instrument, Int>, val lowered: String?)
/** @property score out of 240 */
data class PositionFit(val position: JobPosition, val score: Int) { /** Out of 200, so 183 is 18.3 of 20. */ val tenths get() = Scorer.halfUp(10 * score, 12) }
/**
 * What ten instruments together say about the thirty clusters. It is a rule of thumb, and it can refuse to answer.
 * @property repeat instruments whose answers look unreliable
 * @property selfReports complete instruments without P7
 */
data class Career(val state: CareerState, val repeat: List<Instrument>, val complete: List<Instrument>, val selfReports: Int, val ranking: List<ClusterFit>, val positions: Map<String, List<PositionFit>>) {
    val full get() = complete.size == Instrument.entries.size
    val top get() = ranking.take(3)
    /** 15 to 20 strong, 10 to 14 partial, below 10 weak. Only a full and clear result has bands. */
    fun band(f: ClusterFit): Int? = if (state != CareerState.CLEAR || !full) null else if (f.total >= 15) 2 else if (f.total >= 10) 1 else 0
}

class CareerMap(private val d: ScoringData = ScoringData.current, private val atlas: List<JobPosition> = ScoringData.positions) {
    private val order = d.targets.keys.toList()

    fun career(scores: Collection<Score>): Career {
        val flagged = scores.filter { it.flags.isNotEmpty() }.map { it.instrument }.sorted(); val complete = scores.map { it.instrument }.sorted(); val k = complete.count { it.selfReport }
        fun refuse(s: CareerState) = Career(s, flagged, complete, k, emptyList(), emptyMap())
        if (flagged.size >= 3) return refuse(CareerState.REPEAT); if (k < 5) return refuse(CareerState.TOO_FEW)
        val ranking = order.map { fit(scores, it) }.sortedWith(compareBy({ -it.total }, { -it.core }, { order.indexOf(it.cluster) }))
        val best = ranking.maxOf { it.total - (it.fits[Instrument.P7] ?: 0) }; val state = if (9 * best < 13 * k) CareerState.WEAK else CareerState.CLEAR
        return Career(state, flagged, complete, k, ranking, if (state == CareerState.CLEAR && complete.size == Instrument.entries.size) positions(ranking) else emptyMap())
    }

    fun fit(scores: Collection<Score>, cluster: String): ClusterFit {
        val t = d.targets.getValue(cluster); var lowered: String? = null
        val fits = scores.sortedBy { it.instrument }.associate { s ->
            s.instrument to when (s) {
                is PairScore -> direction(s, t).let { (points, max) -> step(points, max, 7, 10) }
                is TraitScore -> step(agree(s.code, t.p2), 10, 9, 10)
                is StyleScore -> step((0..3).sumOf { i -> (i + 1..3).sumOf { j -> 1 + (s.of(t.p3[i]) - s.of(t.p3[j])).sign } }, 12, 10, 12)
                is WordScore -> if (s.own.code == "MMMM") 1 else step(agree(s.own.code, t.p4), 8, 7, 8)
                is WorkScore -> step(agree(s.code, t.p5), 14, 12, 14).let { f -> lowered = s.watch.firstOrNull { cluster in d.pressure.getValue(it) && it !in t.tolerated }.takeIf { f > 0 }; if (lowered != null) f - 1 else f }
                is TypeScore -> t.p6.indices.filter { t.p6[it] != 'x' }.let { own -> if (s.type in t.p6Types) 2 else if (2 * own.count { t.p6[it] == s.type[it] } >= own.size) 1 else 0 }
                is JudgementScore -> if (s.total >= 85) 2 else if (s.total >= 55) 1 else 0
                is MotiveScore -> if (s.core in t.p8.take(3)) 2 else if (s.core in t.p8 || s.wing in t.p8) 1 else 0
                is FactorScore -> step(agree(s.globalCode, t.p9), 10, 9, 10)
                is StrengthScore -> s.top.count { it in t.p10 }.let { if (it >= 3) 2 else if (it >= 1) 1 else 0 }
            }
        }
        return ClusterFit(cluster, fits.values.sum(), 2 * fits.size, CORE.sumOf { fits[it] ?: 0 }, fits, lowered)
    }

    /** Each scale of the target points up or down. Who leans the same way gets its points. */
    private fun direction(s: PairScore, t: JobTarget): Pair<Int, Int> {
        var points = 0; var max = 0
        listOf(2, 1, -1).forEachIndexed { i, w -> t.p1[i].split(' ').filter { it.isNotEmpty() }.forEach { scale -> val lean = (s.raw.getValue(scale) - s.appearances.getValue(scale)).sign; max += 2 * abs(w); points += abs(w) * (1 + lean * w.sign) } }
        return points to max
    }
    private fun agree(a: String, b: String) = a.indices.sumOf { 2 - abs(Level.valueOf(a[it].toString()).ordinal - Level.valueOf(b[it].toString()).ordinal) }
    private fun step(points: Int, max: Int, num: Int, den: Int) = if (points * den >= num * max) 2 else if (2 * points >= max) 1 else 0

    private fun positions(ranking: List<ClusterFit>): Map<String, List<PositionFit>> {
        val total = ranking.associate { it.cluster to it.total }
        return ranking.take(3).associate { top ->
            top.cluster to atlas.filter { it.clusters[0] == top.cluster }.map { p -> p.clusters.map(total::getValue).let { c -> PositionFit(p, when (c.size) { 1 -> 12 * c[0]; 2 -> 8 * c[0] + 4 * c[1]; else -> 6 * c[0] + 3 * c[1] + 3 * c[2] }) } }
                .sortedWith(compareBy({ -it.score }, { it.position.no })).take(5)
        }
    }
    private companion object { val CORE = listOf(Instrument.P2, Instrument.P5, Instrument.P9) }
}

// ---------- the theory behind the four letters ----------
/** @property letter S, N, T or F */
data class MindFunction(val letter: Char, val outward: Boolean)
/** The classic rule: the last letter says what faces outward, and the first letter says which of the two leads. */
fun typeTheory(type: String): Pair<MindFunction, MindFunction> {
    val outer = MindFunction(if (type[3] == 'J') type[2] else type[1], true); val inner = MindFunction(if (type[3] == 'J') type[1] else type[2], false)
    return if (type[0] == 'E') outer to inner else inner to outer
}
/** The types next door: one letter changes where the preference is only slight. */
fun TypeScore.neighbours(): List<String> = pairs.mapIndexedNotNull { i, p -> if (p.clarity == Clarity.SLIGHT) type.replaceRange(i, i + 1, p.lost.toString()) else null }

// ---------- two attempts side by side ----------
data class Change(val code: String, val old: Line, val new: Line, val notable: Boolean)
/** A change counts when a level moves by three or more, or a band goes from low to high or back. */
fun changes(old: Score, new: Score): List<Change> {
    val before = old.lines.associateBy { it.code }
    return new.lines.mapNotNull { n -> before[n.code]?.let { o -> Change(n.code, o, n, (n.max == 10 && abs(n.value - o.value) >= 3) || (n.band != null && o.band != null && abs(n.band.ordinal - o.band.ordinal) == 2)) } }
}
