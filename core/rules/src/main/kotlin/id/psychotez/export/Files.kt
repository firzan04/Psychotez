package id.psychotez.export

import java.util.Locale

/** Names for files that may end up on any computer, and that never replace another file. */
object FileNames {
    private const val LONGEST = 80
    private const val REFUSED = "/\\:*?\"<>|"
    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL")

    /** A name that Windows, Android and a memory card accept. */
    fun clean(name: String): String {
        val cut = name.map { if (it in REFUSED || it.isISOControl()) '-' else it }.joinToString("").trim().take(LONGEST).trimEnd('.', ' ').trimStart('.')
        return if (cut.isEmpty() || cut.uppercase() in RESERVED) "-$cut" else cut
    }

    /**
     * The first free name: "name", then "name (2)", and so on. Files that belong together get the same number.
     * @param taken everything that is in the folder already, with the letters as they are. Most folders make no difference between large and small ones
     */
    fun free(name: String, endings: List<String>, taken: Collection<String>): String {
        val there = taken.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }.first { n -> endings.none { "$n.$it".lowercase(Locale.ROOT) in there } }
    }
}

/** A table that a spreadsheet opens with its columns apart, in every region, and that it never runs. */
object Csv {
    private const val MARK = "\uFEFF"

    /** @param comma whether decimals are written with a comma, as in Indonesia. The columns are then parted by semicolons */
    fun write(rows: List<List<Any?>>, comma: Boolean): String = rows.joinToString("", MARK) { row -> row.joinToString(if (comma) ";" else ",", postfix = "\r\n") { cell(it, comma) } }

    private fun cell(value: Any?, comma: Boolean): String = when (value) {
        null -> ""
        is Int, is Long -> value.toString()
        is Double -> String.format(Locale.ROOT, "%.1f", value).let { if (comma) it.replace('.', ',') else it }
        else -> text(value.toString())
    }
    private fun text(t: String): String {
        val safe = if (t.isNotEmpty() && t[0] in "=+-@\t\r" && !NUMBER.matches(t)) "'$t" else t
        return if (safe.any { it in "\",;\n\r" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
    private val NUMBER = Regex("[+-]?\\d+([.,]\\d+)?%?")
}
