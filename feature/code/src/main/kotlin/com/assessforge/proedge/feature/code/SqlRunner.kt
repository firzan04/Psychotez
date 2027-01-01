package com.assessforge.proedge.feature.code

import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import android.os.OperationCanceledException
import id.psychotez.code.CodeTask
import id.psychotez.code.SqlGuard
import id.psychotez.code.SqlRefusal
import id.psychotez.code.SqlRow
import id.psychotez.code.sameRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SqlResult {
    /** @property cut more rows would have come */
    data class Rows(val columns: List<String>, val rows: List<SqlRow>, val cut: Boolean) : SqlResult
    data class Refused(val why: SqlRefusal) : SqlResult
    data class Failed(val message: String) : SqlResult
    data object TooSlow : SqlResult
}

/** Every run gets a database of its own that exists only in memory. It cannot see any file of the app. */
object SqlRunner {
    const val MOST_ROWS = 1_000
    private const val LIMIT_MS = 2_000L
    private const val MOST_BYTES = 16L * 1024 * 1024

    suspend fun run(setup: List<String>, sql: String): SqlResult { SqlGuard.check(sql)?.let { return SqlResult.Refused(it) }; return trusted(setup, sql) }

    private suspend fun trusted(setup: List<String>, sql: String): SqlResult = withContext(Dispatchers.IO) {
        val db = SQLiteDatabase.create(null); val stop = CancellationSignal()
        val timer = launch(Dispatchers.Default) { delay(LIMIT_MS); stop.cancel() }
        try {
            setup.forEach(db::execSQL); db.maximumSize = MOST_BYTES
            // A query is run like this whatever it does, because only then can it be stopped.
            db.rawQuery(sql, null, stop).use { c ->
                c.count; val rows = ArrayList<SqlRow>(); while (rows.size < MOST_ROWS && c.moveToNext()) rows += (0 until c.columnCount).map { c.value(it) }
                SqlResult.Rows(c.columnNames.toList(), rows, c.count > MOST_ROWS)
            }
        } catch (_: OperationCanceledException) { SqlResult.TooSlow
        } catch (e: SQLException) { SqlResult.Failed(e.message.orEmpty().substringBefore(" (code").substringBefore(", while compiling").take(300))
        } catch (e: IllegalStateException) { SqlResult.Failed(e.message.orEmpty().take(300)) } finally { timer.cancel(); db.close() }
    }
    private fun Cursor.value(i: Int): Any? = when (getType(i)) { Cursor.FIELD_TYPE_NULL -> null; Cursor.FIELD_TYPE_INTEGER -> getLong(i); Cursor.FIELD_TYPE_FLOAT -> getDouble(i); Cursor.FIELD_TYPE_BLOB -> "x'" + getBlob(i).take(40).joinToString("") { "%02x".format(it) } + "'"; else -> getString(i) }

    /** Compares with the rows of the reference query on both sets of data. Gives the number of sets that agree. */
    suspend fun check(task: CodeTask, sql: String): Pair<Int, SqlResult> {
        var right = 0; var first: SqlResult? = null
        for (setup in listOf(task.setup, task.other)) { val own = run(setup, sql); if (first == null) first = own; val wanted = trusted(setup, checkNotNull(task.reference)); if (own is SqlResult.Rows && wanted is SqlResult.Rows && !own.cut && sameRows(own.rows, wanted.rows, task.ordered)) right++ }
        return right to first!!
    }
    /** The tables of a task, for the user to look at. */
    suspend fun tables(setup: List<String>): List<Pair<String, SqlResult.Rows>> = withContext(Dispatchers.IO) { Regex("(?i)create table (\\w+)").let { named -> setup.mapNotNull { named.find(it)?.groupValues?.get(1) } }.mapNotNull { name -> (trusted(setup, "SELECT * FROM $name") as? SqlResult.Rows)?.let { name to it } } }
}
