package com.assessforge.proedge.core.session

import id.psychotez.board.Made
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.score
import id.psychotez.pack.SKILL
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What is saved about a question. Text of a book is never part of it, because the results may go into a backup. */
@Serializable
sealed interface QuestionRef {
    val name: String; val skill: String; val level: Int?

    /**
     * @property order the ids of the options as they stood on the screen, when they were mixed
     * @property tabs questions whose texts lie behind the tabs
     */
    @Serializable @SerialName("book")
    data class Book(val id: String, override val skill: String, override val level: Int? = null, val bank: String = "", val options: Int = 0, val conflict: Boolean = false, val order: List<String> = emptyList(), val tabs: List<String> = emptyList()) : QuestionRef { override val name get() = id }

    @Serializable @SerialName("made")
    data class Own(val made: Made) : QuestionRef { override val name get() = made.maker; override val skill get() = made.skill; override val level get() = made.level }

    fun write(): String = ContentJson.encodeToString(serializer(), this)
    companion object { fun read(json: String): QuestionRef = ContentJson.decodeFromString(serializer(), json) }
}

/**
 * A question that is ready for the screen.
 * @property mixed the options do not stand in the order of the book, so their letters come from their place
 * @property tab which of the tabs belongs to the question, if it stands under several texts
 */
class Question(
    val ref: QuestionRef, val body: ItemBody, val type: ItemType, val shared: List<Block>, val key: AnswerKey?, val why: List<Block>, val task: String?, val hint: String?,
    val mixed: Boolean = false, val tab: Int? = null,
) {
    val imported get() = ref is QuestionRef.Book
    /** From 0 to 1, or null when nothing can be right or wrong. */
    fun fraction(answer: Answer?): Double? = key?.takeIf { it !is AnswerKey.Scales }?.let { if (answer == null) 0.0 else score(body, it, answer) }
}

/** Turns what was saved into questions again. */
class QuestionLoader(private val books: QuestionStore, private val content: ContentDatabase) {
    /** Null when the book is no longer there. */
    suspend fun load(ref: QuestionRef, lang: Lang): Question? = when (ref) {
        is QuestionRef.Own -> ref.made.let { m -> Question(ref, m.body, m.type, m.shared, m.key, m.why, m.task, null) }
        is QuestionRef.Book -> books.load(ref.id, lang)?.let { q ->
            val choice = q.body.response as? Response.Choice
            val body = if (choice == null || ref.order.isEmpty()) q.body else q.body.copy(response = choice.copy(options = ref.order.mapNotNull { id -> choice.options.find { it.id == id } }))
            val shared = if (ref.tabs.isEmpty()) q.shared else listOf(Block.Tabs(ref.tabs.mapIndexed { i, id -> Block.Page("${i + 1}", books.load(id, lang)?.shared.orEmpty()) }))
            Question(ref, body, q.item.type, shared, q.key, q.explanation, q.task, q.hint, mixed = ref.order.isNotEmpty(), tab = ref.tabs.takeIf { it.isNotEmpty() }?.let { tabs -> tabs.indexOfFirst { content.items().item(it)?.stimulusId == q.item.stimulusId } })
        }
    }
}

/** Code tasks are kept apart from all measured skills. */
val QuestionRef.isMeasured get() = skill != SKILL
