package id.psychotez.progress

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import id.psychotez.interview.TakeEnd
import kotlinx.coroutines.flow.Flow

enum class InterviewMode { VIDEO, VOICE }
/** One interview. [promptIds] is a JSON list: the questions themselves stay with the app or in the user's book. */
@Entity(tableName = "interview_run")
data class InterviewRunRow(@PrimaryKey val runId: String, val mode: InterviewMode, val formatId: String, val formatJson: String, val promptIds: String, val language: String, val startedAt: Long, val endedAt: Long?, val endState: EndState?)

/** WAITING and RUNNING: a worker will write, or writes, the transcript. FACTS: no recogniser was there, so only pauses and loudness are known. */
enum class TranscriptState { NONE, WAITING, RUNNING, FACTS, DONE, FAILED }
/**
 * One recorded answer.
 * @property place the question of the run, counted from 0
 * @property followUp which question after the answer this belongs to, counted from 1. 0 for the question itself
 * @property mediaId points into device.db. After a restore on another phone the file is missing, and text and facts remain
 * @property end null while the recording runs. Found like this at the next start, the app was killed in the middle
 */
@Entity(tableName = "interview_take", indices = [Index("runId")], foreignKeys = [ForeignKey(entity = InterviewRunRow::class, parentColumns = ["runId"], childColumns = ["runId"], onDelete = ForeignKey.CASCADE)])
data class InterviewTakeRow(
    @PrimaryKey val takeId: String, val runId: String, val promptId: String, val place: Int, val followUp: Int, val takeNo: Int, val mediaId: String?, val prepareMs: Long, val answerMs: Long, val answerLimitMs: Long, val end: TakeEnd?,
    val transcriptState: TranscriptState, val transcriptJson: String?, val factsJson: String?, val eventsJson: String, val notes: String, val createdAt: Long,
)
enum class RatingSource { SELF, LOCAL, CLOUD }
@Entity(tableName = "interview_rating", primaryKeys = ["takeId", "source"], foreignKeys = [ForeignKey(entity = InterviewTakeRow::class, parentColumns = ["takeId"], childColumns = ["takeId"], onDelete = ForeignKey.CASCADE)])
data class InterviewRatingRow(val takeId: String, val source: RatingSource, val modelId: String?, val ratingsJson: String, val notes: String, val createdAt: Long)
/** A word the recogniser should know. With [replacement], it is a mistake of the recogniser and what it should have been. */
@Entity(tableName = "interview_word")
data class InterviewWordRow(@PrimaryKey val word: String, val replacement: String?, val createdAt: Long)

/** The user's own version of a format that came with the app. There is one for each. */
@Entity(tableName = "interview_format")
data class InterviewFormatRow(@PrimaryKey val base: String, val formatJson: String)

data class PromptUse(val promptId: String, val at: Long)

@Dao
interface InterviewDao {
    @Upsert suspend fun save(row: InterviewRunRow)
    @Query("SELECT * FROM interview_run ORDER BY startedAt DESC") fun runs(): Flow<List<InterviewRunRow>>
    @Query("SELECT * FROM interview_run WHERE runId = :id") suspend fun run(id: String): InterviewRunRow?
    @Query("DELETE FROM interview_run WHERE runId = :id") suspend fun dropRun(id: String)
    @Upsert suspend fun save(row: InterviewTakeRow)
    @Query("SELECT * FROM interview_take ORDER BY createdAt") fun takes(): Flow<List<InterviewTakeRow>>
    @Query("SELECT * FROM interview_take WHERE runId = :runId ORDER BY place, followUp, takeNo") fun takesOf(runId: String): Flow<List<InterviewTakeRow>>
    @Query("SELECT * FROM interview_take WHERE takeId = :id") fun take(id: String): Flow<InterviewTakeRow?>
    @Query("SELECT * FROM interview_take WHERE promptId = :promptId ORDER BY createdAt") suspend fun takesOfPrompt(promptId: String): List<InterviewTakeRow>
    @Query("SELECT * FROM interview_take WHERE `end` IS NULL") suspend fun unfinished(): List<InterviewTakeRow>
    @Query("SELECT * FROM interview_take WHERE transcriptState IN ('WAITING', 'RUNNING') ORDER BY createdAt LIMIT 1") suspend fun nextToRead(): InterviewTakeRow?
    @Query("SELECT COUNT(*) FROM interview_take WHERE transcriptState IN ('WAITING', 'RUNNING')") fun toRead(): Flow<Int>
    @Query("DELETE FROM interview_take WHERE takeId = :id") suspend fun dropTake(id: String)
    @Query("SELECT promptId, MAX(createdAt) AS at FROM interview_take GROUP BY promptId") suspend fun lastUsed(): List<PromptUse>
    @Upsert suspend fun save(row: InterviewRatingRow)
    @Query("SELECT * FROM interview_rating WHERE takeId IN (:takes)") fun ratingsOf(takes: List<String>): Flow<List<InterviewRatingRow>>
    @Query("SELECT * FROM interview_rating WHERE takeId = :takeId") fun ratings(takeId: String): Flow<List<InterviewRatingRow>>
    @Upsert suspend fun save(row: InterviewFormatRow)
    @Query("SELECT * FROM interview_format") fun formats(): Flow<List<InterviewFormatRow>>
    @Query("DELETE FROM interview_format WHERE base = :base") suspend fun dropFormat(base: String)
    @Upsert suspend fun save(row: InterviewWordRow)
    @Query("SELECT * FROM interview_word ORDER BY createdAt") fun words(): Flow<List<InterviewWordRow>>
    @Query("DELETE FROM interview_word WHERE word = :word") suspend fun dropWord(word: String)
}
