package id.psychotez.progress

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import id.psychotez.review.Mistake
import id.psychotez.review.TagSource
import kotlinx.coroutines.flow.Flow

/** What went wrong in one answer. It is for the user only and never reaches the engine. */
@Entity(
    tableName = "mistake_tag", primaryKeys = ["sessionId", "position", "code"],
    foreignKeys = [ForeignKey(entity = ItemRow::class, parentColumns = ["sessionId", "position"], childColumns = ["sessionId", "position"], onDelete = ForeignKey.CASCADE)],
)
data class MistakeRow(val sessionId: String, val position: Int, val code: Mistake, val source: TagSource, val createdAt: Long)

/**
 * The user's own words about one kind of question.
 * @property sessionId and [position] lead to the answer that the note was written for, as long as that result exists
 */
@Entity(tableName = "skill_note", indices = [Index("skillId")])
data class NoteRow(@PrimaryKey val noteId: String, val skillId: String, val itemId: String?, val sessionId: String?, val position: Int?, val text: String, val pinned: Boolean, val updatedAt: Long)

/** A wrong answer with the run that it belongs to, if it belongs to one. */
data class WrongRow(
    val sessionId: String, val position: Int, val contentJson: String, val answerJson: String?, val activeMs: Long, val timedOut: Boolean,
    val language: String, val part: Int?, val packJson: String?,
)
data class TaggedRow(val sessionId: String, val position: Int, val skillId: String, val code: Mistake, val source: TagSource)
data class NoteCount(val skillId: String, val n: Int)

@Dao
interface ReviewDao {
    /** Wrong answers that the newest rules have not looked at. Only questions with a key have points. */
    @Query("""SELECT i.sessionId, i.position, i.contentJson, i.answerJson, i.activeMs, i.timedOut, s.language, p.position AS part, r.packJson
              FROM session s JOIN item i ON i.sessionId = s.id LEFT JOIN pack_part p ON p.sessionId = s.id LEFT JOIN pack_run r ON r.runId = p.runId
              WHERE s.startedAtWall >= :from AND s.endState IS NOT NULL AND s.screen IN ('QUESTIONS', 'DAILY', 'CHECK', 'FREE') AND i.points < i.maxPoints AND i.openedMs >= 0 AND i.examined < :version""")
    suspend fun unexamined(from: Long, version: Int): List<WrongRow>
    @Query("UPDATE item SET examined = :version WHERE sessionId = :sessionId AND position = :position") suspend fun examined(sessionId: String, position: Int, version: Int)
    @Query("DELETE FROM mistake_tag WHERE sessionId = :sessionId AND position = :position AND source IN ('RULE', 'GENERATOR')") suspend fun dropFound(sessionId: String, position: Int)
    @Upsert suspend fun saveTags(rows: List<MistakeRow>)
    @Query("DELETE FROM mistake_tag WHERE sessionId = :sessionId AND position = :position AND code = :code") suspend fun dropTag(sessionId: String, position: Int, code: Mistake)
    @Query("SELECT * FROM mistake_tag WHERE sessionId IN (:sessions)") fun tags(sessions: List<String>): Flow<List<MistakeRow>>
    @Query("SELECT * FROM mistake_tag WHERE sessionId = :sessionId AND position = :position") suspend fun tags(sessionId: String, position: Int): List<MistakeRow>
    @Query("SELECT t.sessionId, t.position, i.skillId, t.code, t.source FROM session s JOIN mistake_tag t ON t.sessionId = s.id JOIN item i ON i.sessionId = t.sessionId AND i.position = t.position WHERE s.startedAtWall >= :from") suspend fun tagsSince(from: Long): List<TaggedRow>

    @Upsert suspend fun saveNote(row: NoteRow)
    @Query("DELETE FROM skill_note WHERE noteId = :id") suspend fun dropNote(id: String)
    @Query("SELECT * FROM skill_note WHERE skillId = :skillId ORDER BY pinned DESC, updatedAt DESC") fun notes(skillId: String): Flow<List<NoteRow>>
    @Query("SELECT skillId, COUNT(*) AS n FROM skill_note GROUP BY skillId ORDER BY MAX(updatedAt) DESC") fun noted(): Flow<List<NoteCount>>
}
