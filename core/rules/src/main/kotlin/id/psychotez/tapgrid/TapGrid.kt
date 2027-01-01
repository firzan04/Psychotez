package id.psychotez.tapgrid

import kotlin.math.sqrt
import kotlin.random.Random

const val COLS = 6
const val ROWS = 10
const val TILES = COLS * ROWS
const val TARGETS = 18
const val SHEETS = 20

fun isTarget(n: Int): Boolean = (n / 10 + n % 10) % 2 == 0

/** Tens-digit weights counted from the 1,200 tiles of the 20 source sheets. */
private val TENS_WEIGHT = intArrayOf(126, 145, 215, 171, 195, 162, 122, 49, 15)

private fun drawNumber(rng: Random, target: Boolean): Int {
    var pick = rng.nextInt(TENS_WEIGHT.sum())
    var tens = 1
    for (w in TENS_WEIGHT) { if (pick < w) break; pick -= w; tens++ }
    // Same parity as the tens digit makes the digit sum even.
    val parity = if (target) tens % 2 else 1 - tens % 2
    return tens * 10 + parity + 2 * rng.nextInt(5)
}

data class Sheet(val index: Int, val seed: Long, val numbers: List<Int>)

fun generateSheet(index: Int, sessionSeed: Long): Sheet {
    val seed = sessionSeed * 31 + index
    val rng = Random(seed)
    val seen = HashMap<Int, Int>()
    fun fill(count: Int, target: Boolean) = buildList {
        while (size < count) {
            val n = drawNumber(rng, target)
            val c = seen.getOrDefault(n, 0)
            if (c < 5) { seen[n] = c + 1; add(n) }
        }
    }
    val pool = fill(TARGETS, true) + fill(TILES - TARGETS, false)
    var numbers: List<Int>
    do { numbers = pool.shuffled(rng) } while (numbers.chunked(COLS).any { row -> row.count(::isTarget) > 5 })
    return Sheet(index, seed, numbers)
}

data class SheetResult(
    val index: Int, val hits: Int, val misses: Int, val falseTaps: Int,
    val openedAtMs: Long, val closedAtMs: Long, val submitted: Boolean,
) {
    val net: Int get() = hits - falseTaps
    val activeMs: Long get() = closedAtMs - openedAtMs
}

fun scoreSheet(sheet: Sheet, selected: Set<Int>, openedAtMs: Long, closedAtMs: Long, submitted: Boolean): SheetResult {
    val hits = selected.count { isTarget(sheet.numbers[it]) }
    return SheetResult(sheet.index, hits, TARGETS - hits, selected.size - hits, openedAtMs, closedAtMs, submitted)
}

enum class Trend { RISING, STEADY, FALLING }

data class SessionScore(
    val hits: Int, val misses: Int, val falseTaps: Int, val net: Int,
    val precision: Double?, val recall: Double?, val sheetsPerMinute: Double,
    val phaseNetPerMinute: List<Double>, val trend: Trend?, val variation: Double?,
)

/** All times are ms since the first sheet opened. limitMs is the session clock. */
fun scoreSession(results: List<SheetResult>, limitMs: Long): SessionScore {
    val done = results.filter { it.submitted }
    val hits = results.sumOf { it.hits }
    val falseTaps = results.sumOf { it.falseTaps }
    val misses = done.sumOf { it.misses }          // an unfinished last sheet adds no misses
    val activeMin = results.sumOf { it.activeMs } / 60_000.0
    val third = limitMs / 3.0
    val phases = (0..2).map { p ->
        val inPhase = done.filter { minOf((it.closedAtMs / third).toInt(), 2) == p }
        val min = inPhase.sumOf { it.activeMs } / 60_000.0
        if (min == 0.0) 0.0 else inPhase.sumOf { it.net } / min
    }
    val complete = phases.all { it > 0.0 }
    val change = if (complete) (phases[2] - phases[0]) / phases[0] else 0.0
    val trend = when { !complete -> null; change >= 0.10 -> Trend.RISING; change <= -0.10 -> Trend.FALLING; else -> Trend.STEADY }
    val rates = done.filter { it.activeMs > 0 }.map { it.net * 60_000.0 / it.activeMs }
    val mean = if (rates.isEmpty()) 0.0 else rates.average()
    val variation = if (rates.size < 5 || mean <= 0.0) null
        else sqrt(rates.sumOf { (it - mean) * (it - mean) } / (rates.size - 1)) / mean
    return SessionScore(
        hits, misses, falseTaps, hits - falseTaps,
        if (hits + falseTaps == 0) null else hits.toDouble() / (hits + falseTaps),
        if (done.isEmpty()) null else done.sumOf { it.hits }.toDouble() / (done.size * TARGETS),
        if (activeMin == 0.0) 0.0 else done.size / activeMin,
        phases, trend, variation,
    )
}

/** What a tap grid shows to work on, the most useful first. */
enum class GridTip { EXTRA, MISSED, SLOWER }
fun gridTips(s: SessionScore): List<GridTip> = buildList {
    if (s.falseTaps >= 3 && (s.precision ?: 1.0) < 0.95) add(GridTip.EXTRA)
    if ((s.recall ?: 1.0) < 0.9) add(GridTip.MISSED)
    if (s.trend == Trend.FALLING) add(GridTip.SLOWER)
}
/** Targets that were left out in the upper, middle and lower rows, each with all targets that stood there. */
fun missedByRows(closed: List<Pair<Sheet, Set<Int>>>): List<Pair<Int, Int>> = listOf(0..2, 3..6, 7..9).map { rows ->
    val there = closed.flatMap { (sheet, selected) -> sheet.numbers.indices.filter { it / COLS in rows && isTarget(sheet.numbers[it]) }.map { it in selected } }; there.count { !it } to there.size
}

data class GridMetrics(val tilePx: Int, val gapPx: Int, val fits: Boolean)

/**
 * Largest square tile that fits both ways. The gap shrinks before the tile goes under 48 dp.
 * Works in whole pixels and rounds down, because rounding 10 rows up pushes the last row off the screen.
 */
fun fitGrid(widthPx: Int, heightPx: Int, density: Float): GridMetrics {
    val smallest = kotlin.math.ceil(48 * density).toInt()
    for (gapDp in listOf(8, 6, 4)) {
        val gap = (gapDp * density).toInt()
        val tile = minOf((widthPx - gap * (COLS - 1)) / COLS, (heightPx - gap * (ROWS - 1)) / ROWS, (64 * density).toInt())
        if (tile >= smallest) return GridMetrics(tile, gap, true)
    }
    return GridMetrics(smallest, (4 * density).toInt(), false)
}
