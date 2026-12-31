package id.psychotez.content.imports

/**
 * Small equations as the books print them: "2 X + 3 Y = 30", "X x Y = 4 Z + 10", "2 ○ + □ = 2 △".
 * Two factors side by side are multiplied. There are no brackets and no division.
 */
class Equation private constructor(private val left: List<Term>, private val right: List<Term>, val text: String) {
    private class Term(val sign: Int, val number: Long, val names: List<String>)

    val names: Set<String> = (left + right).flatMap { it.names }.toSet()

    /** False as well when a value is missing. */
    fun holds(values: Map<String, Int>): Boolean {
        fun sum(terms: List<Term>): Long? = terms.fold(0L as Long?) { total, term ->
            val product = term.names.fold(term.number as Long?) { p, name -> values[name]?.let { v -> p?.times(v) } }
            if (total == null || product == null) null else total + term.sign * product
        }
        val l = sum(left)
        return l != null && l == sum(right)
    }

    companion object {
        /** Returns null for a text that is no equation. */
        fun parse(text: String): Equation? {
            val sides = text.split('=')
            if (sides.size != 2) return null
            val left = side(sides[0]); val right = side(sides[1])
            return if (left == null || right == null) null else Equation(left, right, text.trim().replace(Regex("\\s+"), " "))
        }

        private fun side(text: String): List<Term>? {
            val out = ArrayList<Term>(); var sign = 1; var number = 1L; var names = ArrayList<String>(); var empty = true
            fun end(): Boolean { if (empty) return false; out += Term(sign, number, names); number = 1; names = ArrayList(); empty = true; return true }
            for (token in TOKEN.findAll(text).map { it.value }) when {
                token[0].isDigit() -> { number *= token.toLong(); empty = false }
                token == "+" || token == "-" || token == "\u2212" -> { if (!end()) return null; sign = if (token == "+") 1 else -1 }
                token == "x" || token == "\u00D7" -> if (empty) return null
                else -> { names += token; empty = false }
            }
            return if (end()) out else null
        }

        private val TOKEN = Regex("\\d+|\\S")
    }
}
