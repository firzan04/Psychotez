package id.psychotez.personality

import id.psychotez.content.model.AnswerKey
import id.psychotez.pack.Both
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Two statements that say nearly the same: block and place, both counted from 1. */
@Serializable data class StatementPair(val first: List<Int>, val second: List<Int>, val meaning: Both)
/** Statements of the app's own for practising two formats. They belong to no trait, so nothing can be scored. */
@Serializable class OwnStatements(val v: Int, val blocks: List<List<Both>>, val statements: List<Both>, val pairs: List<StatementPair>) {
    companion object { val current: OwnStatements by lazy { Json.decodeFromString(serializer(), checkNotNull(OwnStatements::class.java.getResourceAsStream("/personality/formats.json")).bufferedReader().use { it.readText() }) } }
}

/** What can be said about a long list of ratings without judging anybody. @property middle null on a scale that has no middle */
data class ListFacts(val answered: Int, val ends: Int, val middle: Int?, val run: Int)
fun listFacts(cells: List<String>, options: Int): ListFacts {
    val given = cells.mapNotNull { it.toIntOrNull() }; var run = 0; var now = 0; given.forEachIndexed { i, x -> now = if (i > 0 && given[i - 1] == x) now + 1 else 1; run = maxOf(run, now) }
    fun share(n: Int) = if (given.isEmpty()) 0 else Scorer.halfUp(100 * n, given.size)
    return ListFacts(given.size, share(given.count { it == 1 || it == options }), if (options % 2 == 1) share(given.count { it == options / 2 + 1 }) else null, run)
}
/** Three statements of the practice file are about distress. Who says that they fit gets a text about help, without a score. */
fun soundsHeavy(cells: List<String>, options: Int): Boolean = listOf(7, 64, 85).any { n -> (cells.getOrNull(n - 1)?.toIntOrNull() ?: 0) >= options - 1 }
/** Pairs of statements with one meaning, of which one came first and the other last. Only ranks can show that. */
fun tornPairs(cells: List<String>, pairs: List<StatementPair> = OwnStatements.current.pairs): List<StatementPair> = pairs.filter { p ->
    fun rank(at: List<Int>) = cells.getOrNull(at[0] - 1)?.getOrNull(at[1] - 1)?.digitToIntOrNull()
    val a = rank(p.first); val b = rank(p.second); a != null && b != null && abs(a - b) == 3
}

/** The keys in the form in which the importer reads them from the book, by "instrument.item". A book that differs is another edition. */
fun ScoringData.bookKeys(): Map<String, AnswerKey> = Instrument.entries.flatMap { i ->
    key(i).mapIndexed { n, k ->
        fun letters(codes: List<String>, first: Char) = codes.mapIndexed { at, c -> (first + at).toString() to mapOf(c to 1) }.toMap()
        fun signed(c: String) = mapOf(c[0].toString() to if (c[1] == '+') 1 else -1)
        val two = k.split(' ')
        "${i.ordinal + 1}.${(n + 1).toString().padStart(2, '0')}" to AnswerKey.Scales(when (i) {
            Instrument.P1 -> letters(two, 'A'); Instrument.P2 -> mapOf("1" to signed(k)); Instrument.P3, Instrument.P8 -> letters(k.map { it.toString() }, 'A'); Instrument.P4 -> two.mapIndexed { at, c -> ('A' + at).toString() to signed(c) }.toMap()
            Instrument.P5 -> mapOf(two[1] to mapOf(two[0] to 1)); Instrument.P6 -> letters(k.map { it.toString() }, 'a'); Instrument.P7 -> mapOf(k.take(1) to mapOf("B" to 1), k.takeLast(1) to mapOf("W" to 1)); Instrument.P9 -> mapOf(two[1] to mapOf(two[0] to 1)); Instrument.P10 -> mapOf("1" to mapOf(k to 1))
        })
    }
}.toMap()
