package id.psychotez.content.imports

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Adu-Juara types 13 (rotation) and 14 (mirror image). Each picture is a dot, an open line and an arrowhead.
 * Points: the centre of the dot, then the corners of the line in drawing order, as (x, y) pairs.
 * The last corner gets a wide limit, because the arrowhead shortens the last stroke by a fixed length.
 */
fun sameShape(reference: List<Pair<Float, Float>>, tile: List<Pair<Float, Float>>, mirrored: Boolean): Boolean {
    if (reference.size != tile.size || reference.size < 3) return false
    val n = reference.size; val fit = n - 1
    val ax = DoubleArray(n) { if (mirrored) -reference[it].first.toDouble() else reference[it].first.toDouble() }
    val ay = DoubleArray(n) { reference[it].second.toDouble() }
    val bx = DoubleArray(n) { tile[it].first.toDouble() }; val by = DoubleArray(n) { tile[it].second.toDouble() }
    for (a in arrayOf(ax, ay, bx, by)) { val m = (0 until fit).sumOf { a[it] } / fit; for (i in 0 until n) a[i] -= m }
    val norm = (0 until fit).sumOf { ax[it] * ax[it] + ay[it] * ay[it] }
    val c = (0 until fit).sumOf { ax[it] * bx[it] + ay[it] * by[it] } / norm      // best turn and scale, as c + i·s
    val s = (0 until fit).sumOf { ax[it] * by[it] - ay[it] * bx[it] } / norm
    val size = sqrt((0 until fit).sumOf { bx[it] * bx[it] + by[it] * by[it] } / fit)
    fun error(i: Int) = hypot(c * ax[i] - s * ay[i] - bx[i], s * ax[i] + c * ay[i] - by[i]) / size
    return (0 until fit).all { error(it) < 0.01 } && error(n - 1) < 0.2
}

/** Perceptual speed test: key A means the two strings are equal. */
fun speedPairKey(left: String, right: String) = if (left.trim() == right.trim()) "A" else "B"
