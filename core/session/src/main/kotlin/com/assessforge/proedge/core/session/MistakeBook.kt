package com.assessforge.proedge.core.session

import androidx.room3.withWriteTransaction
import id.psychotez.ai.Cause
import id.psychotez.content.model.Answer
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isRight
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.pack.QuestionRef
import id.psychotez.progress.MistakeRow
import id.psychotez.progress.NoteCount
import id.psychotez.progress.NoteRow
import id.psychotez.progress.ProgressDatabase
import id.psychotez.review.Mistake
import id.psychotez.review.Mistakes
import id.psychotez.review.Tag
import id.psychotez.review.TagSource
import id.psychotez.review.target
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where a saved answer lies. */
data class Place(val session: String, val position: Int)
/** @property hints how many of them are only suggested. @property skills the kinds of questions that they come from, the most frequent first */
data class MistakeCount(val code: Mistake, val n: Int, val hints: Int, val skills: List<String>)

/** What went wrong, and what the user wants to remember: kinds of mistakes in saved answers, and notes about kinds of questions. The engine never reads any of it. */
class MistakeBook(private val db: ProgressDatabase, private val loader: QuestionLoader, private val clock: SessionClock) {
    private val dao = db.review(); private val busy = Mutex()

    /** Looks at all wrong answers since [from] that the rules have not seen yet. Each is looked at once, unless its key or the rules change. */
    suspend fun look(from: Long = 0) = withContext(Dispatchers.Default) { busy.withLock {
        val packs = HashMap<String, Pack>()
        for (w in dao.unexamined(from, Mistakes.VERSION)) {
            val q = loader.load(QuestionRef.read(w.contentJson), Lang.valueOf(w.language)) ?: continue; val key = q.key ?: continue
            val answer = w.answerJson?.let { ContentJson.decodeFromString(Answer.serializer(), it) }; val pack = w.packJson?.let { json -> packs.getOrPut(json) { PackJson.decodeFromString(Pack.serializer(), json) } }
            val fine = !w.timedOut && isRight(q.fraction(answer) ?: 0.0, key)
            val found = if (fine) emptySet() else Mistakes.find(q, answer, w.timedOut, w.activeMs, pack?.target(w.part ?: 0, w.position, q.seconds) ?: q.seconds, penalty = (pack?.wrongPoints ?: 0) < 0)
            db.withWriteTransaction {
                dao.dropFound(w.sessionId, w.position); val own = dao.tags(w.sessionId, w.position).filter { it.source == TagSource.USER }.map { it.code }
                dao.saveTags(found.filter { it.code !in own }.map { MistakeRow(w.sessionId, w.position, it.code, it.source, clock.wall()) }); dao.examined(w.sessionId, w.position, Mistakes.VERSION)
            }
        }
    } }

    /** The tags of these sessions, at once and after every change. */
    fun tags(sessions: List<String>): Flow<Map<Place, List<Tag>>> = dao.tags(sessions).map { rows -> rows.groupBy({ Place(it.sessionId, it.position) }) { Tag(it.code, it.source) }.mapValues { (_, t) -> t.sortedWith(compareBy({ it.source }, { it.code })) } }

    /** A tap on a kind of mistake: a guess becomes the user's own word, a sure one goes, a new one comes. */
    suspend fun tap(at: Place, code: Mistake) {
        val old = dao.tags(at.session, at.position).find { it.code == code }
        if (old == null || Tag(old.code, old.source).suggested) dao.saveTags(listOf(MistakeRow(at.session, at.position, code, TagSource.USER, clock.wall()))) else dao.dropTag(at.session, at.position, code)
    }
    /** What a model thinks. It never replaces what somebody more certain said. */
    suspend fun suggest(at: Place, cause: Cause) {
        val code = Mistake.of(cause); if (code == Mistake.OTHER || dao.tags(at.session, at.position).any { it.code == code }) return
        dao.saveTags(listOf(MistakeRow(at.session, at.position, code, TagSource.MODEL, clock.wall())))
    }

    /** Kinds of mistakes since [from], the most frequent first. */
    suspend fun counts(from: Long): List<MistakeCount> { look(from)
        return dao.tagsSince(from).groupBy { it.code }.map { (code, rows) -> MistakeCount(code, rows.size, rows.count { Tag(it.code, it.source).suggested }, rows.groupingBy { it.skillId }.eachCount().entries.sortedByDescending { it.value }.map { it.key }) }.sortedWith(compareBy({ -it.n }, { it.code }))
    }

    // ---- the notebook ----
    val noted: Flow<List<NoteCount>> get() = dao.noted()
    fun notes(skill: String): Flow<List<NoteRow>> = dao.notes(skill)
    /** @param about the answer that the note is about */
    suspend fun write(skill: String, text: String, about: Place? = null) { if (text.isNotBlank()) dao.saveNote(NoteRow(UUID.randomUUID().toString(), skill, about?.let { a -> db.progress().items(a.session).find { it.position == a.position }?.let { (QuestionRef.read(it.contentJson) as? QuestionRef.Book)?.id } }, about?.session, about?.position, text.trim(), pinned = false, clock.wall())) }
    suspend fun change(note: NoteRow, text: String) { if (text.isBlank()) dao.dropNote(note.noteId) else dao.saveNote(note.copy(text = text.trim(), updatedAt = clock.wall())) }
    suspend fun pin(note: NoteRow) = dao.saveNote(note.copy(pinned = !note.pinned))
    suspend fun drop(note: NoteRow) = dao.dropNote(note.noteId)
}
