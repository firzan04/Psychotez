package id.psychotez.pack

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Label
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import id.psychotez.board.CodeBoard
import id.psychotez.board.CodeRef
import id.psychotez.board.Made
import id.psychotez.code.CodeKind
import id.psychotez.code.CodeTask
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** A dialogue with its questions, written for this app. */
@Serializable data class Dialogue(val id: String, val level: Int, val title: String, val lines: List<Block.Line>, val questions: List<Question>) {
    @Serializable data class Question(val ask: String, val options: List<String>, val right: Int, val why: Both)
}
@Serializable data class DialogueFile(val v: Int, val dialogues: List<Dialogue>)

private fun blocks(text: String): List<Block> = listOf(Block.Text(listOf(Run(text))))

/** The questions about one dialogue. The words are shown only after the answer. */
fun Dialogue.made(lang: Lang): List<Made> = questions.mapIndexed { i, q ->
    Made(
        "listening:$id:$i", level, "eng.listening", ItemType.SINGLE_CHOICE,
        ItemBody(stem = blocks(q.ask), response = Response.Choice(q.options.mapIndexed { o, t -> Option("ABCD"[o].toString(), blocks(t)) })), AnswerKey.Choice(listOf("ABCD"[q.right].toString())),
        shared = listOf(Block.Speech(lines)), why = blocks(q.why.of(lang)), seconds = 45, guess = 1.0 / q.options.size,
    )
}

/** Reading tasks become ordinary questions. The others open the editor. */
fun CodeTask.made(lang: Lang, seed: Long): Made {
    val why = why?.let { blocks(it.of(lang)) }.orEmpty(); val maker = "code:$id"
    return when (kind) {
        CodeKind.TRACE -> Made(maker, level, SKILL, ItemType.FIELDS, ItemBody(stem = listOf(Block.Code(code!!, language.orEmpty())), response = Response.Fields(fields.mapIndexed { i, f -> Field("f$i", f.label, if (f.value.toBigDecimalOrNull() != null) FieldKind.DECIMAL else FieldKind.WORDS) })), AnswerKey.Fields(fields.withIndex().associate { (i, f) -> "f$i" to listOf(f.value) }), why = why, task = prompt.of(lang), seconds = seconds)
        CodeKind.ORDER -> Made(maker, level, SKILL, ItemType.SEQUENCE, ItemBody(stem = blocks(prompt.of(lang)), response = Response.Order(lines.mapIndexed { i, l -> Label("$i", l) }.shuffled(Random(seed)))), AnswerKey.Order(lines.indices.map { "$it" }, accepted.map { o -> o.map { "$it" } }), why = why, seconds = seconds)
        CodeKind.SQL, CodeKind.JS -> Made(maker, level, SKILL, ItemType.BOARD, ItemBody(stem = blocks(prompt.of(lang)), response = Response.Play(CodeBoard.kind, CodeBoard.writeTask(CodeRef(id)))), AnswerKey.Rules, why = why, seconds = seconds)
    }
}
/** Code tasks do not belong to any skill of the question database. The engine leaves them out. */
const val SKILL = "code"
