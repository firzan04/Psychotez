package id.psychotez.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTest {
    @Test fun namesThatEveryComputerAccepts() {
        assertEquals("Verify G+_test 3", FileNames.clean("Verify G+_test 3")); assertEquals("Words-numbers- a-b_test 1", FileNames.clean("Words/numbers: a*b_test 1"))
        assertEquals("-CON", FileNames.clean("CON")); assertEquals("-", FileNames.clean("...")); assertEquals("hidden", FileNames.clean(".hidden. ")); assertEquals(80, FileNames.clean("x".repeat(200)).length)
    }

    @Test fun noFileReplacesAnother() {
        val end = listOf("json", "csv", "pdf")
        assertEquals("a_test 3", FileNames.free("a_test 3", end, listOf("a_test 2.json", "a_test 30.json"))); assertEquals("a_test 3 (2)", FileNames.free("a_test 3", end, listOf("A_Test 3.CSV")))
        assertEquals("a_test 3 (3)", FileNames.free("a_test 3", end, listOf("a_test 3.json", "a_test 3 (2).pdf")))
    }

    @Test fun aTableForIndonesia() {
        val rows = listOf(listOf("No", "Answer", "Seconds"), listOf(1, "=1+1", 12.34), listOf(2, "-5", 7.0), listOf(3, "-2,5", null), listOf(4, "a;b \"c\"", 1234.5), listOf(5, "@me", 0.0), listOf(6, "+1-2", 0.0))
        val id = Csv.write(rows, comma = true)
        assertEquals("\uFEFFNo;Answer;Seconds\r\n1;'=1+1;12,3\r\n2;-5;7,0\r\n3;-2,5;\r\n4;\"a;b \"\"c\"\"\";1234,5\r\n5;'@me;0,0\r\n6;'+1-2;0,0\r\n".replace("-2,5;", "\"-2,5\";"), id)
        assertTrue("1,'=1+1,12.3\r\n" in Csv.write(rows, comma = false))
    }
}
