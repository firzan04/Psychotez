package id.psychotez.screens

import id.psychotez.etray.DiaryEntry
import id.psychotez.etray.Lane
import id.psychotez.etray.MailAnswer
import id.psychotez.etray.MailKey
import id.psychotez.etray.generateDiary
import id.psychotez.etray.generateTriage
import id.psychotez.etray.orderQuality
import id.psychotez.etray.overlappingPairs
import id.psychotez.etray.overlaps
import id.psychotez.etray.scoreMail
import id.psychotez.spatial.Cell
import id.psychotez.spatial.FIGURES
import id.psychotez.spatial.Fold
import id.psychotez.spatial.NETS
import id.psychotez.spatial.PaperItem
import id.psychotez.spatial.Relation
import id.psychotez.spatial.cubeOptions
import id.psychotez.spatial.foldNet
import id.psychotez.spatial.foldPose
import id.psychotez.spatial.generatePaper
import id.psychotez.spatial.generateRotation
import id.psychotez.spatial.opposite
import id.psychotez.spatial.paperOptions
import id.psychotez.spatial.relation
import id.psychotez.spatial.transform
import id.psychotez.spatial.unfold
import id.psychotez.spatial.viewIsPossible
import id.psychotez.tapgrid.SheetResult
import id.psychotez.tapgrid.Trend
import id.psychotez.tapgrid.fitGrid
import id.psychotez.tapgrid.generateSheet
import id.psychotez.tapgrid.isTarget
import id.psychotez.tapgrid.scoreSession
import id.psychotez.tapgrid.scoreSheet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The checks of the screen specification for the tap grid, the e-tray and the spatial puzzles. */
class ScreenRulesTest {
    @Test fun sheets() {
        val sheets = (0 until 2000).flatMap { s -> (0 until 20).map { generateSheet(it, s.toLong()) } }
        assertTrue(sheets.all { it.numbers.size == 60 && it.numbers.count(::isTarget) == 18 && it.numbers.all { v -> v in 10..99 } })
        assertTrue(sheets.all { s -> s.numbers.groupingBy { it }.eachCount().values.max() <= 5 })
        assertEquals(generateSheet(3, 42), generateSheet(3, 42))
    }

    @Test fun sheetScores() {
        val s = generateSheet(0, 42); val (targets, others) = s.numbers.indices.partition { isTarget(s.numbers[it]) }
        val r = scoreSheet(s, (targets.take(16) + others.take(1)).toSet(), 0, 45_000, true)
        assertEquals(listOf(16, 2, 1, 15), listOf(r.hits, r.misses, r.falseTaps, r.net))
        val perfect = (0 until 20).map { i -> SheetResult(i, 18, 0, 0, i * 45_000L, (i + 1) * 45_000L, true) }
        scoreSession(perfect, 900_000).let { assertEquals(360, it.net); assertEquals(Trend.STEADY, it.trend); assertEquals(0.0, it.variation!!, 0.0); assertEquals(1.0, it.recall!!, 0.0) }
        val slow = listOf(40, 40, 40, 40, 40, 40, 60, 50, 50, 50, 50, 50, 50, 60, 60, 60, 60).runningFold(0L) { a, b -> a + b * 1000L }
        assertEquals(Trend.FALLING, scoreSession(slow.zipWithNext().mapIndexed { i, (a, b) -> SheetResult(i, 17, 1, 1, a, b, true) }, 900_000).trend)
        // Time ran out on the fifth sheet: its hits count, what was not reached is no miss.
        scoreSession(perfect.take(4) + SheetResult(4, 5, 13, 0, 180_000, 200_000, false), 900_000).let { assertEquals(77, it.hits); assertEquals(0, it.misses); assertNull(it.trend) }
        scoreSession(emptyList(), 900_000).let { assertNull(it.precision); assertNull(it.recall); assertEquals(0.0, it.sheetsPerMinute, 0.0) }
    }

    @Test fun gridNeverOverflows() {
        for (w in 700..1080 step 7) for (h in 1100..1900 step 13) for (d in listOf(2.0f, 2.625f, 2.75f, 3.0f)) {
            val g = fitGrid(w, h, d)
            if (g.fits) assertTrue("$w x $h at $d: $g", g.tilePx * 6 + g.gapPx * 5 <= w && g.tilePx * 10 + g.gapPx * 9 <= h && g.tilePx >= 48 * d)
        }
        assertTrue(!fitGrid(720, 1000, 2f).fits)
    }

    @Test fun mail() {
        val keys = listOf(MailKey("a", 0, Lane.OTHER, 'A', 'D'), MailKey("b", 0, Lane.HARM, 'B', 'C'), MailKey("c", 300, Lane.LEGAL_TODAY, 'A', 'B'))
        assertEquals(6, scoreMail(keys[1], MailAnswer(Lane.HARM, 'B', 'C', 10)).total)
        assertEquals(2, scoreMail(keys[1], MailAnswer(Lane.HARM, 'C', 'B', 10)).total)
        assertEquals(0, scoreMail(keys[1], MailAnswer(null, null, null, null)).total)
        fun closed(vararg at: Pair<String, Int>) = at.associate { (id, s) -> id to MailAnswer(null, null, null, s) }
        assertEquals(0.5, orderQuality(keys, closed("b" to 60, "a" to 400, "c" to 500))!!, 0.0)
        // Sent before the more important one had come: that is no mistake.
        assertEquals(1.0, orderQuality(keys, closed("b" to 60, "a" to 100, "c" to 500))!!, 0.0)
        assertNull(orderQuality(keys, emptyMap()))
    }

    @Test fun triageAndDiary() {
        assertTrue(!overlaps(DiaryEntry("a", 570, 630), DiaryEntry("b", 630, 690)))
        for (s in 0L until 10_000L) {
            val i = generateTriage("t", s); val best = i.messages.minOf { it.lane }
            assertEquals(1, i.messages.count { it.lane == best }); assertEquals(5, i.messages.map { it.templateId }.toSet().size); assertEquals(5, i.messages.map { it.sender }.toSet().size)
            assertTrue(i.options.toSet().size == 4 && i.key in i.options)
            val d = generateDiary(s); assertEquals(listOf(d.key), overlappingPairs(d.entries)); assertTrue(d.options.toSet().size == 4 && d.key in d.options)
        }
    }

    @Test fun figures() {
        for ((name, f) in FIGURES) for (angle in 0 until 360 step 5) {
            assertEquals(name, Relation.ROTATION, relation(f, transform(f, angle.toDouble(), false))); assertEquals(name, Relation.MIRROR, relation(f, transform(f, angle.toDouble(), true)))
        }
        for (level in 1..5) for (mirror in listOf(false, true)) for (s in 0L until 2000L) generateRotation(level, mirror, s).let { assertEquals(5, it.key.size); assertEquals(20, it.tiles.size) }
    }

    @Test fun paper() {
        assertEquals(setOf("B3", "B4", "E2", "E5"), unfold(PaperItem(listOf(Fold.RIGHT_OVER_LEFT), setOf(Cell(1, 2), Cell(4, 1)))).map { "$it" }.toSet())
        assertEquals(setOf("A1", "A6", "B1", "B6", "C2", "C5", "D2", "D5", "E1", "E6", "F1", "F6"), unfold(PaperItem(listOf(Fold.TOP_OVER_BOTTOM, Fold.RIGHT_OVER_LEFT), setOf(Cell(3, 1), Cell(4, 0), Cell(5, 0)))).map { "$it" }.toSet())
        for (level in 1..5) for (s in 0L until 2000L) {
            val p = generatePaper(level, s); assertEquals(listOf(4, 6, 8, 12, 16)[level - 1], unfold(p).size)
            val o = paperOptions(p, s); assertTrue(o.size == 5 && o.toSet().size == 5 && o.count { it == unfold(p) } == 1)
        }
    }

    @Test fun nets() {
        fun norm(s: Set<Cell>): List<Cell> { val r = s.minOf { it.row }; val c = s.minOf { it.col }; return s.map { Cell(it.row - r, it.col - c) }.sortedWith(compareBy({ it.row }, { it.col })) }
        fun canon(s: Set<Cell>): List<Cell> { val v = ArrayList<List<Cell>>(); var q = s; repeat(4) { q = q.map { Cell(it.col, -it.row) }.toSet(); v += norm(q); v += norm(q.map { Cell(it.row, -it.col) }.toSet()) }; return v.minBy { it.toString() } }
        var layer = setOf(canon(setOf(Cell(0, 0))))
        repeat(5) { layer = layer.flatMap { p -> val s = p.toSet(); s.flatMap { listOf(Cell(it.row + 1, it.col), Cell(it.row - 1, it.col), Cell(it.row, it.col + 1), Cell(it.row, it.col - 1)) }.filter { it !in s }.map { canon(s + it) } }.toSet() }
        assertEquals(35, layer.size); assertEquals(NETS.values.map(::canon).toSet(), layer.filter { foldNet(it.toSet()) != null }.toSet())
        for ((name, net) in NETS) {
            val pose = foldPose(net, PI / 2); val corners = pose.values.flatten().map { p -> p.map { Math.round(it * 1000) } }.groupingBy { it }.eachCount()
            assertTrue(name, corners.size == 8 && corners.values.all { it == 3 })
            val centre = DoubleArray(3) { i -> pose.values.flatten().sumOf { it[i] } / 24 }
            fun out(c: Cell) = DoubleArray(3) { i -> pose.getValue(c).sumOf { it[i] } / 4 - centre[i] }
            fun det(a: DoubleArray, b: DoubleArray, c: DoubleArray) = a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0])
            assertTrue(name, net.all { c -> val a = out(c); val b = out(opposite(net, c)); (0..2).all { abs(a[it] + b[it]) < 1e-9 } })
            for (a in net) for (b in net) for (c in net) if (a != b && b != c && a != c) assertEquals(name, det(out(a), out(b), out(c)) < -1e-6, viewIsPossible(net, a, b, c))
            assertTrue(foldPose(net, 0.0).values.flatten().all { abs(it[2]) < 1e-12 })
            for (theta in listOf(0.2, 0.7, 1.1, 1.5)) for (q in foldPose(net, theta).values) {
                fun d(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
                assertTrue((0..3).all { abs(d(q[it], q[(it + 1) % 4]) - 1) < 1e-9 } && abs(d(q[0], q[2]) - sqrt(2.0)) < 1e-9)
            }
            for (s in 0L until 500L) { val (o, right) = cubeOptions(net, s); assertTrue(o.toSet().size == 4 && o.indices.filter { viewIsPossible(net, o[it].top, o[it].left, o[it].right) } == listOf(right)) }
        }
    }
}
