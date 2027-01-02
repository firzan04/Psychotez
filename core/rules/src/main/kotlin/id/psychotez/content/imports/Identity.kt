package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Response
import java.security.MessageDigest

fun sha256(text: String): String = sha256(text.toByteArray())
fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
private const val HEX = "0123456789abcdef"
fun ByteArray.toHex(): String = String(CharArray(size * 2) { i -> HEX[(this[i / 2].toInt() shr (if (i % 2 == 0) 4 else 0)) and 15] })

/** The drawings of some blocks. A redrawn chart is told apart by its values. */
private fun List<Block>.figureHashes(): List<String> = flatMap { block ->
    when (block) {
        is Block.Figure -> listOf(block.asset)
        is Block.Drawn -> listOf(block.recipe + block.params)
        is Block.Hold -> block.blocks.figureHashes()
        is Block.Tabs -> block.pages.flatMap { it.blocks.figureHashes() }
        is Block.Text, is Block.Table, is Block.Speech, is Block.Code -> emptyList()
    }
}

/** What the person reads: the question and all its options. Used for searching and for finding near repeats. */
val ItemBody.plainText: String
    get() = (listOf(stem.plainText()) + when (val r = response) {
        is Response.Choice -> r.options.map { it.blocks.plainText() }
        is Response.Matrix -> r.rows.map { it.blocks.plainText() } + r.columns.map { it.text }
        is Response.Cloze -> r.blanks.flatten().map { it.text }
        is Response.Pairs -> r.members.map { it.text }
        is Response.Order -> r.members.map { it.text }
        is Response.QSort -> r.cards.map { it.text }
        is Response.Cells -> r.labels
        is Response.Fields -> r.fields.map { it.label }
        is Response.Solutions, is Response.Free, is Response.Play -> emptyList()
    }).filter { it.isNotBlank() }.joinToString("\n")

/** The same hash means the same drawings, whatever is written beside them. Null without any drawing. */
fun ItemBody.figureHash(): String? {
    val own = stem.figureHashes() + when (val r = response) {
        is Response.Choice -> r.options.flatMap { it.blocks.figureHashes() }.sorted()
        is Response.Cells -> r.assets
        else -> emptyList()
    }
    return if (own.isEmpty()) null else sha256(own.joinToString("\u001F"))
}

/**
 * Two questions with the same wording, options in any order, the same drawings and the same right answer are one question.
 * @param shared the hash of the text or chart that belongs to it
 */
class Identity(body: ItemBody, key: AnswerKey?, shared: String?) {
    private val options = (body.response as? Response.Choice)?.options.orEmpty()
    private val stem = body.stem.plainText() + (shared?.let { "\u001D$it" } ?: "") +
        if (body.response is Response.Choice) "" else "\u001D" + ContentJson.encodeToString(Response.serializer(), body.response)
    private val figures = mapOf("stem" to body.stem.figureHashes().joinToString("\u001F")) + options.associate { "opt:${it.id}" to it.blocks.figureHashes().joinToString("\u001F") }
    private val answer = when (key) {
        null -> emptyList()
        is AnswerKey.Choice -> key.ids
        else -> listOf(ContentJson.encodeToString(AnswerKey.serializer(), key))
    }
    private fun hash(correct: List<String>) = contentHash(stem, options.associate { it.id to it.blocks.plainText() }, correct, figures)
    val content: String = hash(answer)
    /** Equal for two questions that differ only in their answer: one of the two must be wrong. */
    val withoutKey: String = hash(emptyList())
}

private val NUMBER = Regex("\\d+(?:[.,]\\d+)*")
/** Questions made from one template differ only in their numbers. */
fun ItemBody.template(): String = NUMBER.replace(stem.plainText().lowercase(), "#").replace(Regex("\\s+"), " ")

/**
 * Finds texts that share at least [limit] of their three-letter pieces and hold the same numbers.
 * Two such texts must share one of their rarest pieces, so only those are looked up and a big bank stays fast.
 */
class NearRepeats(private val limit: Double = 0.8) {
    class Text(val id: String, val text: String, val group: String?)
    class Pair(val a: String, val b: String, val score: Float)

    private class Entry(val source: Text, val pieces: IntArray, val length: Int)

    /** Texts with one [Text.group] are known to belong together and are not compared. */
    fun find(texts: List<Text>): List<Pair> = texts.groupBy { t -> NUMBER.findAll(t.text).map { it.value }.sorted().joinToString(" ") }.values.filter { it.size > 1 }.flatMap(::within)

    private fun within(texts: List<Text>): List<Pair> {
        val numbers = HashMap<String, Int>(); val counts = ArrayList<Int>()
        val raw = texts.map { t ->
            val words = " " + t.text.lowercase().replace(Regex("\\s+"), " ").trim() + " "
            (0..words.length - 3).map { words.substring(it, it + 3) }.toSet().map { piece ->
                val n = numbers.getOrPut(piece) { counts += 0; counts.size - 1 }
                counts[n]++; n
            } to words.length
        }
        val byRarity = counts.indices.sortedBy { counts[it] }
        val rank = IntArray(counts.size).also { for ((r, n) in byRarity.withIndex()) it[n] = r }
        val entries = texts.zip(raw) { t, (pieces, length) -> Entry(t, IntArray(pieces.size) { rank[pieces[it]] }.apply { sort() }, length) }
        val lookup = HashMap<Int, ArrayList<Int>>(); val out = ArrayList<Pair>()
        for ((i, e) in entries.withIndex()) {
            val rare = e.pieces.size - kotlin.math.ceil(limit * e.pieces.size).toInt() + 1
            val seen = HashSet<Int>()
            for (k in 0 until minOf(rare, e.pieces.size)) {
                val others = lookup.getOrPut(e.pieces[k]) { ArrayList() }
                for (j in others) if (seen.add(j)) {
                    val o = entries[j]
                    if (e.source.group != null && e.source.group == o.source.group) continue
                    if (minOf(e.length, o.length) < maxOf(e.length, o.length) * 0.75) continue
                    val score = jaccard(e.pieces, o.pieces)
                    if (score >= limit) out += Pair(minOf(e.source.id, o.source.id), maxOf(e.source.id, o.source.id), score.toFloat())
                }
                others += i
            }
        }
        return out
    }

    private fun jaccard(a: IntArray, b: IntArray): Double {
        var i = 0; var j = 0; var common = 0
        while (i < a.size && j < b.size) when { a[i] == b[j] -> { common++; i++; j++ } a[i] < b[j] -> i++ else -> j++ }
        return common.toDouble() / (a.size + b.size - common)
    }
}
