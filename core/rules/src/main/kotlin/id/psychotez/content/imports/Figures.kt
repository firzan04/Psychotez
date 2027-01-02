package id.psychotez.content.imports

import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.VectorFigure
import id.psychotez.content.model.VectorOp
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** The part of one column of one page that belongs to one question. */
class Slot(val page: Int, val col: Int, val top: Float, val bottom: Float, val lines: List<TextLine>)

/** Finds the slots of a question: from its first line down to the line that follows it. */
class SlotFinder(private val all: List<TextLine>, private val minY: Float, private val maxY: Float) {
    private val place = HashMap<TextLine, Int>().apply { all.forEachIndexed { i, l -> put(l, i) } }

    /** @param own lines that follow each other in the file */
    fun slots(own: List<TextLine>): List<Slot> {
        val groups = own.groupBy { it.page to it.col }.toList()
        val after = all.getOrNull(place.getValue(own.last()) + 1)
        return groups.mapIndexed { i, (key, lines) ->
            val top = if (i == 0) lines.first().top + 9 else maxY
            // Small labels in a drawing can come after the last line in the file, so only a line further down ends the slot.
            val bottom = if (i == groups.lastIndex && after != null && after.page == key.first && after.col == key.second) after.top + 8 else minY
            Slot(key.first, key.second, top, bottom, lines)
        }
    }
}

/** A table with lines around every cell. */
class LinedTable(val rows: List<List<String>>, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val lines: Set<TextLine>)

/** Finds tables whose cells are drawn with single lines. A grid that holds a drawing is a picture and no table. */
fun findLinedTables(lines: List<TextLine>, paths: List<PdfPath>): List<LinedTable> {
    val upright = paths.filter { it.x1 - it.x0 <= 1.2f && it.y1 - it.y0 in 8f..40f }
    val flat = paths.filter { it.isRule && it.x1 - it.x0 > 20 }
    val out = ArrayList<LinedTable>()
    for (group in flat.groupBy { (it.x0 / 2).toInt() to (it.x1 / 2).toInt() }.values) {
        val ys = group.map { (it.y0 + it.y1) / 2 }.sortedDescending()
        val left = group[0].x0; val right = group[0].x1
        val xs = ArrayList<Float>()
        for (u in upright.filter { it.x0 >= left - 1 && it.x1 <= right + 1 && it.y1 <= ys.first() + 1 && it.y0 >= ys.last() - 1 }.map { (it.x0 + it.x1) / 2 }.sorted()) if (xs.isEmpty() || u - xs.last() > 2) xs += u
        if (ys.size < 3 || xs.size < 3) continue
        val inside = paths.any { p -> p !in upright && p !in group && (p.x0 + p.x1) / 2 in left..right && (p.y0 + p.y1) / 2 in ys.last()..ys.first() }
        if (inside) continue
        val own = lines.filter { l -> l.y < ys.first() && l.y > ys.last() && l.x0 > left && l.x1 < right }
        val chars = own.flatMap { it.chars }.filter { it.u >= 32 }
        val rows = ys.zipWithNext().map { (top, bottom) -> xs.zipWithNext().map { (a, b) ->
            chars.filter { it.oy < top && it.oy > bottom && it.ox >= a && it.ox < b }.sortedBy { it.ox }.joinToString("") { String(Character.toChars(plain(it.u))) }.trim()
        } }
        out += LinedTable(rows, left, ys.last(), right, ys.first(), own.toSet())
    }
    return out
}

fun num(v: Float): String = BigDecimal(v.toDouble()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }

/** A drawing with its size, ready to be stored. The same drawing always gives the same [sha256]. */
class CapturedFigure(val figure: VectorFigure) : StoredFigure {
    val json: String = ContentJson.encodeToString(VectorFigure.serializer(), figure)
    override val sha256: String = sha256(json)
}

/**
 * The books print one drawing in many places, and its corners differ there by a hundredth of a point.
 * This keeps the first copy, so that the drawing is stored once and equal questions stay equal.
 */
class FigurePool {
    private val seen = HashMap<String, ArrayList<Pair<CapturedFigure, FloatArray>>>()
    fun same(figure: CapturedFigure): CapturedFigure {
        val shape = figure.figure.ops.joinToString("|") { "${NUMBER.replace(it.d, "#")} ${it.f} ${it.s} ${it.t} ${it.da}" }
        val numbers = (listOf(figure.figure.w, figure.figure.h) + figure.figure.ops.flatMap { op -> NUMBER.findAll(op.d).map { it.value.toFloat() } + op.sw + op.ts }).toFloatArray()
        val known = seen.getOrPut(shape) { ArrayList() }
        known.firstOrNull { (_, other) -> numbers.indices.all { abs(other[it] - numbers[it]) < SAME } }?.let { return it.first }
        known += figure to numbers
        return figure
    }
    private companion object {
        val NUMBER = Regex("-?\\d+(?:\\.\\d+)?")
        const val SAME = 0.05f
    }
}

/**
 * Moves the drawing to 0,0, turns y downwards and writes it as SVG path data. [labels] are letters and numbers inside it.
 * With a [frame] the drawing keeps its place inside that frame.
 */
fun capture(paths: List<PdfPath>, labels: List<PdfChar> = emptyList(), frame: PdfPath? = null): CapturedFigure {
    val x0 = frame?.x0 ?: minOf(paths.minOf { it.x0 }, labels.minOfOrNull { it.x0 } ?: Float.MAX_VALUE)
    val x1 = frame?.x1 ?: maxOf(paths.maxOf { it.x1 }, labels.maxOfOrNull { it.x1 } ?: -Float.MAX_VALUE)
    val y0 = frame?.y0 ?: minOf(paths.minOf { it.y0 }, labels.minOfOrNull { it.y0 } ?: Float.MAX_VALUE)
    val y1 = frame?.y1 ?: maxOf(paths.maxOf { it.y1 }, labels.maxOfOrNull { it.y1 } ?: -Float.MAX_VALUE)
    fun hex(c: Int) = "%06X".format(c)
    val ops = ArrayList<VectorOp>()
    for (p in paths) {
        val d = StringBuilder(); var i = 0
        fun point(n: Int) = num(p.points[n * 2] - x0) + " " + num(y1 - p.points[n * 2 + 1])
        while (i < p.types.size) {
            val type = p.types[i].toInt()
            when (type and 3) {
                2 -> d.append('M').append(point(i))
                0 -> d.append('L').append(point(i))
                1 -> { d.append('C').append(point(i)).append(' ').append(point(i + 1)).append(' ').append(point(i + 2)); i += 2 }
            }
            if (p.types[i].toInt() and 4 != 0) d.append('Z')
            i++
        }
        val dashes = if (p.stroke >= 0 && p.dash > 0) listOf(p.dash, p.gap).map { num(it).toFloat() } else emptyList()
        ops += VectorOp(d.toString(), f = if (p.fill >= 0) hex(p.fill) else null, s = if (p.stroke >= 0) hex(p.stroke) else null, sw = if (p.stroke >= 0) num(p.width).toFloat() else 0f, da = dashes)
    }
    var word = StringBuilder(); var start: PdfChar? = null; var last: PdfChar? = null
    fun flush() {
        val s = start ?: return
        ops += VectorOp("M" + num(s.ox - x0) + " " + num(y1 - s.oy), f = hex(s.color), t = word.toString(), ts = num(s.size).toFloat())
        word = StringBuilder(); start = null
    }
    for (c in labels) {
        val l = last
        if (l != null && (kotlin.math.abs(l.oy - c.oy) > 1 || c.x0 - l.x1 > c.size * 0.2f || c.x0 < l.x0)) flush()
        if (start == null) start = c
        word.append(String(Character.toChars(plain(c.u)))); last = c
    }
    flush()
    return CapturedFigure(VectorFigure(w = num(x1 - x0).toFloat(), h = num(y1 - y0).toFloat(), ops = ops))
}
