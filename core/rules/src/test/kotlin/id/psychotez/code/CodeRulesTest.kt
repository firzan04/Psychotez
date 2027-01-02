package id.psychotez.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeRulesTest {
    @Test fun onlyTheCommandIsRefused() {
        assertNull(SqlGuard.check("SELECT 1 -- ATTACH 'x' AS y")); assertNull(SqlGuard.check("SELECT /* ATTACH */ 'ATTACH it''s; fine' ;")); assertEquals(SqlRefusal.FORBIDDEN, SqlGuard.check("attach 'x' as y"))
        assertEquals(SqlRefusal.FORBIDDEN, SqlGuard.check("SELECT load_extension('x')")); assertEquals(SqlRefusal.FORBIDDEN, SqlGuard.check("SELECT * FROM \"pragma\""))
        assertEquals(SqlRefusal.TWO_STATEMENTS, SqlGuard.check("SELECT 1; SELECT 2")); assertNull(SqlGuard.check("SELECT 1;; -- end"))
        assertEquals(SqlRefusal.START, SqlGuard.check("DROP TABLE a")); assertEquals(SqlRefusal.START, SqlGuard.check("CREATE VIEW a AS SELECT 1")); assertNull(SqlGuard.check("create table a(b)")); assertEquals(SqlRefusal.EMPTY, SqlGuard.check(" -- nothing"))
        assertNull(SqlGuard.check("WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n) SELECT * FROM n"))
        assertEquals("an open string swallows the rest and SQLite then says so", null, SqlGuard.check("SELECT 'ATTACH"))
    }

    @Test fun rows() {
        val a = listOf(listOf<Any?>("x", 1L), listOf("y", null)); assertTrue(sameRows(a, a.reversed(), false)); assertFalse(sameRows(a, a.reversed(), true))
        assertTrue(sameRows(listOf(listOf(0.3)), listOf(listOf(0.1 + 0.2)), true)); assertTrue(sameRows(listOf(listOf(2L)), listOf(listOf(2.0)), true)); assertFalse(sameRows(listOf(listOf("2")), listOf(listOf(2L)), true))
        assertFalse(sameRows(listOf(listOf(1L), listOf(1L)), listOf(listOf(1L), listOf(2L)), false)); assertFalse(sameRows(listOf(listOf(1L)), listOf(listOf(1L, 2L)), true))
    }

    @Test fun colours() {
        fun of(s: String, l: String) = CodeColours.of(s, l).map { s.substring(it.from, it.to) to it.colour }
        assertEquals(listOf("select" to CodeColour.KEYWORD, "'from'" to CodeColour.TEXT, "from" to CodeColour.KEYWORD, "-- 1" to CodeColour.COMMENT), of("select 'from' from t2 -- 1", "sql"))
        assertEquals(listOf("def" to CodeColour.KEYWORD, "2" to CodeColour.NUMBER, "# if" to CodeColour.COMMENT), of("def f(x): x // 2 # if", "python"))
        assertEquals("    ", CodeColours.indent("if (a) {\n  while (b) {")); assertEquals("  ", CodeColours.indent("  a;"))
        for (bad in listOf("\"abc", "/* abc", "'\\", "`x")) of(bad, "js")
    }
}
