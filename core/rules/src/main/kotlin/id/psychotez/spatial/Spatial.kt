package id.psychotez.spatial

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.serialization.Serializable

// ---------- Rotation and mirror ----------
@Serializable data class P(val x: Double, val y: Double)

/** Eight base figures measured from the source file: start dot first, arrow tip last, y grows downward. */
val FIGURES: Map<String, List<P>> = mapOf(
    "Z" to poly(1.0 to 0.0, 1.14 to 90.0, 0.55 to -90.0),
    "M" to poly(1.0 to 0.0, 0.85 to 108.0, 0.67 to -111.0),
    "WAVE" to poly(1.0 to 0.0, 0.76 to 97.0, 0.63 to -92.0),
    "FLAG" to poly(1.0 to 0.0, 0.58 to 118.0, 0.38 to 129.0),
    "HOOK_A" to poly(1.0 to 0.0, 0.88 to 90.0, 0.52 to 90.0, 0.38 to -90.0),
    "HOOK_B" to poly(1.0 to 0.0, 0.64 to 90.0, 0.57 to 90.0, 0.37 to -90.0),
    "HOOK_C" to poly(1.0 to 0.0, 0.77 to 90.0, 0.46 to 90.0, 0.36 to -90.0),
    "STEPS" to poly(1.0 to 0.0, 1.0 to 90.0, 0.87 to -90.0, 0.78 to 90.0),
)

/** Builds a polyline from (length, turn in degrees) steps. */
fun poly(vararg steps: Pair<Double, Double>): List<P> {
    var heading = 0.0; var x = 0.0; var y = 0.0
    val out = mutableListOf(P(0.0, 0.0))
    for ((len, turn) in steps) {
        heading += turn * PI / 180; x += len * cos(heading); y += len * sin(heading); out += P(x, y)
    }
    return out
}

fun transform(f: List<P>, degrees: Double, mirror: Boolean): List<P> {
    val a = degrees * PI / 180
    return f.map { p -> val x = if (mirror) -p.x else p.x; P(x * cos(a) - p.y * sin(a), x * sin(a) + p.y * cos(a)) }
}

private fun lengths(f: List<P>) = f.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
private fun turns(f: List<P>) = f.zipWithNext { a, b -> P(b.x - a.x, b.y - a.y) }
    .zipWithNext { u, v -> atan2(u.x * v.y - u.y * v.x, u.x * v.x + u.y * v.y) * 180 / PI }

enum class Relation { ROTATION, MIRROR, TOO_CLOSE, OTHER }

/** Compares by shape, never by the label the generator gave the tile. */
fun relation(ref: List<P>, f: List<P>): Relation {
    if (ref.size != f.size) return Relation.OTHER
    val lr = lengths(ref); val lf = lengths(f)
    val lenGap = lr.indices.maxOf { abs(lr[it] / lr[0] - lf[it] / lf[0]) }
    val tr = turns(ref); val tf = turns(f)
    fun turnGap(s: Int) = tr.indices.maxOf { abs(tr[it] - s * tf[it]) }
    val same = turnGap(1); val flipped = turnGap(-1)
    return when {
        lenGap <= 0.02 && same <= 2.0 -> Relation.ROTATION
        lenGap <= 0.02 && flipped <= 2.0 -> Relation.MIRROR
        lenGap < 0.25 && minOf(same, flipped) < 25.0 -> Relation.TOO_CLOSE
        else -> Relation.OTHER
    }
}

@Serializable data class Tile(val figure: String, val degrees: Int, val mirrored: Boolean)
@Serializable data class RotationItem(val reference: String, val askMirror: Boolean, val tiles: List<Tile>, val key: Set<Int>)

/** level 1..5: step in degrees and how many of the 15 wrong tiles use another figure. */
private val STEP = intArrayOf(45, 45, 30, 30, 20)
private val OTHERS = intArrayOf(0, 3, 5, 8, 9)

fun generateRotation(level: Int, askMirror: Boolean, seed: Long): RotationItem {
    val rng = Random(seed)
    val names = FIGURES.keys.toList()
    val ref = names.random(rng)
    val refPts = FIGURES.getValue(ref)
    val step = STEP[level - 1]
    // Every angle comes once before one comes again, so that the sheet is not full of copies.
    val bags = HashMap<Pair<String, Boolean>, ArrayDeque<Int>>()
    fun tile(name: String, mirrored: Boolean): Tile { val bag = bags.getOrPut(name to mirrored) { ArrayDeque() }; if (bag.isEmpty()) bag += (0 until 360 step step).shuffled(rng); return Tile(name, bag.removeFirst(), mirrored) }
    // Five right tiles at five different angles.
    val right = (0 until 360 step step).shuffled(rng).take(5).map { Tile(ref, it, askMirror) }
    val others = names.filter { it != ref && relation(refPts, FIGURES.getValue(it)) == Relation.OTHER }
    val wrong = List(OTHERS[level - 1]) { tile(others.random(rng), rng.nextBoolean()) } +
        List(15 - OTHERS[level - 1]) { tile(ref, !askMirror) }
    val tiles = (right + wrong).shuffled(rng)
    val want = if (askMirror) Relation.MIRROR else Relation.ROTATION
    val key = tiles.indices.filter { i ->
        relation(refPts, transform(FIGURES.getValue(tiles[i].figure), tiles[i].degrees.toDouble(), tiles[i].mirrored)) == want
    }.toSet()
    check(key.size == 5) { "Item rejected: ${key.size} tiles are right" }
    return RotationItem(ref, askMirror, tiles, key)
}

// ---------- Paper folding ----------
@Serializable data class Cell(val row: Int, val col: Int) { override fun toString() = "${'A' + row}${col + 1}" }

/** RIGHT_OVER_LEFT leaves columns 1 to 3 with the crease on the right, as the source draws it. */
@Serializable enum class Fold { RIGHT_OVER_LEFT, LEFT_OVER_RIGHT, TOP_OVER_BOTTOM, BOTTOM_OVER_TOP }

@Serializable data class PaperItem(val folds: List<Fold>, val punches: Set<Cell>)

fun packet(folds: List<Fold>): Pair<IntRange, IntRange> {
    var rows = 0..5; var cols = 0..5
    for (f in folds) when (f) {
        Fold.RIGHT_OVER_LEFT -> cols = 0..2
        Fold.LEFT_OVER_RIGHT -> cols = 3..5
        Fold.TOP_OVER_BOTTOM -> rows = 3..5
        Fold.BOTTOM_OVER_TOP -> rows = 0..2
    }
    return rows to cols
}

/** Undo folds last to first; each undo adds the mirror image across that crease. */
fun unfold(item: PaperItem): Set<Cell> = item.folds.reversed().fold(item.punches) { holes, f ->
    holes + holes.map {
        when (f) {
            Fold.RIGHT_OVER_LEFT, Fold.LEFT_OVER_RIGHT -> Cell(it.row, 5 - it.col)
            Fold.TOP_OVER_BOTTOM, Fold.BOTTOM_OVER_TOP -> Cell(5 - it.row, it.col)
        }
    }
}

private val PUNCHES = intArrayOf(2, 3, 2, 3, 4)
fun generatePaper(level: Int, seed: Long): PaperItem {
    val rng = Random(seed)
    val h = listOf(Fold.RIGHT_OVER_LEFT, Fold.LEFT_OVER_RIGHT).random(rng)
    val v = listOf(Fold.TOP_OVER_BOTTOM, Fold.BOTTOM_OVER_TOP).random(rng)
    val folds = if (level <= 2) listOf(h) else listOf(v, h)
    val (rows, cols) = packet(folds)
    val cells = rows.flatMap { r -> cols.map { Cell(r, it) } }
    return PaperItem(folds, cells.shuffled(rng).take(PUNCHES[level - 1]).toSet())
}

/** Four wrong sheets for the five-option format, one per common slip. */
fun paperOptions(item: PaperItem, seed: Long): List<Set<Cell>> {
    val rng = Random(seed)
    val key = unfold(item)
    val slips = LinkedHashSet<Set<Cell>>()
    slips += item.punches                                              // forgot to unfold
    if (item.folds.size == 2) slips += unfold(item.copy(folds = item.folds.takeLast(1)))  // undid one fold
    slips += item.punches + item.punches.map { Cell(5 - it.col, 5 - it.row) }  // wrong mirror line
    while (slips.count { it != key } < 4) {
        val p = item.punches.toMutableList(); val (rows, cols) = packet(item.folds)
        p[rng.nextInt(p.size)] = Cell(rows.random(rng), cols.random(rng))       // one punch misread
        slips += unfold(item.copy(punches = p.toSet()))
    }
    return (slips.filter { it != key }.take(4) + listOf(key)).shuffled(rng)
}

// ---------- Cube nets ----------
data class V(val x: Int, val y: Int, val z: Int) { operator fun unaryMinus() = V(-x, -y, -z) }

/** Rolls a cube over the net. Returns the outward normal of each square, or null if it is not a cube net. */
fun foldNet(net: Set<Cell>): Map<Cell, V>? {
    if (net.size != 6) return null
    data class Pose(val down: V, val north: V, val east: V)
    val start = net.minWith(compareBy({ it.row }, { it.col }))
    val out = LinkedHashMap<Cell, V>()
    val queue = ArrayDeque(listOf(start to Pose(V(0, 0, -1), V(0, 1, 0), V(1, 0, 0))))
    while (queue.isNotEmpty()) {
        val (c, p) = queue.removeFirst()
        if (c in out) continue
        out[c] = p.down
        val next = listOf(
            Cell(c.row - 1, c.col) to Pose(p.north, -p.down, p.east),
            Cell(c.row + 1, c.col) to Pose(-p.north, p.down, p.east),
            Cell(c.row, c.col + 1) to Pose(p.east, p.north, -p.down),
            Cell(c.row, c.col - 1) to Pose(-p.east, p.north, p.down),
        )
        next.filter { it.first in net && it.first !in out }.forEach(queue::addLast)
    }
    return out.takeIf { it.size == 6 && it.values.toSet().size == 6 }
}

fun opposite(net: Set<Cell>, c: Cell): Cell {
    val n = checkNotNull(foldNet(net)); return n.entries.single { it.value == -n.getValue(c) }.key
}

val NETS: Map<String, Set<Cell>> = mapOf(
    "N1" to listOf("#...", "####", "#..."), "N2" to listOf("#...", "####", ".#.."),
    "N3" to listOf("#...", "####", "..#."), "N4" to listOf("#...", "####", "...#"),
    "N5" to listOf(".#..", "####", ".#.."), "N6" to listOf(".#..", "####", "..#."),
    "N7" to listOf("##...", ".###.", ".#..."), "N8" to listOf("##...", ".###.", "..#.."),
    "N9" to listOf("##...", ".###.", "...#."), "N10" to listOf("##..", ".##.", "..##"),
    "N11" to listOf("###..", "..###"),
).mapValues { (_, rows) -> rows.flatMapIndexed { r, s -> s.indices.filter { s[it] == '#' }.map { Cell(r, it) } }.toSet() }

/** Corner points of every square with all creases bent by theta (0 = flat, PI/2 = closed cube). */
fun foldPose(net: Set<Cell>, theta: Double): Map<Cell, List<DoubleArray>> {
    data class Frame(val o: DoubleArray, val e: DoubleArray, val s: DoubleArray, val n: DoubleArray)
    fun add(a: DoubleArray, b: DoubleArray, k: Double) = DoubleArray(3) { a[it] + k * b[it] }
    fun mix(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] * cos(theta) - b[it] * sin(theta) }
    fun lift(n: DoubleArray, a: DoubleArray) = DoubleArray(3) { n[it] * cos(theta) + a[it] * sin(theta) }
    // Root: the square with most neighbours, so the cube closes around it.
    fun around(c: Cell) = listOf(Cell(c.row - 1, c.col), Cell(c.row + 1, c.col), Cell(c.row, c.col - 1), Cell(c.row, c.col + 1))
    val root = net.sortedWith(compareBy({ it.row }, { it.col })).maxBy { c -> around(c).count { it in net } }
    // o = north-west corner, e = east edge, s = south edge, n = outward normal (towards the viewer when flat).
    val frames = LinkedHashMap<Cell, Frame>()
    frames[root] = Frame(doubleArrayOf(root.col.toDouble(), root.row.toDouble(), 0.0),
        doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
    val queue = ArrayDeque(listOf(root))
    while (queue.isNotEmpty()) {
        val c = queue.removeFirst(); val f = frames.getValue(c)
        fun put(k: Cell, fr: () -> Frame) { if (k in net && k !in frames) { frames[k] = fr(); queue.addLast(k) } }
        put(Cell(c.row, c.col + 1)) { Frame(add(f.o, f.e, 1.0), mix(f.e, f.n), f.s, lift(f.n, f.e)) }
        put(Cell(c.row + 1, c.col)) { Frame(add(f.o, f.s, 1.0), f.e, mix(f.s, f.n), lift(f.n, f.s)) }
        put(Cell(c.row, c.col - 1)) {
            val away = mix(f.e.map { -it }.toDoubleArray(), f.n)
            Frame(add(f.o, away, 1.0), away.map { -it }.toDoubleArray(), f.s, lift(f.n, f.e.map { -it }.toDoubleArray()))
        }
        put(Cell(c.row - 1, c.col)) {
            val away = mix(f.s.map { -it }.toDoubleArray(), f.n)
            Frame(add(f.o, away, 1.0), f.e, away.map { -it }.toDoubleArray(), lift(f.n, f.s.map { -it }.toDoubleArray()))
        }
    }
    return frames.mapValues { (_, f) -> listOf(f.o, add(f.o, f.e, 1.0), add(add(f.o, f.e, 1.0), f.s, 1.0), add(f.o, f.s, 1.0)) }
}

private fun det(a: V, b: V, c: V) =
    a.x * (b.y * c.z - b.z * c.y) - a.y * (b.x * c.z - b.z * c.x) + a.z * (b.x * c.y - b.y * c.x)

/** True when a solid cube can show these squares as top, left and right faces at one corner. */
fun viewIsPossible(net: Set<Cell>, top: Cell, left: Cell, right: Cell): Boolean {
    val n = checkNotNull(foldNet(net))
    return det(n.getValue(top), n.getValue(left), n.getValue(right)) == VIEW_SIGN
}
/** Net squares carry marks on the outside of the cube, seen face up on the flat net. */
const val VIEW_SIGN = -1

@Serializable data class CubeView(val top: Cell, val left: Cell, val right: Cell)

/** One possible view and three impossible ones, for the "which cube?" format. */
fun cubeOptions(net: Set<Cell>, seed: Long): Pair<List<CubeView>, Int> {
    val rng = Random(seed); val cells = net.toList()
    val all = buildList { for (a in cells) for (b in cells) for (c in cells) if (a != b && b != c && a != c) add(CubeView(a, b, c)) }
    val good = all.filter { viewIsPossible(net, it.top, it.left, it.right) }.random(rng)
    val swapped = CubeView(good.top, good.right, good.left)                       // right faces, wrong order
    val clash = all.filter { v -> listOf(v.top, v.left, v.right).let { f -> f.any { opposite(net, it) in f } } }.shuffled(rng)
        .distinctBy { setOf(it.top, it.left, it.right) }.take(2)                  // shows two opposite faces at once
    val options = (listOf(good, swapped) + clash).shuffled(rng)
    return options to options.indexOf(good)
}
