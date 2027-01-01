package com.assessforge.proedge.core.session

import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef

/** Turns what was saved into questions again. */
class QuestionLoader(private val books: QuestionStore, private val content: ContentDatabase) {
    /** Null when the book is no longer there. */
    suspend fun load(ref: QuestionRef, lang: Lang): Question? = when (ref) {
        is QuestionRef.Own -> ref.made.let { m -> Question(ref, m.body, m.type, m.shared, m.key, m.why, m.task, null, seconds = m.seconds) }
        is QuestionRef.Book -> books.load(ref.id, lang)?.let { q ->
            val choice = q.body.response as? Response.Choice
            val body = if (choice == null || ref.order.isEmpty()) q.body else q.body.copy(response = choice.copy(options = ref.order.mapNotNull { id -> choice.options.find { it.id == id } }))
            val shared = if (ref.tabs.isEmpty()) q.shared else listOf(Block.Tabs(ref.tabs.mapIndexed { i, id -> Block.Page("${i + 1}", books.load(id, lang)?.shared.orEmpty()) }))
            Question(ref, body, q.item.type, shared, q.key, q.explanation, q.task, q.hint, mixed = ref.order.isNotEmpty(), tab = ref.tabs.takeIf { it.isNotEmpty() }?.let { tabs -> tabs.indexOfFirst { content.items().item(it)?.stimulusId == q.item.stimulusId } }, seconds = q.item.targetSeconds)
        }
    }
}
