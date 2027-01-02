package id.psychotez.board

import id.psychotez.spatial.Cell
import id.psychotez.spatial.CubeView
import id.psychotez.spatial.FIGURES
import id.psychotez.spatial.Fold
import id.psychotez.spatial.NETS
import id.psychotez.spatial.PaperItem
import id.psychotez.spatial.Relation
import id.psychotez.spatial.RotationItem
import id.psychotez.spatial.Tile
import id.psychotez.spatial.cubeOptions
import id.psychotez.spatial.generatePaper
import id.psychotez.spatial.opposite
import id.psychotez.spatial.paperOptions
import id.psychotez.spatial.relation
import id.psychotez.spatial.transform
import id.psychotez.spatial.unfold
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** The eight signs on the faces of a cube, and one more for the symbol code. */
@Serializable enum class Sign { SQUARE, TRIANGLE, CIRCLE, DOT, STAR, DIAMOND, DAGGER, ASTERISK, BARS }
val CUBE_SIGNS = Sign.entries - Sign.BARS

/** One answer out of several. */
@Serializable data class Picked(val at: Int)

// ---- rotation and mirror ----

/** The tiles that the user has marked, from 0 to 19. */
@Serializable data class Marked(val tiles: Set<Int> = emptySet())

object TilesBoard : Board<RotationItem, Marked>("tiles", RotationItem.serializer(), Marked.serializer()) {
    override fun start(task: RotationItem) = Marked()
    override fun isDone(task: RotationItem, state: Marked) = state.tiles.size == task.key.size
    /** Only the full set counts. What was nearly right is told in words. */
    override fun points(task: RotationItem, state: Marked) = if (state.tiles == task.key) 1.0 else 0.0
    override fun solution(task: RotationItem) = Marked(task.key)
    /** Null when the tile is marked already or there is room for it. */
    fun tap(task: RotationItem, state: Marked, tile: Int): Marked? = if (tile in state.tiles) Marked(state.tiles - tile) else if (state.tiles.size < task.key.size) Marked(state.tiles + tile) else null

    enum class Slip { MIRRORED, TURNED, OTHER_FIGURE }
    /** Why a wrong tile is wrong. */
    fun slip(task: RotationItem, tile: Int): Slip? = if (tile in task.key) null else task.tiles[tile].let { t ->
        when (relation(FIGURES.getValue(task.reference), transform(FIGURES.getValue(t.figure), t.degrees.toDouble(), t.mirrored))) {
            Relation.MIRROR -> Slip.MIRRORED
            Relation.ROTATION -> Slip.TURNED
            else -> Slip.OTHER_FIGURE
        }
    }
    /** Three tiles: turned by 90 degrees, mirrored, turned by 180 degrees. */
    fun example(askMirror: Boolean): RotationItem = RotationItem("Z", askMirror, listOf(Tile("Z", 90, false), Tile("Z", 0, true), Tile("Z", 180, false)), if (askMirror) setOf(1) else setOf(0, 2))
}

// ---- paper folding ----

@Serializable data class Holes(val cells: Set<Cell> = emptySet())

object HolesBoard : Board<PaperItem, Holes>("holes", PaperItem.serializer(), Holes.serializer()) {
    override fun start(task: PaperItem) = Holes()
    override fun isDone(task: PaperItem, state: Holes) = state.cells.isNotEmpty()
    override fun points(task: PaperItem, state: Holes) = if (state.cells == unfold(task)) 1.0 else 0.0
    override fun solution(task: PaperItem) = Holes(unfold(task))
    val example = PaperItem(listOf(Fold.RIGHT_OVER_LEFT), setOf(Cell(1, 1)))
    /** The sheet after each step back, from the punched packet to the open sheet. */
    fun steps(task: PaperItem): List<Set<Cell>> = (0..task.folds.size).map { n -> unfold(task.copy(folds = task.folds.takeLast(n))) }
}

@Serializable data class SheetsTask(val paper: PaperItem, val options: List<Set<Cell>>)

object SheetsBoard : Board<SheetsTask, Picked>("sheets", SheetsTask.serializer(), Picked.serializer()) {
    override fun start(task: SheetsTask) = Picked(-1)
    override fun isDone(task: SheetsTask, state: Picked) = state.at in task.options.indices
    override fun points(task: SheetsTask, state: Picked) = if (state.at == right(task)) 1.0 else 0.0
    override fun solution(task: SheetsTask) = Picked(right(task))
    fun right(task: SheetsTask) = task.options.indexOf(unfold(task.paper))
    fun make(level: Int, seed: Long) = generatePaper(level, seed).let { SheetsTask(it, paperOptions(it, seed)) }

    enum class Slip { FOLD_LEFT, WRONG_LINE }
    fun slip(task: SheetsTask, at: Int): Slip? {
        val chosen = task.options.getOrNull(at) ?: return null
        return when {
            at == right(task) -> null
            chosen == task.paper.punches || (task.paper.folds.size == 2 && chosen == unfold(task.paper.copy(folds = task.paper.folds.takeLast(1)))) -> Slip.FOLD_LEFT
            else -> Slip.WRONG_LINE
        }
    }
}

// ---- cube nets ----

/** @property signs one per square, in the order of [cells] */
@Serializable data class NetTask(val cells: List<Cell>, val signs: List<Sign>, val given: Int? = null) {
    val net get() = cells.toSet()
    fun signAt(cell: Cell) = signs[cells.indexOf(cell)]
    fun opposite(at: Int) = cells.indexOf(opposite(net, cells[at]))
}

/** Turned by quarters and flipped. That never changes which faces are opposite. */
private fun turned(net: Set<Cell>, rng: Random): List<Cell> {
    var cells = net.toList()
    repeat(rng.nextInt(4)) { cells = cells.map { Cell(it.col, -it.row) } }
    if (rng.nextBoolean()) cells = cells.map { Cell(it.row, -it.col) }
    val top = cells.minOf { it.row }; val left = cells.minOf { it.col }
    return cells.map { Cell(it.row - top, it.col - left) }.sortedWith(compareBy({ it.row }, { it.col }))
}

fun makeNet(level: Int, seed: Long, ask: Boolean): NetTask {
    val rng = Random(seed)
    val name = when (level) { 1, 2 -> "N5"; 3 -> "N6"; 4 -> "N4"; else -> NETS.keys.random(rng) }
    return NetTask(turned(NETS.getValue(name), rng), CUBE_SIGNS.shuffled(rng).take(6), if (ask) rng.nextInt(6) else null)
}

/** @property first a face that waits for its partner */
@Serializable data class FacePairs(val pairs: List<List<Int>> = emptyList(), val first: Int? = null)

object PairsBoard : Board<NetTask, FacePairs>("net_pairs", NetTask.serializer(), FacePairs.serializer()) {
    override fun start(task: NetTask) = FacePairs()
    override fun isDone(task: NetTask, state: FacePairs) = state.pairs.size == 3
    override fun points(task: NetTask, state: FacePairs) = if (rightPairs(task, state) == 3) 1.0 else 0.0
    override fun solution(task: NetTask) = FacePairs(task.cells.indices.map { setOf(it, task.opposite(it)) }.distinct().map { it.toList() })
    fun rightPairs(task: NetTask, state: FacePairs) = state.pairs.count { (a, b) -> task.opposite(a) == b }
    /** A tap on a face that has a partner breaks that pair and starts a new one with this face. */
    fun tap(state: FacePairs, face: Int): FacePairs = when {
        state.first == face -> state.copy(first = null)
        state.pairs.any { face in it } -> FacePairs(state.pairs.filter { face !in it }, face)
        state.first == null -> if (state.pairs.size == 3) state else state.copy(first = face)
        else -> FacePairs(state.pairs + listOf(listOf(state.first, face)))
    }
}

object FaceBoard : Board<NetTask, Picked>("net_face", NetTask.serializer(), Picked.serializer()) {
    override fun start(task: NetTask) = Picked(-1)
    override fun isDone(task: NetTask, state: Picked) = state.at in task.cells.indices && state.at != task.given
    override fun points(task: NetTask, state: Picked) = if (state.at == task.opposite(task.given!!)) 1.0 else 0.0
    override fun solution(task: NetTask) = Picked(task.opposite(task.given!!))
}

@Serializable data class CubeTask(val net: NetTask, val views: List<CubeView>, val right: Int)

object CubeBoard : Board<CubeTask, Picked>("net_cube", CubeTask.serializer(), Picked.serializer()) {
    override fun start(task: CubeTask) = Picked(-1)
    override fun isDone(task: CubeTask, state: Picked) = state.at in task.views.indices
    override fun points(task: CubeTask, state: Picked) = if (state.at == task.right) 1.0 else 0.0
    override fun solution(task: CubeTask) = Picked(task.right)
    fun make(level: Int, seed: Long): CubeTask {
        val net = makeNet(if (level <= 2) level else 5, seed, ask = false)
        val (views, right) = cubeOptions(net.net, seed)
        return CubeTask(net, views, right)
    }
    /** True: a cube with the right three faces in the wrong order. False: two opposite faces side by side. */
    fun wrongOrder(task: CubeTask, at: Int): Boolean { val v = task.views[at]; val r = task.views[task.right]; return setOf(v.top, v.left, v.right) == setOf(r.top, r.left, r.right) }
}
