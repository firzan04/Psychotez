package id.psychotez.content.imports

import id.psychotez.content.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The texts of questions in the other language. Every text is found by its own words, so that one line serves each question
 * that has it, and a book that is read again keeps its second language.
 * @property en from an Indonesian text to the English one
 * @property id from an English text to the Indonesian one
 * @property keep texts that are the same in both, such as names
 * @property only the same words need another translation in one question. By the id of the question or of the shared text
 * @property tested kinds of questions that test words and may be read in the other language all the same
 */
@Serializable
data class TextPack(
    val v: Int, val kind: String, val en: Map<String, String> = emptyMap(), val id: Map<String, String> = emptyMap(), val keep: List<String> = emptyList(),
    val only: Map<String, Map<String, String>> = emptyMap(), val tested: List<String> = emptyList(),
) {
    companion object {
        const val KIND = "texts"; const val VERSION = 1
        @Serializable private class Kind(val kind: String? = null)
        fun isKind(text: String) = runCatching { ContentJson.decodeFromString(Kind.serializer(), text).kind == KIND }.getOrDefault(false)
        /** Null when it is damaged, or made for a newer app. */
        fun read(text: String): TextPack? = runCatching { ContentJson.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.kind == KIND && it.v <= VERSION && (it.en.isNotEmpty() || it.id.isNotEmpty()) }
    }
}

/** Reads a question in the other language, or not at all: a text that is half in one language helps nobody. Where two packs differ, the last one counts. */
class Translations(packs: List<TextPack>) {
    private val en = HashMap<String, String>().apply { packs.forEach { putAll(it.en) } }
    private val id = HashMap<String, String>().apply { packs.forEach { putAll(it.id) } }
    private val keep = packs.flatMapTo(HashSet()) { it.keep }
    private val only = HashMap<String, Map<String, String>>().apply { packs.forEach { putAll(it.only) } }
    private val tested = packs.flatMapTo(HashSet()) { it.tested }
    val isEmpty get() = en.isEmpty() && id.isEmpty()

    private inner class Reader(private val to: Lang, place: String) {
        private val here = only[place].orEmpty(); private val all = if (to == Lang.EN) en else id
        /** Null when nobody has translated it. Signs, numbers and single letters need no translation. The space around it stays. */
        fun text(from: String): String? {
            val core = from.trim(); if (!WORD.containsMatchIn(core)) return from
            val found = here[core] ?: all[core] ?: if (core in keep) core else return null
            val start = from.indexOf(core); return from.take(start) + found + from.substring(start + core.length)
        }
        private fun <T> List<T>.each(read: (T) -> T?): List<T>? = map { read(it) ?: return null }
        fun texts(from: List<String>) = from.each(::text)
        fun labels(from: List<Label>) = from.each { l -> text(l.text)?.let { l.copy(text = it) } }
        fun options(from: List<Option>) = from.each { o -> blocks(o.blocks)?.let { o.copy(blocks = it) } }
        fun blocks(from: List<Block>): List<Block>? = from.each(::block)
        private fun block(b: Block): Block? = when (b) {
            is Block.Text -> b.runs.each { r -> text(r.t)?.let { r.copy(t = it) } }?.let { Block.Text(it) }
            is Block.Table -> texts(b.header)?.let { h -> b.rows.each(::texts)?.let { b.copy(header = h, rows = it) } }
            is Block.Drawn -> names(b.params)?.let { b.copy(params = it) }
            is Block.Hold -> blocks(b.blocks)?.let { b.copy(blocks = it) }
            is Block.Tabs -> b.pages.each { p -> text(p.title)?.let { t -> blocks(p.blocks)?.let { Block.Page(t, it) } } }?.let { Block.Tabs(it) }
            is Block.Speech -> b.lines.each { l -> text(l.text)?.let { l.copy(text = it) } }?.let { Block.Speech(it) }
            is Block.Figure, is Block.Code -> b
        }
        /** The words under a chart. */
        private fun names(params: JsonObject): JsonObject? = JsonObject(params.mapValues { (name, value) ->
            if (name != "labels" || value !is JsonArray) value else JsonArray(value.map { v -> if (v is JsonPrimitive && v.isString) JsonPrimitive(text(v.content) ?: return null) else v })
        })
        fun response(r: Response): Response? = when (r) {
            is Response.Choice -> options(r.options)?.let { r.copy(options = it) }
            is Response.Fields -> r.fields.each { f ->
                // What is saved and compared with the key are the words of the book. Only what one sees is in the other language.
                if (f.kind == FieldKind.WORDS) null else text(f.label)?.let { l -> texts(f.choices)?.let { c -> f.copy(label = l, shown = if (c == f.choices) emptyList() else c) } }
            }?.let { r.copy(fields = it) }
            is Response.Cells -> texts(r.labels)?.let { r.copy(labels = it) }
            is Response.Pairs -> labels(r.members)?.let { r.copy(members = it) }
            is Response.Order -> labels(r.members)?.let { r.copy(members = it) }
            is Response.Matrix -> options(r.rows)?.let { rows -> labels(r.columns)?.let { r.copy(rows = rows, columns = it) } }
            is Response.Cloze -> r.blanks.each(::labels)?.let { r.copy(blanks = it) }
            is Response.QSort -> labels(r.cards)?.let { r.copy(cards = it) }
            is Response.Solutions, is Response.Free, is Response.Play -> r
        }
        /** Only the task is read in the other language. Codes, names and letters that have to be compared stay as they are. */
        fun task(stem: List<Block>): List<Block>? {
            var changed = false
            val now = stem.map { b -> if (b is Block.Text) block(b)?.also { changed = changed || it != b } ?: b else b }
            return now.takeIf { changed }
        }
    }

    fun text(from: String, to: Lang): String? = Reader(to, "").text(from)
    fun blocks(from: List<Block>, to: Lang, place: String): List<Block>? = Reader(to, place).blocks(from)

    /** @return null when the question tests its own language, or when a word of it is missing in the packs */
    fun body(from: ItemBody, to: Lang, place: String, skill: String, policy: TranslationPolicy): ItemBody? = Reader(to, place).run {
        when {
            policy == TranslationPolicy.STEM_ONLY -> task(from.stem)?.let { from.copy(stem = it) }
            policy == TranslationPolicy.LOCKED && skill !in tested -> null
            else -> blocks(from.stem)?.let { stem -> response(from.response)?.let { from.copy(stem = stem, response = it) } }
        }
    }

    private companion object { val WORD = Regex("\\p{L}{2}") }
}
