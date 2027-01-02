package id.psychotez.games

import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Games that show how somebody goes about things. Most have no right answer, so they report what happened and never a score. */
enum class StyleGame(val rounds: Int, val hasRight: Boolean) {
    BALLOONS(39, false), SHARING(1, false), FAIRNESS(2, false), KEYPRESS(3, false), DIGITS(0, true), EFFORT(20, false), STOP(75, true), CARDS(80, false),
    ARROWS(90, true), LENGTHS(60, true), TOWERS(6, true), FACES(14, false), PREDICT(80, false), TICKETS(80, true), ENERGY(60, false), DIAL(20, true);

    val id get() = name.lowercase()
    companion object {
        val CORE = listOf(BALLOONS, SHARING, FAIRNESS, KEYPRESS, DIGITS, EFFORT, STOP, CARDS, ARROWS, LENGTHS, TOWERS, FACES)
        val TASKS = listOf(KEYPRESS, BALLOONS, STOP, ARROWS, FACES, PREDICT, TICKETS, ENERGY, DIAL)
        fun of(id: String) = entries.first { it.id == id }
    }
}

object Balloons {
    /** The most pumps that each colour can take. Every number up to it is as likely as the others. */
    val MOST = listOf(8, 24, 64)
    @Serializable data class Balloon(val colour: Int, val burstsAt: Int)
    fun make(seed: Long): List<Balloon> { val rng = Random(seed); return (0 until StyleGame.BALLOONS.rounds).map { it % MOST.size }.shuffled(rng).map { Balloon(it, 1 + rng.nextInt(MOST[it])) } }
    @Serializable data class Played(val colour: Int, val pumps: Int, val burst: Boolean)
    /** Average pumps of the balloons that were banked. A burst one says only where it burst. */
    fun pumps(played: List<Played>): List<Double?> = MOST.indices.map { c -> played.filter { it.colour == c && !it.burst }.map { it.pumps }.averageOrNull() }
    /** How many pumps more or fewer the next balloon of the same colour got after a burst than the usual one. */
    fun afterBurst(played: List<Played>): Double? = MOST.indices.flatMap { c ->
        val own = played.filter { it.colour == c }; val usual = own.filter { !it.burst }.map { it.pumps }.averageOrNull() ?: return@flatMap emptyList()
        own.zipWithNext().filter { (a, b) -> a.burst && !b.burst }.map { it.second.pumps - usual }
    }.averageOrNull()
}

object Effort {
    /** @property chance in percent that the coins are paid at all */
    @Serializable data class Offer(val chance: Int, val easy: Int, val hard: Int)
    val CHANCES = listOf(12, 50, 88)
    const val EASY_TAPS = 12; const val EASY_MS = 4_000L; const val HARD_TAPS = 48; const val HARD_MS = 12_000L
    fun make(seed: Long): List<Offer> { val rng = Random(seed); return (0 until StyleGame.EFFORT.rounds).map { CHANCES[it % 3] }.shuffled(rng).map { Offer(it, 10, 12 + rng.nextInt(32)) } }
    fun hardShare(offers: List<Offer>, hard: List<Boolean>): List<Double?> = CHANCES.map { c -> offers.zip(hard).filter { it.first.chance == c }.map { if (it.second) 1.0 else 0.0 }.averageOrNull() }
}

object Decks {
    const val START = 2_000
    /** Two decks win much and lose more, two win little and lose less. Only drawing tells which is which. */
    fun draw(deck: Int, count: Int, seed: Long): Pair<Int, Int> {
        val rng = Random(seed * 31 + deck * 1009 + count)
        return when (deck) {
            0 -> 100 to if (rng.nextInt(10) < 5) 50 * (3 + rng.nextInt(5)) else 0
            1 -> 100 to if (rng.nextInt(10) < 1) 1_250 else 0
            2 -> 50 to if (rng.nextInt(10) < 5) 25 * (1 + rng.nextInt(3)) else 0
            else -> 50 to if (rng.nextInt(10) < 1) 250 else 0
        }
    }
    /** Which deck lies at which place, so that nobody learns it from a book. */
    fun places(seed: Long) = (0..3).shuffled(Random(seed))
    /** Share of draws from each deck in each quarter of the game. */
    fun byQuarter(draws: List<Int>, all: Int): List<List<Double>> = draws.withIndex().groupBy { it.index * 4 / all }.toSortedMap().values.map { q -> (0..3).map { d -> q.count { it.value == d }.toDouble() / q.size } }
}

object StopSigns {
    @Serializable data class Sign(val go: Boolean, val waitMs: Int)
    const val SHOWN_MS = 700L
    /** One in five says wait. Never more than two of them in a row. */
    fun make(seed: Long): List<Sign> {
        val rng = Random(seed); val n = StyleGame.STOP.rounds; var row: List<Boolean>
        do row = List(n) { it >= n / 5 }.shuffled(rng) while (row[0].not() || row.windowed(3).any { w -> w.none { it } })
        return row.map { Sign(it, 500 + rng.nextInt(700)) }
    }
}

object Arrows {
    /** Blue asks for the middle arrow, orange for the ones beside it. */
    @Serializable data class Trial(val middle: Boolean, val left: Boolean, val sidesLeft: Boolean, val changed: Boolean) { val answerLeft get() = if (middle) left else sidesLeft }
    fun make(seed: Long): List<Trial> { val rng = Random(seed); var middle = rng.nextBoolean(); return List(StyleGame.ARROWS.rounds) { i -> val change = i > 0 && rng.nextInt(4) == 0; if (change) middle = !middle; Trial(middle, rng.nextBoolean(), rng.nextBoolean(), change) } }
}

object Lengths {
    /** @property pays whether a right answer brings a coin this time. One of the two answers pays three times as often. */
    @Serializable data class Trial(val long: Boolean, val pays: Boolean)
    fun make(seed: Long): Pair<Boolean, List<Trial>> { val rng = Random(seed); val richLong = rng.nextBoolean(); val all = List(StyleGame.LENGTHS.rounds) { it % 2 == 0 }.shuffled(rng); return richLong to all.map { long -> Trial(long, rng.nextInt(100) < (if (long == richLong) 75 else 25)) } }
    /** How much more often the better paid answer was given than it was right. 0 means no lean. */
    fun lean(richLong: Boolean, trials: List<Trial>, saidLong: List<Boolean>): Double = trials.zip(saidLong).let { all -> all.count { it.second == richLong }.toDouble() / all.size - all.count { it.first.long == richLong }.toDouble() / all.size }
}

/** Three discs on pegs that hold three, two and one. Only the top disc of a peg can move. */
object Towers {
    val ROOM = listOf(3, 2, 1)
    /** The discs on each peg, from the bottom up. */
    @Serializable data class Pegs(val pegs: List<List<Int>>) {
        fun move(from: Int, to: Int): Pegs? = if (from == to || pegs[from].isEmpty() || pegs[to].size >= ROOM[to]) null else Pegs(pegs.mapIndexed { i, p -> if (i == from) p.dropLast(1) else if (i == to) p + pegs[from].last() else p })
    }
    @Serializable data class Problem(val start: Pegs, val goal: Pegs, val best: Int)
    val all: List<Pegs> = buildList { for (order in listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))) for (a in 0..3) for (b in 0..3 - a) if (b <= 2 && 3 - a - b <= 1) add(Pegs(listOf(order.take(a), order.drop(a).take(b), order.drop(a + b)))) }.distinct()
    fun steps(from: Pegs): Map<Pegs, Int> {
        val out = hashMapOf(from to 0); val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) { val p = queue.removeFirst(); for (a in 0..2) for (b in 0..2) p.move(a, b)?.let { if (it !in out) { out[it] = out.getValue(p) + 1; queue.addLast(it) } } }
        return out
    }
    /** Two to seven moves, one more in each round. */
    fun make(seed: Long): List<Problem> { val rng = Random(seed); return (2 until 2 + StyleGame.TOWERS.rounds).map { n -> var p: Problem?; do { val start = all.random(rng); p = steps(start).filterValues { it == n }.keys.sortedBy { it.toString() }.randomOrNull(rng)?.let { Problem(start, it, n) } } while (p == null); p } }
}

@Serializable enum class Feeling { HAPPY, SAD, ANGRY, AFRAID, SURPRISED, DISGUSTED, CALM }
object Faces {
    @Serializable data class Face(val feeling: Feeling, val story: Boolean, val options: List<Feeling>)
    fun make(seed: Long): List<Face> { val rng = Random(seed); return Feeling.entries.flatMap { f -> listOf(false, true).map { story -> Face(f, story, ((Feeling.entries - f).shuffled(rng).take(3) + f).shuffled(rng)) } }.shuffled(rng) }
}

/** Two signs, and each brings sun or rain. What a sign brings most of the time turns round halfway. */
object Predict {
    @Serializable data class Day(val sign: Int, val sun: Boolean)
    fun make(seed: Long): List<Day> { val rng = Random(seed); val n = StyleGame.PREDICT.rounds; val sunny = rng.nextInt(2); return List(n) { i -> val sign = rng.nextInt(2); val usual = (sign == sunny) == (i < n / 2); Day(sign, if (rng.nextInt(100) < 80) usual else !usual) } }
}

/** Sort by the number or by the shape. Nobody says when the rule changes. */
object Tickets {
    /** @property number 0 or 1, for few or many. @property shape 0 or 1 */
    @Serializable data class Ticket(val number: Int, val shape: Int, val byNumber: Boolean, val changed: Boolean) { val side get() = if (byNumber) number else shape }
    fun make(seed: Long): List<Ticket> {
        val rng = Random(seed); var byNumber = rng.nextBoolean(); var left = 8 + rng.nextInt(5)
        return List(StyleGame.TICKETS.rounds) { i -> val change = left == 0; if (change) { byNumber = !byNumber; left = 8 + rng.nextInt(5) }; left--; val number = rng.nextInt(2); Ticket(number, if (rng.nextInt(4) == 0) number else 1 - number, byNumber, change && i > 0) }
    }
}

/** Four generators. Each gives about the same amount every time, and nobody knows it beforehand. */
object Energy {
    fun means(seed: Long): List<Int> = listOf(20, 35, 50, 65).shuffled(Random(seed))
    fun gain(means: List<Int>, at: Int, round: Int, seed: Long): Int { val rng = Random(seed * 131 + round * 17 + at); return (means[at] + (rng.nextInt(31) + rng.nextInt(31)) / 2 - 15).coerceIn(1, 100) }
}

/** A mark goes round a dial. The user taps when it is in the gap. */
object Dial {
    /** Degrees. [speed] in degrees per second. */
    @Serializable data class Turn(val gap: Int, val width: Int, val speed: Int)
    fun make(seed: Long): List<Turn> { val rng = Random(seed); return List(StyleGame.DIAL.rounds) { i -> Turn(rng.nextInt(360), 44 - i, 120 + 9 * i) } }
    /** Signed distance to the middle of the gap, from -180 to 180. Above 0 means too late. */
    fun off(turn: Turn, at: Double): Double = ((at - turn.gap) % 360 + 540) % 360 - 180
    fun hit(turn: Turn, at: Double) = abs(off(turn, at)) <= turn.width / 2.0
}

/** Rows of digits to repeat. The next row is one longer, and three mistakes end the game. */
object DigitSpan {
    const val FIRST = 3; const val MISTAKES = 3
    fun row(length: Int, seed: Long): List<Int> { val rng = Random(seed * 101 + length); val out = ArrayList<Int>(); while (out.size < length) rng.nextInt(10).let { if (it != out.lastOrNull()) out += it }; return out }
}

fun List<Number>.averageOrNull(): Double? = if (isEmpty()) null else sumOf { it.toDouble() } / size
