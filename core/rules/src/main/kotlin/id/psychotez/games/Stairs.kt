package id.psychotez.games

/** Two right answers in a row go up a level, one wrong answer goes down. */
data class Stairs(val level: Int = 1, val inRow: Int = 0) {
    fun after(right: Boolean): Stairs = if (!right) Stairs((level - 1).coerceAtLeast(1)) else if (inRow + 1 >= 2) Stairs((level + 1).coerceAtMost(TOP)) else copy(inRow = inRow + 1)
    companion object { const val TOP = 5; fun of(answers: List<Boolean>, start: Int = 1) = answers.fold(Stairs(start)) { s, right -> s.after(right) } }
}
