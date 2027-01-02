package id.psychotez.board

import kotlin.random.Random
import kotlinx.serialization.Serializable

// ---- symbol code ----

/** Sign i of [key] stands for the digit i + 1. */
@Serializable data class SymbolsTask(val key: List<Sign>, val row: List<Sign>) { fun digit(at: Int) = key.indexOf(row[at]) + 1 }
@Serializable data class Typed(val digits: List<Int> = emptyList())

object SymbolsBoard : Board<SymbolsTask, Typed>("symbols", SymbolsTask.serializer(), Typed.serializer()) {
    override fun start(task: SymbolsTask) = Typed()
    override fun isDone(task: SymbolsTask, state: Typed) = state.digits.size == task.row.size
    override fun points(task: SymbolsTask, state: Typed) = right(task, state).toDouble() / task.row.size
    override fun solution(task: SymbolsTask) = Typed(task.row.indices.map(task::digit))
    fun right(task: SymbolsTask, state: Typed) = state.digits.withIndex().count { (i, d) -> task.digit(i) == d }
}

// ---- digits ----

/** Boxes with [signs] between them, such as "×+" for □ × □ + □. */
@Serializable data class DigitTask(val signs: String, val target: Int) { val boxes get() = signs.length + 1 }
@Serializable data class DigitState(val digits: Map<Int, Int> = emptyMap())

object DigitBoard : Board<DigitTask, DigitState>("digits", DigitTask.serializer(), DigitState.serializer()) {
    override fun start(task: DigitTask) = DigitState()
    override fun isDone(task: DigitTask, state: DigitState) = state.digits.size == task.boxes
    /** Any filling that makes the equation true counts. */
    override fun points(task: DigitTask, state: DigitState) = if (isDone(task, state) && holds(task, (0 until task.boxes).map(state.digits::getValue))) 1.0 else 0.0
    override fun solution(task: DigitTask) = fillings(task).firstOrNull()?.let { f -> DigitState(f.withIndex().associate { (i, d) -> i to d }) }
    fun holds(task: DigitTask, digits: List<Int>) = digits.toSet().size == digits.size && digits.all { it in 1..9 } && value(task.signs, digits) == task.target
    fun fillings(task: DigitTask): Sequence<List<Int>> = choose(task.boxes).filter { value(task.signs, it) == task.target }

    fun choose(n: Int, from: List<Int> = (1..9).toList()): Sequence<List<Int>> = if (n == 0) sequenceOf(emptyList()) else from.asSequence().flatMap { d -> choose(n - 1, from - d).map { listOf(d) + it } }

    /** × and ÷ go before + and −. Null when a division leaves a remainder. */
    fun value(signs: String, digits: List<Int>): Int? {
        var sum = 0; var sign = 1; var part = digits[0]
        for ((i, s) in signs.withIndex()) {
            val d = digits[i + 1]
            when (s) {
                '\u00D7' -> part *= d
                '\u00F7' -> { if (part % d != 0) return null; part /= d }
                else -> { sum += sign * part; sign = if (s == '+') 1 else -1; part = d }
            }
        }
        return sum + sign * part
    }
}

// ---- dots with mirror patterns in between ----

/** Filled cells of a small pattern, counted row by row. */
@Serializable data class PatternPair(val left: Set<Int>, val right: Set<Int>) {
    val mirrored get() = right == left.map { it / COLUMNS * COLUMNS + (COLUMNS - 1 - it % COLUMNS) }.toSet()
    companion object { const val COLUMNS = 3; const val ROWS = 4 }
}
/** @property patterns one after each dot, except after the last */
@Serializable data class DotsTask(val side: Int, val dots: List<Int>, val patterns: List<PatternPair>)
/** @property step how many dots and patterns are over. It is saved, so that nothing is shown twice after a restart */
@Serializable data class DotsState(val step: Int = 0, val mirror: List<Boolean> = emptyList(), val taps: List<Int> = emptyList())

object DotsBoard : Board<DotsTask, DotsState>("dots", DotsTask.serializer(), DotsState.serializer()) {
    override fun start(task: DotsTask) = DotsState()
    override fun isDone(task: DotsTask, state: DotsState) = state.taps.size == task.dots.size
    override fun points(task: DotsTask, state: DotsState) = task.dots.indices.count { state.taps.getOrNull(it) == task.dots[it] }.toDouble() / task.dots.size
    override fun solution(task: DotsTask) = DotsState(task.steps, task.patterns.map { it.mirrored }, task.dots)
    fun rightMirrors(task: DotsTask, state: DotsState) = state.mirror.withIndex().count { (i, m) -> task.patterns.getOrNull(i)?.mirrored == m }

    fun make(level: Int, seed: Long): DotsTask {
        val rng = Random(seed); val n = level + 1; val side = if (level <= 2) 4 else 5
        val dots = (0 until side * side).shuffled(rng).take(n)
        return DotsTask(side, dots, List(n - 1) {
            val cells = PatternPair.COLUMNS * PatternPair.ROWS; val left = (0 until cells).shuffled(rng).take(4 + rng.nextInt(3)).toSet()
            val mirror = left.map { it / PatternPair.COLUMNS * PatternPair.COLUMNS + (PatternPair.COLUMNS - 1 - it % PatternPair.COLUMNS) }.toSet()
            // A wrong one has one cell in the wrong place, so a glance is not enough.
            PatternPair(left, if (rng.nextBoolean()) mirror else { val gone = mirror.random(rng); val free = (0 until cells).filter { it !in mirror }; mirror - gone + free.random(rng) })
        })
    }
}
val DotsTask.steps get() = dots.size + patterns.size

// ---- sliding blocks ----

/** A block that slides along its own direction only. */
@Serializable data class Slab(val row: Int, val col: Int, val size: Int, val across: Boolean) {
    fun moved(by: Int) = if (across) copy(col = col + by) else copy(row = row + by)
    fun cells() = (0 until size).map { if (across) row * MotionTask.SIDE + col + it else (row + it) * MotionTask.SIDE + col }
}
/** The ball rolls out to the right as soon as nothing stands in its row. [best] is the smallest number of slides. */
@Serializable data class MotionTask(val ballRow: Int, val ballCol: Int, val slabs: List<Slab>, val best: Int) {
    val ball get() = ballRow * SIDE + ballCol
    companion object { const val SIDE = 6 }
}
@Serializable data class Slide(val slab: Int, val by: Int)
@Serializable data class MotionState(val slides: List<Slide> = emptyList())

object MotionBoard : Board<MotionTask, MotionState>("motion", MotionTask.serializer(), MotionState.serializer()) {
    override fun start(task: MotionTask) = MotionState()
    override fun isDone(task: MotionTask, state: MotionState) = MotionSearch.isFree(task, slabs(task, state))
    override fun points(task: MotionTask, state: MotionState) = if (isDone(task, state)) 1.0 else 0.0
    override fun solution(task: MotionTask) = MotionSearch.shortest(task)?.let(::MotionState)
    fun slabs(task: MotionTask, state: MotionState): List<Slab> = task.slabs.toMutableList().apply { for (s in state.slides) this[s.slab] = this[s.slab].moved(s.by) }
    /** How far a block can go back and forward from where it stands. */
    fun room(task: MotionTask, slabs: List<Slab>, at: Int): IntRange {
        val taken = slabs.withIndex().filter { it.index != at }.flatMap { it.value.cells() }.toHashSet() + task.ball
        fun free(by: Int) = slabs[at].let { s -> (if (s.across) s.col + by >= 0 && s.col + by + s.size <= MotionTask.SIDE else s.row + by >= 0 && s.row + by + s.size <= MotionTask.SIDE) && s.moved(by).cells().none { it in taken } }
        var low = 0; while (free(low - 1)) low--
        var high = 0; while (free(high + 1)) high++
        return low..high
    }
}

/** Breadth-first search. A position is one number per block, packed into a Long: three bits each. */
object MotionSearch {
    private const val SIDE = MotionTask.SIDE
    fun isFree(task: MotionTask, slabs: List<Slab>) = slabs.none { s -> s.cells().any { it / SIDE == task.ballRow && it % SIDE > task.ballCol } }

    private class Shape(val task: MotionTask) {
        val n = task.slabs.size
        /** mask[slab][place] marks the cells that the block covers. */
        val mask = Array(n) { i -> LongArray(SIDE) { p -> task.slabs[i].let { s -> if (p + s.size > SIDE) 0L else (if (s.across) s.copy(col = p) else s.copy(row = p)).cells().fold(0L) { m, c -> m or (1L shl c) } } } }
        val way = (task.ballCol + 1 until SIDE).fold(0L) { m, c -> m or (1L shl (task.ballRow * SIDE + c)) }
        val ball = 1L shl task.ball
        val start = task.slabs.withIndex().fold(0L) { key, (i, s) -> key or ((if (s.across) s.col else s.row).toLong() shl (3 * i)) }
        fun place(key: Long, i: Int) = ((key shr (3 * i)) and 7).toInt()
        fun all(key: Long): Long { var m = 0L; for (i in 0 until n) m = m or mask[i][place(key, i)]; return m }
        fun free(key: Long) = all(key) and way == 0L
        inline fun next(key: Long, visit: (Long) -> Unit) {
            val all = all(key) or ball
            for (i in 0 until n) {
                val at = place(key, i); val others = all and mask[i][at].inv(); val last = SIDE - task.slabs[i].size
                for (dir in intArrayOf(-1, 1)) { var p = at + dir; while (p in 0..last && mask[i][p] and others == 0L) { visit(key and (7L shl (3 * i)).inv() or (p.toLong() shl (3 * i))); p += dir } }
            }
        }
    }

    fun shortest(task: MotionTask): List<Slide>? {
        val shape = Shape(task); val from = HashMap<Long, Long>(); val queue = ArrayDeque(listOf(shape.start)); from[shape.start] = -1
        while (queue.isNotEmpty()) {
            val key = queue.removeFirst()
            if (shape.free(key)) {
                val out = ArrayList<Slide>(); var now = key
                while (from.getValue(now) != -1L) { val before = from.getValue(now); val i = (0 until shape.n).first { shape.place(before, it) != shape.place(now, it) }; out += Slide(i, shape.place(now, i) - shape.place(before, i)); now = before }
                return out.reversed()
            }
            shape.next(key) { if (it !in from) { from[it] = key; queue.addLast(it) } }
        }
        return null
    }

    /**
     * Takes a random crowd of blocks, visits every position they can reach and keeps one whose shortest way out has the
     * wanted length. That finds hard boards much faster than trying one random board after the other.
     */
    fun make(level: Int, seed: Long): MotionTask {
        val rng = Random(seed); val want = WANT[level - 1]; var nearest: MotionTask? = null; var gap = Int.MAX_VALUE
        repeat(TRIES) {
            val crowd = crowd(rng, level) ?: return@repeat
            val shape = Shape(crowd); val steps = HashMap<Long, Int>(); val seen = ArrayList<Long>(); steps[shape.start] = 0; seen += shape.start
            var i = 0
            while (i < seen.size && seen.size < MOST) { shape.next(seen[i++]) { if (it !in steps) { steps[it] = 0; seen += it } } }
            if (seen.size >= MOST) return@repeat
            val far = HashMap<Long, Int>(); val queue = ArrayDeque<Long>()
            for (key in seen) if (shape.free(key)) { far[key] = 0; queue.addLast(key) }
            while (queue.isNotEmpty()) { val key = queue.removeFirst(); shape.next(key) { if (it !in far) { far[it] = far.getValue(key) + 1; queue.addLast(it) } } }
            val fitting = far.filterValues { it in want }.keys.sorted()
            fun board(key: Long) = crowd.copy(slabs = crowd.slabs.mapIndexed { n, s -> if (s.across) s.copy(col = shape.place(key, n)) else s.copy(row = shape.place(key, n)) }, best = far.getValue(key))
            if (fitting.isNotEmpty()) return board(fitting.random(rng))
            val best = far.filterValues { it >= 3 }.minByOrNull { (key, n) -> minOf(kotlin.math.abs(n - want.first), kotlin.math.abs(n - want.last)) * 1_000_000_000L + key % 1_000_000 }
            if (best != null) { val g = minOf(kotlin.math.abs(best.value - want.first), kotlin.math.abs(best.value - want.last)); if (g < gap) { gap = g; nearest = board(best.key) } }
        }
        return checkNotNull(nearest) { "No board for level $level and seed $seed" }
    }

    /** Slides on the shortest way, by level. */
    val WANT = listOf(3..4, 5..6, 7..9, 10..12, 13..15)
    private const val TRIES = 60; private const val MOST = 30_000

    private fun crowd(rng: Random, level: Int): MotionTask? {
        val row = 1 + rng.nextInt(4); val col = rng.nextInt(2); val taken = hashSetOf(row * SIDE + col); val slabs = ArrayList<Slab>()
        repeat(40) {
            if (slabs.size >= 5 + level + (if (level >= 4) 1 else 0)) return@repeat
            val across = rng.nextInt(5) < 2; val size = if (rng.nextInt(3) == 0) 3 else 2
            val s = Slab(rng.nextInt(if (across) SIDE else SIDE - size + 1), rng.nextInt(if (across) SIDE - size + 1 else SIDE), size, across)
            // A block that lies in the row of the ball could never leave it.
            if ((across && s.row == row) || s.cells().any { it in taken }) return@repeat
            slabs += s; taken += s.cells()
        }
        return MotionTask(row, col, slabs, 0).takeIf { slabs.size >= 4 && slabs.any { s -> s.cells().any { it / SIDE == row && it % SIDE > col } } }
    }
}

// ---- code ----

/** @property id of the task in the list that comes with the app */
@Serializable data class CodeRef(val id: String)
/** What the last run found. [of] is the program it ran, so that a later change makes it worthless. */
@Serializable data class CodeRun(val of: Int, val passed: Int, val all: Int, val fast: Boolean? = null, val error: String? = null)
@Serializable data class CodeDraft(val text: String, val run: CodeRun? = null)

object CodeBoard : Board<CodeRef, CodeDraft>("code", CodeRef.serializer(), CodeDraft.serializer()) {
    override fun start(task: CodeRef) = CodeDraft("")
    override fun isDone(task: CodeRef, state: CodeDraft) = state.text.isNotBlank()
    override fun points(task: CodeRef, state: CodeDraft) = state.run?.takeIf { it.of == state.text.hashCode() && it.all > 0 }?.let { it.passed.toDouble() / it.all } ?: 0.0
    override fun solution(task: CodeRef): CodeDraft? = null
}
