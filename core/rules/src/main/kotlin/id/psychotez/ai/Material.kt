package id.psychotez.ai

import id.psychotez.content.imports.QuestionFile
import id.psychotez.content.imports.plainText
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isEmpty
import id.psychotez.content.model.isRight
import id.psychotez.content.model.short
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef

/**
 * A question as plain text for a model, with the letters that the user sees. Null when the question cannot be understood
 * without its picture, or when its answer is not something that can be said in words.
 */
fun Question.exercise(answer: Answer?): Exercise? = material(answer, needsKey = true)
private fun Question.material(answer: Answer?, needsKey: Boolean): Exercise? {
    val names = names(body.response); val key = key?.let { told(body, it, names) } ?: if (needsKey) return null else ""
    val text = (listOfNotNull(task) + listOf(shared, body.stem).map { it.told() ?: return null } + listOfNotNull(parts(body.response))).filter { it.isNotBlank() }.joinToString("\n\n"); val options = (body.response as? Response.Choice)?.options.orEmpty().map { o -> Choice(names.getValue(o.id), o.blocks.told()?.ifBlank { null } ?: return null) }
    if (text.isBlank() || text.length + options.sumOf { it.text.length } > MOST_LETTERS) return null
    // The explanation of a book speaks of the letters in the book. When the options are mixed, it would point to the wrong ones.
    val moved = names.any { (id, name) -> id != name }
    return Exercise(text, options, key, answer?.takeIf { !it.isEmpty() }?.let { told(body, it, names) }, why.takeIf { !moved }?.plainText()?.ifBlank { null }, stays = staysHere)
}
/** Why the key is right, for an answer that is not. Null when there is nothing to explain in words. */
fun Question.askWhy(answer: Answer?, lang: Lang): AiAsk.Explain? { val part = fraction(answer) ?: return null; return if (isRight(part, key ?: return null)) null else exercise(answer)?.let { AiAsk.Explain(ref.textsName, it, lang) } }
/** The question in easy words. Only when there are enough words to get lost in, and never with the key. */
fun Question.askEasy(lang: Lang): AiAsk.Simplify? = exercise(null)?.takeIf { e -> e.question.count { it == ' ' } >= 14 }?.let { AiAsk.Simplify(ref.textsName, it.copy(key = "", explanation = null), lang) }
/** Points for a text that the user wrote freely. A few words give nothing to rate. */
fun Question.askRating(answer: Answer?, lang: Lang): AiAsk.RateEssay? { val text = (answer as? Answer.Free)?.text?.trim() ?: return null; val task = (shared + body.stem).told() ?: return null; return if (Evidence.words(text).size < 20 || staysHere) null else AiAsk.RateEssay(ref.textsName, WrittenAnswer(task, text), lang) }

/** A second solution, by somebody who does not see the key. Only for answers that can be compared: letters, or one result. */
fun Question.askKey(lang: Lang): AiAsk.CheckKey? = if (body.response is Response.Choice || (body.response as? Response.Fields)?.fields?.size == 1) material(null, needsKey = false)?.let { AiAsk.CheckKey(ref.textsName, it.copy(key = "", explanation = null), lang) } else null
/** What a model answered, as a key. Null when it fits none of the options. */
fun Question.keyOf(solution: AiResult.Solution): AnswerKey? = when (val r = body.response) {
    is Response.Choice -> names(r).let { names -> KeyOpinion.names(solution.answer, r.options.map { Choice(names.getValue(it.id), it.blocks.told().orEmpty()) })?.let { said -> r.options.map { it.id }.filter { names[it] in said } }?.takeIf { it.size in r.min.coerceAtLeast(1)..r.max }?.let { AnswerKey.Choice(it) } }
    is Response.Fields -> r.fields.singleOrNull()?.let { f -> solution.answer.trim().trimEnd('.').ifBlank { null }?.let { AnswerKey.Fields(mapOf(f.id to listOf(it))) } }
    else -> null
}
/** Compares a second solution with the key that counts. Null when there is no such key yet. */
fun Question.compare(solution: AiResult.Solution, computed: Boolean): KeyOpinion? {
    val one = key; if (one is AnswerKey.Choice && one.also.isNotEmpty()) { val theirs = keyOf(solution) as? AnswerKey.Choice; if (theirs != null && one.accepts(theirs.ids)) return KeyOpinion.SAME }
    val names = names(body.response); val ours = key?.let { told(body, it, names) } ?: return null
    return KeyOpinion.of(solution.answer, ours, (body.response as? Response.Choice)?.options.orEmpty().map { Choice(names.getValue(it.id), it.blocks.told().orEmpty()) }, computed)
}

/** Banks whose own rules forbid to pass their questions on. */
val STAY_HERE: Set<String?> = setOf("cog")
private val Question.staysHere: Boolean get() = (ref as? QuestionRef.Book)?.bank.let { it in STAY_HERE || it?.startsWith(QuestionFile.STAYS) == true }

/** The name under which texts about this question are kept. Those about a book go when the book goes. */
val QuestionRef.textsName: String get() = if (this is QuestionRef.Book) bookTexts(id) else name
fun bookTexts(itemId: String) = "book:$itemId"
/** The id of the question, or null when the texts are about something else. */
fun bookOf(refId: String): String? = refId.removePrefix("book:").takeIf { it != refId }

/** Long enough for a page of text with its question. The small model has room for about three times as many letters as tokens. */
private const val MOST_LETTERS = 6_000

/** The letters on the screen: those of the question, or by their place when the options were mixed. */
private fun names(r: Response): Map<String, String> {
    val ids = (r as? Response.Choice)?.options?.map(Option::id) ?: return emptyMap()
    return ids.withIndex().associate { (i, id) -> id to if (ids.all { it.length <= 2 } && ids == ids.sorted()) id else ('A' + i).toString() }
}

/** Null when there is a picture in it. Columns are set apart, so that a table can still be read. */
private fun List<Block>.told(): String? = map { b ->
    when (b) {
        is Block.Figure, is Block.Drawn -> return null
        is Block.Table -> (listOf(b.header) + b.rows).filter { it.isNotEmpty() }.joinToString("\n") { it.joinToString(" | ") }
        is Block.Hold -> b.blocks.told() ?: return null
        is Block.Tabs -> b.pages.map { p -> p.title + "\n" + (p.blocks.told() ?: return null) }.joinToString("\n\n")
        is Block.Speech -> b.lines.joinToString("\n") { "${it.voice}: ${it.text}" }
        is Block.Text, is Block.Code -> listOf(b).plainText()
    }
}.joinToString("\n").trim()

/** What the answer consists of, where the question itself does not say it. */
private fun parts(r: Response): String? = when (r) {
    is Response.Fields -> r.fields.takeIf { it.size > 1 }?.joinToString("\n") { "- " + it.label }
    is Response.Order -> r.members.joinToString("\n") { "- " + it.text }
    is Response.Matrix -> r.rows.joinToString("\n") { "- " + it.blocks.plainText() } + "\n(" + r.columns.joinToString(" / ") { it.text } + ")"
    is Response.Cloze -> r.blanks.withIndex().joinToString("\n") { (i, b) -> "${i + 1}: " + b.joinToString(" / ") { it.text } }
    else -> null
}

private fun told(body: ItemBody, key: AnswerKey, names: Map<String, String>): String? = when (key) {
    is AnswerKey.Choice -> if (key.all.flatten().any { it !in names }) null else key.all.joinToString(" / ") { a -> a.map(names::getValue).sorted().joinToString(", ") }
    is AnswerKey.Fields, is AnswerKey.Order, is AnswerKey.Matrix, is AnswerKey.Cloze -> key.short(body)
    else -> null
}?.ifBlank { null }

/** The answer of the user in the same form as the key. */
private fun told(body: ItemBody, answer: Answer, names: Map<String, String>): String? {
    val r = body.response
    return when {
        answer is Answer.Choice -> answer.ids.mapNotNull { names[it] }.sorted().joinToString(", ")
        answer is Answer.Fields && r is Response.Fields -> AnswerKey.Fields(answer.values.filterValues { it.isNotBlank() }.mapValues { listOf(it.value) }).short(body)
        answer is Answer.Order -> AnswerKey.Order(answer.ids).short(body)
        answer is Answer.Matrix -> AnswerKey.Matrix(answer.columnByRow).short(body)
        answer is Answer.Cloze && r is Response.Cloze -> answer.ids.toSortedMap().entries.joinToString("; ") { (i, id) -> "${i + 1}: ${r.blanks.getOrNull(i)?.find { it.id == id }?.text ?: id}" }
        else -> null
    }?.ifBlank { null }
}
