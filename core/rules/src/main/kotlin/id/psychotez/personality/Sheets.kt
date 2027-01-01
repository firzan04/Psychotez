package id.psychotez.personality

/** How many words the person ranks, ticks and so on decides how one answer is written. */
enum class Instrument(val width: Int, val spaced: Boolean = false, val selfReport: Boolean = true) {
    P1(2, spaced = true), P2(1), P3(4, spaced = true), P4(1), P5(1), P6(1), P7(2, spaced = true, selfReport = false), P8(1), P9(1), P10(1);
    val code = name.lowercase()
    companion object { const val ITEMS = 50; fun of(code: String) = entries.first { it.code == code } }
}

/**
 * The answers to one instrument, 50 cells. A cell, or a part of it, that has no answer yet holds [NONE].
 * The text form is what the app saves, and every result is worked out from it again.
 *
 * P1, P7: the letter of Most (Best), then of Least (Worst). P2: 1 to 5. P3: the ranks of the words A to D. P4: one hexadecimal digit for the ticks.
 * P5: T or F. P6, P9: a, b or c. P8: A to C. P10: the column of the card, 1 to 7.
 */
data class Sheet(val instrument: Instrument, val cells: List<String>) {
    init { require(cells.size == Instrument.ITEMS && cells.all { it.length == instrument.width }) }

    operator fun get(item: Int) = cells[item]
    fun with(item: Int, cell: String) = copy(cells = cells.toMutableList().also { it[item] = cell })
    fun done(item: Int) = valid(instrument, cells[item])
    val answered get() = cells.indices.count(::done)
    /** The first item without an answer, or null when everything is answered. */
    val next get() = cells.indices.firstOrNull { !done(it) }
    /** Everything is answered by the rules, so it can be scored. Nothing is ever filled in. */
    val complete get() = next == null && (instrument != Instrument.P10 || COLUMNS.indices.all { c -> cells.count { it == (c + 1).toString() } == COLUMNS[c] })

    override fun toString() = cells.joinToString(if (instrument.spaced) " " else "")

    companion object {
        const val NONE = '-'
        /** How many of the 50 cards each column takes. */
        val COLUMNS = listOf(3, 6, 9, 14, 9, 6, 3)
        fun empty(i: Instrument) = Sheet(i, List(Instrument.ITEMS) { NONE.toString().repeat(i.width) })
        /** Null when the text cannot be a sheet of this instrument. */
        fun read(i: Instrument, text: String): Sheet? = (if (i.spaced) text.split(' ') else text.map { it.toString() }).takeIf { c -> c.size == Instrument.ITEMS && c.all { it.length == i.width } }?.let { Sheet(i, it) }

        fun valid(i: Instrument, c: String): Boolean = when (i) {
            Instrument.P1, Instrument.P7 -> c[0] in 'A'..'D' && c[1] in 'A'..'D' && c[0] != c[1]
            Instrument.P2 -> c[0] in '1'..'5'
            Instrument.P3 -> c.toSet() == setOf('1', '2', '3', '4')
            Instrument.P4 -> c[0] in '0'..'9' || c[0] in 'A'..'F'
            Instrument.P5 -> c == "T" || c == "F"
            Instrument.P6 -> c == "a" || c == "b"
            Instrument.P8 -> c[0] in 'A'..'C'
            Instrument.P9 -> c[0] in 'a'..'c'
            Instrument.P10 -> c[0] in '1'..'7'
        }
    }
}

// ---------- what a tap does to a cell ----------
/** Most or Least (Best or Worst) goes to an option. An option cannot be both, and a second tap takes the choice back. */
fun pairCell(cell: String, place: Int, letter: Char): String {
    val c = cell.toCharArray(); val again = c[place] == letter
    c[place] = if (again) Sheet.NONE else letter; if (c[1 - place] == letter) c[1 - place] = Sheet.NONE
    return String(c)
}
/** A word gets the next free rank. A tap on a word with a rank takes its rank back, and later ranks move up. */
fun rankCell(cell: String, word: Int): String {
    val c = cell.toCharArray(); val had = c[word]
    if (had == Sheet.NONE) c[word] = '1' + c.count { it != Sheet.NONE } else for (i in c.indices) if (i == word) c[i] = Sheet.NONE else if (c[i] > had) c[i] = c[i] - 1
    return String(c)
}
fun ticks(cell: String): Set<Int> = cell.singleOrNull()?.digitToIntOrNull(16)?.let { bits -> (0..3).filter { bits and (8 shr it) != 0 }.toSet() }.orEmpty()
fun tickCell(ticks: Set<Int>): String = ticks.sumOf { 8 shr it }.digitToChar(16).uppercase()
