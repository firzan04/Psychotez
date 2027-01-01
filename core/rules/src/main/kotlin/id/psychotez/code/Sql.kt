package id.psychotez.code

import kotlin.math.abs

enum class SqlRefusal { EMPTY, TWO_STATEMENTS, START, FORBIDDEN }

/** Lets one harmless statement through. It looks at the words of the language, not at the text, so a word inside a comment or a string is fine. */
object SqlGuard {
    private val STARTS = setOf("SELECT", "WITH", "VALUES", "INSERT", "UPDATE", "DELETE", "CREATE")
    /** ATTACH could open the files of the app itself. */
    private val FORBIDDEN = setOf("ATTACH", "DETACH", "PRAGMA", "VACUUM", "LOAD_EXTENSION")

    fun check(sql: String): SqlRefusal? {
        val words = tokens(sql)
        if (words.isEmpty()) return SqlRefusal.EMPTY
        val end = words.indexOf(";")
        if (end >= 0 && words.drop(end).any { it != ";" }) return SqlRefusal.TWO_STATEMENTS
        if (words.any { it in FORBIDDEN }) return SqlRefusal.FORBIDDEN
        val first = words[0]
        if (first !in STARTS || (first == "CREATE" && words.getOrNull(1) != "TABLE")) return SqlRefusal.START
        return null
    }

    /** Names and keywords in capitals, and signs. Strings and comments are left out. A quoted name counts as a name. */
    fun tokens(sql: String): List<String> {
        val out = ArrayList<String>(); var i = 0
        fun until(end: Char): Int { var j = i + 1; while (j < sql.length) { if (sql[j] == end) { if (sql.getOrNull(j + 1) == end) j++ else return j }; j++ }; return sql.length }
        while (i < sql.length) {
            val c = sql[i]
            when {
                c.isWhitespace() -> i++
                sql.startsWith("--", i) -> i = sql.indexOf('\n', i).let { if (it < 0) sql.length else it }
                sql.startsWith("/*", i) -> i = sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 }
                c == '\'' -> i = until('\'') + 1
                c == '"' || c == '`' || c == '[' -> { val end = until(if (c == '[') ']' else c); out += sql.substring(i + 1, end.coerceAtMost(sql.length)).uppercase(); i = end + 1 }
                c.isLetter() || c == '_' -> { val from = i; while (i < sql.length && (sql[i].isLetterOrDigit() || sql[i] == '_')) i++; out += sql.substring(from, i).uppercase() }
                else -> { out += c.toString(); i++ }
            }
        }
        return out
    }
}

/** Rows as the database gives them: null, a number or a text. */
typealias SqlRow = List<Any?>

/** The names of the columns do not matter. The order of the rows only where the task asks for one. */
fun sameRows(a: List<SqlRow>, b: List<SqlRow>, ordered: Boolean): Boolean {
    if (a.size != b.size) return false
    if (ordered) return a.zip(b).all { (x, y) -> sameRow(x, y) }
    val left = b.toMutableList()
    return a.all { row -> val at = left.indexOfFirst { sameRow(row, it) }; if (at < 0) false else { left.removeAt(at); true } }
}
private fun sameRow(a: SqlRow, b: SqlRow) = a.size == b.size && a.zip(b).all { (x, y) -> if (x is Number && y is Number) abs(x.toDouble() - y.toDouble()) <= 1e-6 else x == y }
