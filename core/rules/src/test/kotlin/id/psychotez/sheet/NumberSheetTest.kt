package id.psychotez.sheet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberSheetTest {
    @Test fun theExample() {
        val sums = listOf(14, 15, 13, 14, 12, 13, 12, 11, 12, 11).flatMapIndexed { i, n -> List(n) { Sum(3, 4, 7, i) } }
        val s = scoreSheet(SheetState(sums = sums, interval = 9), 10)
        assertEquals(12.7, s.speed, 0.05); assertEquals(-3.4, s.endurance, 0.05); assertEquals(0.57, s.steadiness, 0.005); assertEquals(1.0, s.accuracy!!, 0.0)
    }

    @Test fun aTapJustBeforeTheSignalBelongsToTheOldColumn() {
        val form = SheetForm.KORAN_60; val d = DigitStream(4); var s = SheetState()
        repeat(3) { s = s.type(form, d, (d[it] + d[it + 1]) % 10) }
        s = s.signal(form); s = s.type(form, d, (d[60] + d[61]) % 10)
        // The finger went down 5 ms before the signal, but the app hears of it only now.
        s = s.type(form, d, (d[3] + d[4]) % 10, interval = 0)
        val score = scoreSheet(s, 2); assertEquals(listOf(4, 1), score.perInterval); assertEquals(1.0, score.accuracy!!, 0.0); assertEquals(1, s.column); assertEquals(1, s.at)
    }

    @Test fun takingBackAndRunningOutOfDigits() {
        val form = SheetForm.KORAN_28; val d = DigitStream(9); var s = SheetState()
        repeat(27) { s = s.type(form, d, 0) }; assertEquals(1, s.column); assertEquals(0, s.at)
        assertEquals(26 to 0, s.undo(form).let { it.at to it.column }); assertEquals(1, s.undo(form).corrected)
        s = s.signal(form); assertEquals("the column that was already finished is not skipped twice", 1, s.column); assertEquals(s, s.undo(form))
        val p = (1..60).fold(SheetState()) { a, _ -> a.type(SheetForm.PAULI, d, 1) }.signal(SheetForm.PAULI); assertEquals(1, p.column); assertEquals(11, p.at)
    }

    @Test fun neverThreeEqualDigits() { for (seed in 1L..50) { val d = DigitStream(seed); for (i in 2..999) { assertTrue(d[i] in 1..9); assertTrue(d[i] != d[i - 1] || d[i] != d[i - 2]) } } }
}
