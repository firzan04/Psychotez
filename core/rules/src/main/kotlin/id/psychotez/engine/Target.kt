package id.psychotez.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One of the thirty job clusters, with the weight of each measured domain. */
@Serializable data class Cluster(val code: String, val id: String, val en: String, val weights: Map<AbilityDomain, Double>)

/**
 * @property shares which part of the questions belongs to which domain. Empty for a part that the engine cannot practise
 */
@Serializable data class LayoutPart(val name: String, val questions: Int, val shares: Map<AbilityDomain, Double> = emptyMap(), val skills: List<String> = emptyList())
/** The parts of the test that somebody will sit. */
@Serializable data class TestLayout(val name: String, val parts: List<LayoutPart>) {
    /** Weights of the five domains, or null when no part belongs to them. */
    fun weights(): Map<AbilityDomain, Double>? {
        val sum = AbilityDomain.CORE.associateWith { d -> parts.sumOf { it.questions * (it.shares[d] ?: 0.0) } }; val all = sum.values.sum()
        return if (all <= 0) null else sum.mapValues { it.value / all }
    }
    fun write() = Positions.json.encodeToString(serializer(), this)
    companion object { fun read(text: String) = Positions.json.decodeFromString(serializer(), text) }
}
sealed interface LayoutFault {
    data class UnknownSkill(val part: String, val skill: String) : LayoutFault
    data class SharesNotOne(val part: String, val sum: Double) : LayoutFault
    data class NoQuestions(val part: String) : LayoutFault
}
fun TestLayout.faults(p: EngineParams, known: Set<String>): List<LayoutFault> = parts.flatMap { part ->
    part.skills.filter { it !in known || p.domainOf(it) == null }.map { LayoutFault.UnknownSkill(part.name, it) } +
        listOfNotNull(part.shares.values.sum().takeIf { part.shares.isNotEmpty() && (abs(it - 1) > p.pos.shareTolerance || part.shares.values.any { v -> v < 0 }) }?.let { LayoutFault.SharesNotOne(part.name, it) }) +
        listOfNotNull(LayoutFault.NoQuestions(part.name).takeIf { part.questions <= 0 })
}

/** The clusters and layouts that come with the app. */
object Positions {
    @Serializable private data class File(val clusters: List<Cluster>, val layouts: List<TestLayout>)
    internal val json = Json { ignoreUnknownKeys = true }
    private val file by lazy { json.decodeFromString(File.serializer(), EngineParams.resource("positions.json")) }
    val clusters get() = file.clusters
    val layouts get() = file.layouts
    fun cluster(code: String?) = clusters.find { it.code == code }
}

/**
 * What the person prepares for. It decides which skills come up, never how a score is worked out.
 * @property weights the weights of the cluster, as the person may have changed them
 */
data class Target(val cluster: String?, val weights: Map<AbilityDomain, Double>, val layout: TestLayout?, val bar: Bar, val timeScored: Boolean, val exam: LocalDate?) {
    val tested: Set<String> get() = layout?.parts.orEmpty().flatMap { it.skills }.toSet()
    /** The test itself is a better guide than the cluster. Null without a position and without a usable layout. */
    fun domainWeights(): Map<AbilityDomain, Double>? = layout?.weights() ?: weights.takeIf { cluster != null && it.values.sum() > 0 }
}

data class Readiness(val label: Label, val missing: List<AbilityDomain>, val composite: Composite?, val probability: Double?) { enum class Label { BELOW, CLOSE, ABOVE, NOT_ENOUGH } }
/** What one Check or placement found, and when. */
data class Measured(val domain: AbilityDomain, val day: LocalDate, val mean: Double, val se: Double)
data class Shift(val value: Double, val variance: Double)
/** A band from a real test, with the state of the day it was taken. */
data class RealResult(val id: String, val test: String, val day: LocalDate, val band: Band, val composite: Composite)

class PositionMeter(private val m: EngineMemory) {
    private val p = m.p
    private fun array(f: (AbilityDomain) -> Double) = DoubleArray(AbilityDomain.CORE.size) { f(AbilityDomain.CORE[it]) }

    /** How much practice in each domain is worth. */
    fun focus(t: Target?): Map<AbilityDomain, Double> {
        val w = t?.domainWeights() ?: return AbilityDomain.entries.associateWith { 1.0 }
        val core = focusWeights(array { w[it] ?: 0.0 }, theta(), p.pos.bars.getValue(t.bar), p)
        val inLayout = t.layout?.parts.orEmpty().flatMap { part -> part.shares.filterValues { it > 0 }.keys + part.skills.mapNotNull(p::domainOf) }.toSet()
        return AbilityDomain.entries.associateWith { d -> AbilityDomain.CORE.indexOf(d).let { if (it >= 0) core[it] else if (d in inLayout) 1.0 else p.pos.otherFocus } }
    }
    private fun theta() = array { m.abilities[it]?.mean ?: 0.0 }
    /** The domain with the most to gain, or null when every one is well above the bar. */
    fun bestNext(t: Target?): AbilityDomain? {
        val w = t?.domainWeights() ?: return null
        val g = gains(array { w[it] ?: 0.0 }, theta(), p.pos.bars.getValue(t.bar), p)
        return g.indices.maxByOrNull { g[it] }?.takeIf { g[it] > 0 }?.let { AbilityDomain.CORE[it] }
    }

    /** The average speed of the practised skills, first within each domain, and the smallest number of timed answers behind it. */
    private fun speed(w: Map<AbilityDomain, Double>): Pair<Double, Int> {
        val used = m.skills.values.filter { it.speedCount >= p.speed.minCount && (w[p.domainOf(it.id)] ?: 0.0) > 0 }; if (used.isEmpty()) return 0.0 to 1
        val byDomain = used.groupBy { p.domainOf(it.id)!! }.mapValues { (_, l) -> l.map { it.speed }.average() }; val sum = byDomain.keys.sumOf { w.getValue(it) }
        return byDomain.entries.sumOf { (d, s) -> s * w.getValue(d) } / sum to used.minOf { it.speedCount }
    }
    private fun latest(measured: Collection<Measured>, day: LocalDate) = measured.filter { it.day <= day && ChronoUnit.DAYS.between(it.day, day) <= p.pos.maxAgeDays }.groupBy { it.domain }.mapValues { (_, l) -> l.maxBy { it.day } }
    private fun missing(w: Map<AbilityDomain, Double>, has: Map<AbilityDomain, Measured>) = AbilityDomain.CORE.filter { (w[it] ?: 0.0) >= p.pos.minWeight && it !in has }

    /** The composite on a day, or null when a domain that matters was not measured lately. */
    fun compositeOn(t: Target, measured: Collection<Measured>, day: LocalDate): Composite? {
        val w = t.domainWeights() ?: return null; val has = latest(measured, day); if (missing(w, has).isNotEmpty()) return null
        val (speed, n) = speed(w)
        return composite(array { w[it] ?: 0.0 }, array { has[it]?.mean ?: 0.0 }, array { has[it]?.se ?: sqrt(p.check.priorVar) }, speed, n, t.timeScored, p)
    }
    /** The composite of the day of a real test, or of the nearest day on which there was one. */
    fun compositeNear(t: Target, measured: Collection<Measured>, day: LocalDate): Composite? =
        (0..p.pos.resultWindowDays).firstNotNullOfOrNull { n -> compositeOn(t, measured, day.minusDays(n.toLong())) ?: compositeOn(t, measured, day.plusDays(n.toLong())) }

    fun readiness(t: Target, measured: Collection<Measured>, day: LocalDate, shift: Shift): Readiness {
        val w = t.domainWeights() ?: return Readiness(Readiness.Label.NOT_ENOUGH, emptyList(), null, null)
        val c = compositeOn(t, measured, day) ?: return Readiness(Readiness.Label.NOT_ENOUGH, missing(w, latest(measured, day)), null, null)
        val pr = readiness(c, p.pos.bars.getValue(t.bar), shift.value, shift.variance)
        return Readiness(if (pr < p.pos.labelLow) Readiness.Label.BELOW else if (pr > p.pos.labelHigh) Readiness.Label.ABOVE else Readiness.Label.CLOSE, emptyList(), c, pr)
    }
    /** Real results are the only thing that says whether the whole scale is too easy or too hard. */
    fun shift(results: List<RealResult>): Shift = results.sortedWith(compareBy({ it.day }, { it.id })).fold(Shift(0.0, p.pos.shiftVar)) { s, r ->
        val k = s.variance / (s.variance + r.composite.variance + p.pos.resultSd.pow(2)); Shift(s.value + k * (p.pos.bands.getValue(r.band) - r.composite.value - s.value), (1 - k) * s.variance)
    }
}
