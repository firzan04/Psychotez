package id.psychotez.personality

import id.psychotez.pack.Both
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

@Serializable data class ScaleName(val en: String, val id: String, val group: String? = null) { val both get() = Both(id, en) }
@Serializable data class InstrumentName(val en: String, val id: String, val minutes: List<Int>)
@Serializable data class JobTarget(val p1: List<String>, val p2: String, val p3: String, val p4: String, val p5: String, val tolerated: List<String>, val p6: String, val p6Types: List<String>, val p8: List<Int>, val p9: String, val p10: List<String>)
@Serializable data class JobPosition(val no: Int, val field: Int, val name: String, val clusters: List<String>)

/** The keys, names and targets of the ten instruments. They hold letters and numbers only: the questions come from the person's own book. */
@Serializable
class ScoringData(
    val v: Int, val keyVersion: String, val names: Map<String, InstrumentName>, val scales: Map<String, Map<String, ScaleName>>, val groups: Map<String, Map<String, ScaleName>>,
    val keys: Map<String, List<String>>, val competencies: List<String>, val pressure: Map<String, List<String>>, val targets: Map<String, JobTarget>,
) {
    fun key(i: Instrument): List<String> = keys.getValue(i.code)
    fun name(i: Instrument) = names.getValue(i.code).let { Both(it.id, it.en) }
    fun scale(i: Instrument, code: String): Both = scales.getValue(i.code).getValue(code).both
    fun group(i: Instrument, code: String): Both = groups.getValue(i.code).getValue(code).both

    companion object {
        @Serializable private class Atlas(val v: Int, val fields: List<String>, val positions: List<JobPosition>)
        private fun resource(name: String) = checkNotNull(ScoringData::class.java.getResourceAsStream("/personality/$name")) { name }.bufferedReader().use { it.readText() }
        val current: ScoringData by lazy { Json.decodeFromString(serializer(), resource("scoring.json")) }
        private val atlas by lazy { Json.decodeFromString(Atlas.serializer(), resource("positions.json")) }
        val positions: List<JobPosition> get() = atlas.positions
        fun field(p: JobPosition) = atlas.fields[p.field]
    }
}

enum class Level { L, M, H }
enum class Flag { CONTRADICT, RUN, MIDDLE, ONE_SIDED, FLAT, FEW, MANY, UNSETTLED, NO_CORE }
enum class Clarity { SLIGHT, MODERATE, CLEAR, VERY_CLEAR }

/** One line of a result. [band] is null where the rules give none. */
data class Line(val code: String, val value: Int, val max: Int, val band: Level?)

/** What the answers to one instrument say. Nothing of it is stored. */
sealed interface Score { val instrument: Instrument; val flags: Set<Flag>; val lines: List<Line> }

data class PairScore(val raw: Map<String, Int>, val appearances: Map<String, Int>, val order: List<String>, val contradictions: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P1 }
data class TraitScore(val code: String, val difference: Int, val lean: Int, val middle: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P2 }
data class StyleScore(val order: String, val pattern: String, val spread: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P3; fun of(f: Char) = lines.first { it.code == f.toString() }.value }

/** One sheet of words. [code] compares each factor with the person's own average. */
data class WordSheet(val ticks: Int, val plus: List<Int>, val minus: List<Int>, val net: List<Int>, val code: String) { val sum get() = net.sum() }
/** @property gaps what others expect minus what comes naturally, factor by factor */
data class WordScore(val expected: WordSheet, val own: WordSheet, val both: List<Int>, val bothCode: String, val gaps: List<Int>, val pattern: String, override val lines: List<Line>, override val flags: Set<Flag>) : Score {
    override val instrument get() = Instrument.P4
    /** The largest gap, when it is large enough to speak about. */
    val gap: Pair<String, Int>? get() = gaps.indices.maxByOrNull { abs(gaps[it]) }?.takeIf { abs(gaps[it]) >= 5 }?.let { FACTORS[it].toString() to gaps[it] }
    internal companion object { const val FACTORS = "ABCD" }
}
/** @property pressure the eleven scales of two questions each */
data class WorkScore(val code: String, val pressure: List<Line>, val steadiness: Int, val contradictions: Int, val agreed: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P5; val watch get() = pressure.filter { it.value == it.max }.map { it.code } }
data class TypePair(val won: Char, val lost: Char, val count: Int, val items: Int, val clarity: Clarity)
data class TypeScore(val type: String, val counts: Map<Char, Int>, val pairs: List<TypePair>, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P6 }
/** @property level 4 very well aligned, 3 aligned, 2 fair, 1 practise again */
data class JudgementScore(val total: Int, val best: Int, val worst: Int, val level: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P7 }
/** @property close another type that is so close that both are shown */
data class MotiveScore(val counts: List<Int>, val ratios: List<Int>, val core: Int, val wing: Int, val coreTied: Boolean, val wingTied: Boolean, val second: Int, val lead: Int, val centres: List<Int>, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P8; val close get() = second.takeIf { lead < 32 } }
data class FactorScore(val raw: Map<String, Int>, val eighths: Map<String, Int>, val globals: Map<String, Int>, val globalCode: String, val conflicts: Int, val middle: Int, val run: Int, override val lines: List<Line>, override val flags: Set<Flag>) : Score { override val instrument get() = Instrument.P9 }
/** @property doubled the mean of the cards of each theme, times two */
data class StrengthScore(val doubled: Map<String, Int>, val order: List<String>, val domains: Map<String, Pair<Int, Int>>, val domainOrder: List<String>, val mixed: List<String>, override val lines: List<Line>) : Score {
    override val instrument get() = Instrument.P10; override val flags get() = emptySet<Flag>()
    val top get() = order.take(5); val tied get() = doubled.getValue(order[4]) == doubled.getValue(order[5])
}

/** Integers only, so the same answers always give the same result. */
class Scorer(private val d: ScoringData = ScoringData.current) {
    /** @param second sheet 2 of P4. Null when something is missing: then there is no score */
    fun score(a: Sheet, second: Sheet? = null): Score? = if (!a.complete) null else when (a.instrument) {
        Instrument.P1 -> pairs(a); Instrument.P2 -> traits(a); Instrument.P3 -> styles(a); Instrument.P4 -> second?.takeIf { it.complete }?.let { words(a, it) }; Instrument.P5 -> work(a)
        Instrument.P6 -> types(a); Instrument.P7 -> judgement(a); Instrument.P8 -> motives(a); Instrument.P9 -> factors(a); Instrument.P10 -> strengths(a)
    }

    private val p1 = d.key(Instrument.P1).map { it.split(' ') }; private val p1Scales = d.scales.getValue("p1").keys.toList()
    private val appearances = p1Scales.associateWith { s -> p1.sumOf { b -> b.count { it == s } } }
    private fun pairs(a: Sheet): PairScore {
        val most = HashMap<String, Int>(); val least = HashMap<String, Int>()
        a.cells.forEachIndexed { i, c -> most.merge(p1[i][c[0] - 'A'], 1, Int::plus); least.merge(p1[i][c[1] - 'A'], 1, Int::plus) }
        val raw = p1Scales.associateWith { appearances.getValue(it) + (most[it] ?: 0) - (least[it] ?: 0) }
        // A maximum is 12 or 14, so 84 is a common denominator.
        val order = p1Scales.sortedWith(compareBy({ -raw.getValue(it) * (84 / (2 * appearances.getValue(it))) }, { -(most[it] ?: 0) }, { p1Scales.indexOf(it) }))
        val contradictions = p1Scales.sumOf { minOf(most[it] ?: 0, least[it] ?: 0) }; val run = run(a)
        val lines = order.map { s -> (1 + halfUp(9 * raw.getValue(s), 2 * appearances.getValue(s))).let { Line(s, it, 10, tenBand(it)) } }
        return PairScore(raw, appearances, order, contradictions, run, lines, flags(Flag.CONTRADICT to (contradictions >= 23), Flag.RUN to (run >= 10)))
    }

    private fun traits(a: Sheet): TraitScore {
        val key = d.key(Instrument.P2); val given = a.cells.map { it[0] - '0' }; val points = given.mapIndexed { i, x -> if (key[i][1] == '+') x else 6 - x }
        val lines = "OCEAN".map { f -> points.filterIndexed { i, _ -> key[i][0] == f }.sum().let { Line(f.toString(), it, 50, if (it <= 24) Level.L else if (it <= 35) Level.M else Level.H) } }
        val difference = TWINS.sumOf { (x, y) -> abs(points[x - 1] - points[y - 1]) }; val lean = given.count { it >= 4 } - given.count { it <= 2 }; val middle = given.count { it == 3 }; val run = run(a)
        return TraitScore(lines.code(), difference, lean, middle, run, lines, flags(Flag.CONTRADICT to (difference >= 8), Flag.ONE_SIDED to (abs(lean) >= 15), Flag.MIDDLE to (middle >= 30), Flag.RUN to (run >= 10)))
    }

    private fun styles(a: Sheet): StyleScore {
        val key = d.key(Instrument.P3); val sum = IntArray(4); val first = IntArray(4)
        a.cells.forEachIndexed { i, c -> c.forEachIndexed { w, rank -> val f = "DISC".indexOf(key[i][w]); sum[f] += 5 - (rank - '0'); if (rank == '1') first[f]++ } }
        val order = (0..3).sortedWith(compareBy({ -sum[it] }, { -first[it] }, { it })); val spread = sum.sumOf { (it - 125) * (it - 125) }; val run = run(a)
        val lines = (0..3).map { f -> Line("DISC"[f].toString(), sum[f], 200, if (sum[f] > 135) Level.H else if (sum[f] < 115) Level.L else Level.M) }
        val letters = order.joinToString("") { "DISC"[it].toString() }
        return StyleScore(letters, letters.take(if (sum[order[1]] > 125) 2 else 1), spread, run, lines, flags(Flag.FLAT to (spread < 652), Flag.RUN to (run >= 8)))
    }

    private fun words(expected: Sheet, own: Sheet): WordScore {
        fun code(net: List<Int>) = net.sum().let { s -> net.joinToString("") { if (4 * it > s + 4) "H" else if (4 * it < s - 4) "L" else "M" } }
        val key = d.key(Instrument.P4).map { it.split(' ') }
        fun sheet(s: Sheet): WordSheet {
            val plus = IntArray(4); val minus = IntArray(4); var n = 0
            s.cells.forEachIndexed { i, c -> ticks(c).forEach { w -> val k = key[i][w]; (if (k[1] == '+') plus else minus)[k[0] - 'A']++; n++ } }
            val net = (0..3).map { plus[it] - minus[it] }; return WordSheet(n, plus.toList(), minus.toList(), net, code(net))
        }
        val e = sheet(expected); val o = sheet(own); val both = (0..3).map { e.net[it] + o.net[it] }
        val lower = (0..3).sumOf { minOf(o.plus[it], o.minus[it]) }; val higher = (0..3).sumOf { maxOf(o.plus[it], o.minus[it]) }
        val pattern = if (o.code == "MMMM") "----" else o.net.joinToString("") { if (4 * it > o.sum) "H" else "L" }
        val lines = (0..3).map { Line(WordScore.FACTORS[it].toString(), o.net[it], 25, Level.valueOf(o.code[it].toString())) }
        return WordScore(e, o, both, code(both), (0..3).map { e.net[it] - o.net[it] }, pattern, lines, flags(Flag.FEW to (o.ticks < 20), Flag.MANY to (o.ticks > 120), Flag.CONTRADICT to (higher > 0 && 100 * lower >= 60 * higher), Flag.FLAT to (o.code == "MMMM")))
    }

    private val p5 = d.key(Instrument.P5).map { it.split(' ') }; private val everyday = d.scales.getValue("p5").keys.filter { it !in d.pressure }; private val pressure = d.scales.getValue("p5").keys.filter { it in d.pressure }
    private fun work(a: Sheet): WorkScore {
        val s = d.scales.getValue("p5").keys.associateWith { scale -> a.cells.indices.count { p5[it][0] == scale && p5[it][1] == a[it] } }
        val lines = everyday.map { c -> s.getValue(c).let { Line(c, it, 4, if (it <= 1) Level.L else if (it == 2) Level.M else Level.H) } }
        val same = OPPOSITES.count { (x, y) -> a[x - 1] == a[y - 1] }; val agreed = a.cells.indices.count { p5[it][0] in everyday && a[it] == "T" }; val run = run(a)
        return WorkScore(lines.code(), pressure.map { Line(it, s.getValue(it), 2, null) }, listOf("ADJ", "PRU").sumOf { s.getValue(it) } - listOf("EXC", "BOL", "MIS", "LEI").sumOf { s.getValue(it) }, same, agreed, run, lines,
            flags(Flag.CONTRADICT to (same >= 5), Flag.ONE_SIDED to (agreed >= 20 || agreed <= 8), Flag.RUN to (run >= 18)))
    }

    private fun types(a: Sheet): TypeScore {
        val key = d.key(Instrument.P6); val n = "EISNTFJP".associateWith { pole -> a.cells.indices.count { key[it][a[it][0] - 'a'] == pole } }
        val pairs = listOf("EI", "SN", "TF", "JP").map { ends -> val x = ends[0]; val y = ends[1]
            val (won, lost) = if (n.getValue(x) > n.getValue(y)) x to y else y to x; val all = n.getValue(x) + n.getValue(y); val gap = n.getValue(won) - n.getValue(lost)
            TypePair(won, lost, n.getValue(won), all, if (5 * gap <= all) Clarity.SLIGHT else if (2 * gap <= all) Clarity.MODERATE else if (5 * gap <= 4 * all) Clarity.CLEAR else Clarity.VERY_CLEAR)
        }
        val run = run(a)
        return TypeScore(pairs.joinToString("") { it.won.toString() }, n, pairs, run, pairs.map { Line(it.won.toString(), it.count, it.items, null) }, flags(Flag.UNSETTLED to (pairs.count { it.clarity == Clarity.SLIGHT } >= 3), Flag.RUN to (run >= 18)))
    }

    private fun judgement(a: Sheet): JudgementScore {
        val key = d.key(Instrument.P7); val best = a.cells.indices.count { a[it][0] == key[it].first() }; val worst = a.cells.indices.count { a[it][1] == key[it].last() }; val total = best + worst; val run = run(a)
        val lines = d.competencies.distinct().map { c -> a.cells.indices.filter { d.competencies[it] == c }.let { own -> Line(c, own.sumOf { i -> (if (a[i][0] == key[i].first()) 1 else 0) + (if (a[i][1] == key[i].last()) 1 else 0) }, 2 * own.size, null) } }
        return JudgementScore(total, best, worst, if (total >= 85) 4 else if (total >= 70) 3 else if (total >= 55) 2 else 1, run, lines, flags(Flag.RUN to (run >= 8)))
    }

    private val p8 = d.key(Instrument.P8).map { set -> set.map { it - '0' } }; private val sets = (0..9).map { t -> p8.count { t in it } }
    private fun motives(a: Sheet): MotiveScore {
        val chosen = a.cells.mapIndexed { i, c -> p8[i][c[0] - 'A'] }; val count = (0..9).map { t -> chosen.count { it == t } }; val ratio = (0..9).map { if (sets[it] == 0) 0 else count[it] * (272 / sets[it]) }
        fun duel(x: Int, y: Int) = chosen.indices.filter { x in p8[it] && y in p8[it] }.sumOf { (if (chosen[it] == x) 1 else 0) - (if (chosen[it] == y) 1 else 0) as Int }
        fun best(among: List<Int>): Pair<Int, Boolean> {
            val first = among.filter { ratio[it] == among.maxOf { t -> ratio[t] } }; val q = first.filter { count[it] == first.maxOf { t -> count[t] } }; if (q.size == 1) return q[0] to false
            val won = q.associateWith { x -> q.filter { it != x }.sumOf { duel(x, it) } }; val left = q.filter { won[it] == won.values.max() }; return left.min() to (left.size > 1)
        }
        val (core, coreTied) = best((1..9).toList()); val (wing, wingTied) = best(listOf((core + 7) % 9 + 1, core % 9 + 1))
        val order = (1..9).sortedWith(compareBy({ -ratio[it] }, { -count[it] }, { it })); val second = order.first { it != core }; val run = run(a)
        return MotiveScore(count.drop(1), ratio.drop(1), core, wing, coreTied, wingTied, second, ratio[core] - ratio[second], CENTRES.map { c -> c.sumOf { count[it] } }, run, order.map { Line(it.toString(), count[it], sets[it], null) },
            flags(Flag.NO_CORE to (100 * ratio[core] < 55 * 272), Flag.RUN to (run >= 12)))
    }

    private val p9 = d.key(Instrument.P9).map { it.split(' ') }; private val p9Scales = d.scales.getValue("p9").keys.toList()
    private fun factors(a: Sheet): FactorScore {
        val points = p9.mapIndexed { i, (f, high) -> if (f == "B") (if (a[i] == high) 1 else 0) else if (a[i] == "b") 1 else if (a[i] == high) 2 else 0 }
        fun of(f: String) = p9.indices.filter { p9[it][0] == f }
        val raw = p9Scales.associateWith { f -> of(f).sumOf { points[it] } }; val eighths = p9Scales.associateWith { f -> 8 + 72 * raw.getValue(f) / (of(f).size * if (f == "B") 1 else 2) }
        val sums = GLOBALS.mapValues { (_, parts) -> parts.sumOf { if (it[0] == '-') 88 - eighths.getValue(it.drop(1)) else eighths.getValue(it) } }
        val code = GLOBALS.keys.joinToString("") { g -> val n = GLOBALS.getValue(g).size; val s = sums.getValue(g); if (s >= 48 * n) "H" else if (s <= 40 * n) "L" else "M" }
        val conflicts = p9Scales.filter { it != "B" }.count { f -> of(f).map { points[it] }.let { 0 in it && 2 in it } }; val middle = a.cells.indices.count { p9[it][0] != "B" && a[it] == "b" }; val run = run(a)
        return FactorScore(raw, eighths, sums.mapValues { (g, s) -> halfUp(10 * s, 8 * GLOBALS.getValue(g).size) }, code, conflicts, middle, run, p9Scales.map { f -> halfUp(eighths.getValue(f), 8).let { Line(f, it, 10, tenBand(it)) } },
            flags(Flag.CONTRADICT to (conflicts >= 8), Flag.MIDDLE to (middle >= 30), Flag.RUN to (run >= 14)))
    }

    private val themes = d.key(Instrument.P10).withIndex().groupBy({ it.value }, { it.index })
    private fun strengths(a: Sheet): StrengthScore {
        val card = a.cells.map { it[0] - '4' }; val doubled = themes.mapValues { (_, cards) -> cards.sumOf { card[it] } * (2 / cards.size) }
        val order = themes.keys.sortedWith(compareBy({ -doubled.getValue(it) }, { -themes.getValue(it).size }, { t -> -themes.getValue(t).maxOf { card[it] } }, { themes.getValue(it)[0] }))
        val names = d.scales.getValue("p10"); val domains = d.groups.getValue("p10").keys.associateWith { g -> themes.keys.filter { names.getValue(it).group == g }.let { own -> own.sumOf { doubled.getValue(it) } to 2 * own.size } }
        val domainOrder = domains.keys.sortedBy { -domains.getValue(it).let { (sum, n) -> sum * (144 / n) } }
        return StrengthScore(doubled, order, domains, domainOrder, order.filter { t -> themes.getValue(t).let { it.size == 2 && abs(card[it[0]] - card[it[1]]) >= 4 } }, order.map { Line(it, doubled.getValue(it), 6, null) })
    }

    private fun run(a: Sheet): Int { var best = 0; var now = 0; a.cells.forEachIndexed { i, c -> now = if (i > 0 && a[i - 1] == c) now + 1 else 1; best = maxOf(best, now) }; return best }
    private fun flags(vararg f: Pair<Flag, Boolean>) = f.filter { it.second }.mapTo(LinkedHashSet()) { it.first }
    private fun tenBand(level: Int) = if (level >= 8) Level.H else if (level <= 3) Level.L else Level.M
    private fun List<Line>.code() = joinToString("") { it.band!!.name }

    companion object {
        /** a / b, rounded half up. */
        fun halfUp(a: Int, b: Int) = (2 * a + b) / (2 * b)
        private val TWINS = listOf(8 to 23, 4 to 29, 1 to 16, 13 to 43, 15 to 45)
        private val OPPOSITES = listOf(32 to 6, 26 to 47, 2 to 45, 49 to 18, 33 to 31, 42 to 21, 39 to 34, 11 to 50)
        private val CENTRES = listOf(listOf(8, 9, 1), listOf(2, 3, 4), listOf(5, 6, 7))
        /** The factors of each global score. A minus turns a factor around. */
        private val GLOBALS = linkedMapOf("EX" to listOf("A", "F", "H", "-N", "-Q2"), "AX" to listOf("-C", "L", "O", "Q4"), "TM" to listOf("-A", "-I", "-M", "-Q1"), "IN" to listOf("E", "H", "L", "Q1"), "SC" to listOf("-F", "G", "-M", "Q3"))
    }
}
