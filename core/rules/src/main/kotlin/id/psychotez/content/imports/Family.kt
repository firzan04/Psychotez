package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val KEY = Regex("^\\d+\\.\\d{3} \\(([A-E])\\)\\s*")
private val NUMBER = Regex("^\\d+\\.\\d{3}\\s+")
/** One question asks for a list that has to be kept in mind; its text stands before this sentence. */
private val HOLD_ENDS = listOf(Regex("(?<=\\.) Now work out "), Regex("(?<=\\.) Carry out the instructions "))
private val APPLY = Regex("Apply .*? to ")
private val OPERATOR = Regex("\\(.\\)")
private const val HOLD_SECONDS = 20
private const val MODEL_ANSWER = "Jawaban model."
private const val OPEN_SECONDS = 600

/** The 51-family and the next-generation bank: one of three to five options, with an Indonesian explanation. */
class FamilyDrafts(private val bank: String) {
    fun draft(reader: QuestionReader, section: ParsedSection, q: RawQuestion): Draft {
        if (section.code == "C7") return open(reader, q)
        val chart = bank == "b51" && section.code == "16"
        val skip = NUMBER.find(q.lines[0].text)!!.value.length
        val lines = if (chart) q.lines.filter { it.size > 6f } else q.lines
        val parts = reader.read(q, skip, below = if (bank == "b51" && section.code == "31") 12f else 2f, lines = lines)
        var stem = parts.stem
        var figures = parts.figures
        if (chart) { stem = withBars(stem, q.printedId); figures = emptyMap() }
        if (bank == "ugb" && section.code == "7") stem = hold(stem)
        val printed = section.keys[q.printedId]
        val found = printed?.let { KEY.find(it.lines[0].text) }
        return Draft(
            ItemDraft(
                printedId = q.printedId, sectionCode = section.code, lang = "en",
                body = ItemBody(stem = stem, response = Response.Choice(parts.options.map { (letter, blocks) -> Option(letter.toString(), blocks) })),
                key = found?.let { AnswerKey.Choice(listOf(it.groupValues[1])) }, keyOrigin = found?.let { "PRINTED" },
                explanation = if (printed == null || found == null) emptyList() else reader.rich.paragraphs(printed.lines.mapIndexed { i, l -> if (i == 0) Piece(l, found.value.length) else Piece(l) }),
                stepCount = steps(section.code, stem), page = q.lines[0].page, keyPage = printed?.lines?.get(0)?.page,
            ),
            figures,
        )
    }

    /** An exercise without options: "Latihan T1 — …", then "Soal. …" and "Jawaban model. …". */
    private fun open(reader: QuestionReader, q: RawQuestion): Draft {
        val at = q.lines.indexOfFirst { it.text.startsWith(MODEL_ANSWER) }
        fun text(lines: List<TextLine>, head: String) = reader.rich.paragraphs(lines.mapIndexed { i, l -> if (i == 0) Piece(l, head.length) else Piece(l) }, paragraphs = false)
        return Draft(
            ItemDraft(
                printedId = q.printedId, sectionCode = "C7", lang = "en", body = ItemBody(stem = text(q.lines.subList(1, at), "Soal."), response = Response.Free(OPEN_SECONDS)),
                explanation = text(q.lines.drop(at), MODEL_ANSWER), page = q.lines[0].page,
            ),
            emptyMap(),
        )
    }

    /** The numbers above the printed bars are their heights on paper. The values come from the table under the chart. */
    private fun withBars(stem: List<Block>, id: String): List<Block> {
        val at = stem.indexOfFirst { it is Block.Table }
        if (at < 0) return stem.filter { it !is Block.Figure }
        val table = stem[at] as Block.Table
        val bars = Block.Drawn("bars", JsonObject(mapOf(
            "labels" to JsonArray(table.header.drop(1).map(::JsonPrimitive)),
            "values" to JsonArray(table.rows[0].drop(1).map { v -> JsonPrimitive(v.replace(",", "").toDouble()) }),
        )), id)
        return stem.take(at).filter { it !is Block.Figure } + bars + stem.drop(at).filter { it !is Block.Figure }
    }

    private fun hold(stem: List<Block>): List<Block> {
        val first = stem.firstOrNull() as? Block.Text ?: return stem
        val at = HOLD_ENDS.firstNotNullOfOrNull { it.find(first.plain) }?.range?.first ?: return stem
        return listOf(Block.Hold(listOf(first.take(at)), HOLD_SECONDS), first.drop(at)) + stem.drop(1)
    }

    private fun steps(section: String, stem: List<Block>): Int? = when (bank to section) {
        "b51" to "1" -> APPLY.find(stem.plainText())?.let { OPERATOR.findAll(it.value).count() }
        "b51" to "2" -> 2
        "ugb" to "2" -> (stem.lastOrNull() as? Block.Text)?.plain?.split(' ')?.count { it.isNotEmpty() }
        else -> null
    }
}
