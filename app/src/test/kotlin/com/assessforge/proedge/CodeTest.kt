package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.feature.code.SqlResult
import com.assessforge.proedge.feature.code.SqlRunner
import id.psychotez.code.CodeKind
import id.psychotez.code.SqlRefusal
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SQL tasks against a real SQLite. JavaScript needs the engine of a phone, so its test is in PhoneTest. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CodeTest {
    private val tasks = PracticeContent(ApplicationProvider.getApplicationContext<Application>()).codeTasks.filter { it.kind == CodeKind.SQL }
    private fun run(sql: String) = runBlocking { SqlRunner.run(tasks.first().setup, sql) }

    @Test fun everyModelAnswerPassesOnBothSetsOfData() = runBlocking {
        assertEquals(12, tasks.size)
        for (t in tasks) { assertEquals(t.id, 2, SqlRunner.check(t, t.reference!!).first); assertTrue(t.id, SqlRunner.tables(t.setup).isNotEmpty()) }
    }

    /** Somebody reads the right rows from the screen and types them in. */
    @Test fun aTypedInAnswerPassesOnlyOneSet() = runBlocking {
        for (t in tasks) {
            val rows = (SqlRunner.run(t.setup, t.reference!!) as SqlResult.Rows).rows
            val typed = if (rows.isEmpty()) "SELECT 1 WHERE 0" else "VALUES " + rows.joinToString { r -> r.joinToString(prefix = "(", postfix = ")") { v -> when (v) { null -> "NULL"; is Number -> "$v"; else -> "'" + "$v".replace("'", "''") + "'" } } }
            assertEquals(t.id, 1, SqlRunner.check(t, typed).first)
        }
    }

    @Test fun aQueryWithoutAnEndIsStopped() {
        val time = measureTime { assertEquals(SqlResult.TooSlow, run("WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n) SELECT COUNT(*) FROM n")) }
        assertTrue("$time", time < 6.seconds); assertTrue(run("SELECT 1") is SqlResult.Rows)
    }

    @Test fun onlyTheCommandIsRefused() {
        assertEquals(SqlResult.Refused(SqlRefusal.FORBIDDEN), run("WITH a AS (SELECT 1) ATTACH 'x.db' AS y"))
        assertTrue(run("SELECT 'attach' -- attach\n, /* pragma */ 1") is SqlResult.Rows); assertEquals(SqlResult.Refused(SqlRefusal.TWO_STATEMENTS), run("SELECT 1; SELECT 2"))
        val failed = run("SELECT x FROM nowhere") as SqlResult.Failed; assertTrue(failed.message, "no such table" in failed.message)
        val many = run("WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n WHERE x < 5000) SELECT x FROM n") as SqlResult.Rows; assertEquals(SqlRunner.MOST_ROWS, many.rows.size); assertTrue(many.cut)
    }
}
