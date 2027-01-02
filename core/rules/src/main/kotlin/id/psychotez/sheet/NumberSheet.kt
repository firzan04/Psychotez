package id.psychotez.sheet

import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** The Indonesian "tes koran". Two neighbouring digits are added and only the last digit of the sum is typed. */
@Serializable
enum class SheetForm(val columns: Int, val digits: Int, val seconds: Int, val upward: Boolean, val newColumn: Boolean, val shortColumns: Int) {
    KORAN_60(45, 60, 30, upward = true, newColumn = true, shortColumns = 10),
    KORAN_50(40, 60, 30, upward = true, newColumn = true, shortColumns = 10),
    KORAN_28(50, 28, 15, upward = true, newColumn = true, shortColumns = 16),
    /** The sums go on without end. A line is drawn every three minutes. */
    PAULI(20, 50, 180, upward = false, newColumn = false, shortColumns = 5);

    val id get() = name.lowercase().replace('_', '-')
    fun intervals(short: Boolean) = if (short) shortColumns else columns
    companion object { fun of(id: String) = entries.first { it.id == id } }
}

/** One typed sum. [interval] is the one in which the finger went down. */
@Serializable data class Sum(val a: Int, val b: Int, val typed: Int, val interval: Int) { val right get() = (a + b) % 10 == typed }

/** 1 to 9 at random, and never the same three times in a row. */
class DigitStream(seed: Long) {
    private val rng = Random(seed); private val made = ArrayList<Int>()
    operator fun get(at: Int): Int {
        while (made.size <= at) { val n = made.size; var d: Int; do d = 1 + rng.nextInt(9) while (n >= 2 && made[n - 1] == d && made[n - 2] == d); made += d }
        return made[at]
    }
}

/**
 * Where the user is. A sheet with columns starts the next one at the signal. In the Pauli form the same column goes on.
 * @property at the digit that is added to the next one
 * @property oldColumn the column that the last signal closed, and [oldAt] the place in it
 */
@Serializable data class SheetState(val sums: List<Sum> = emptyList(), val interval: Int = 0, val column: Int = 0, val at: Int = 0, val corrected: Int = 0, val oldColumn: Int = 0, val oldAt: Int = 0) {
    /** @param interval the one in which the finger went down. A tap can arrive a moment after the signal and still belong to the old column */
    fun type(form: SheetForm, stream: DigitStream, digit: Int, interval: Int = this.interval): SheetState {
        val late = interval < this.interval && form.newColumn; val c = if (late) oldColumn else column; val i = if (late) oldAt else at
        val end = i + 2 >= form.digits; val nextColumn = if (end) c + 1 else c; val nextAt = if (end) 0 else i + 1
        val sum = Sum(digitAt(form, stream, c, i), digitAt(form, stream, c, i + 1), digit, interval)
        val place = sums.indexOfLast { it.interval <= interval } + 1
        val all = sums.take(place) + sum + sums.drop(place)
        return if (late) copy(sums = all, oldColumn = nextColumn, oldAt = nextAt) else copy(sums = all, column = nextColumn, at = nextAt)
    }
    /** Takes back the last sum. The column of an earlier interval stays closed. */
    fun undo(form: SheetForm): SheetState = if (sums.lastOrNull()?.interval != interval) this
        else copy(sums = sums.dropLast(1), corrected = corrected + 1, column = if (at == 0) column - 1 else column, at = if (at == 0) form.digits - 2 else at - 1)
    fun signal(form: SheetForm): SheetState {
        val moved = at == 0 && sums.lastOrNull()?.interval == interval     // the column was finished just now
        return copy(interval = interval + 1, column = if (form.newColumn && !moved) column + 1 else column, at = if (form.newColumn) 0 else at, oldColumn = column, oldAt = at)
    }
    companion object { fun digitAt(form: SheetForm, stream: DigitStream, column: Int, at: Int) = stream[column * form.digits + at] }
}

/** @property perInterval sums in each interval, right or wrong */
data class SheetScore(val perInterval: List<Int>, val speed: Double, val accuracy: Double?, val steadiness: Double, val endurance: Double, val corrected: Int)

/** The four numbers that books on this test name. None prints a formula, so these are the app's own. */
fun scoreSheet(perInterval: List<Int>, right: Int = perInterval.sum(), corrected: Int = 0): SheetScore {
    val n = perInterval.size; val mean = if (n == 0) 0.0 else perInterval.average(); val middle = (n - 1) / 2.0
    val spread = (0 until n).sumOf { (it - middle) * (it - middle) }
    val slope = if (n < 2) 0.0 else perInterval.withIndex().sumOf { (i, y) -> (i - middle) * (y - mean) } / spread
    val off = if (n == 0) 0.0 else perInterval.withIndex().sumOf { (i, y) -> abs(y - (mean + slope * (i - middle))) } / n
    val all = perInterval.sum()
    return SheetScore(perInterval, mean, if (all == 0) null else right.toDouble() / all, off, slope * (n - 1), corrected)
}
/** @param intervals how many have ended. One that was cut off does not count */
fun scoreSheet(state: SheetState, intervals: Int): SheetScore {
    val done = state.sums.filter { it.interval < intervals }
    return scoreSheet((0 until intervals).map { i -> done.count { it.interval == i } }, done.count { it.right }, state.corrected)
}

/** What a number sheet shows to work on, the most useful first. */
enum class SheetTip { CARRY, WRONG, SLOWER, UNEVEN }
/** Wrong sums among those of ten or more, and among the others. */
fun wrongByCarry(sums: List<Sum>): Pair<Pair<Int, Int>, Pair<Int, Int>> { val (over, under) = sums.partition { it.a + it.b >= 10 }; return (over.count { !it.right } to over.size) to (under.count { !it.right } to under.size) }
fun sheetTips(score: SheetScore, sums: List<Sum>): List<SheetTip> = buildList {
    val (over, under) = wrongByCarry(sums); fun share(x: Pair<Int, Int>) = if (x.second == 0) 0.0 else x.first.toDouble() / x.second
    if (sums.isNotEmpty() && sums.count { !it.right } >= 3 && (score.accuracy ?: 1.0) < 0.95) add(if (over.first >= 3 && share(over) >= 2 * share(under)) SheetTip.CARRY else SheetTip.WRONG)
    if (score.perInterval.size >= 5 && score.endurance <= -0.1 * score.speed) add(SheetTip.SLOWER)
    if (score.perInterval.size >= 5 && score.steadiness > 0.15 * score.speed) add(SheetTip.UNEVEN)
}
