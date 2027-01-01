package id.psychotez.progress

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The answers to one questionnaire. Scores are never stored: they are worked out from [answers] every time, so a corrected key changes old results as well.
 * @property answers the text form of a sheet, see id.psychotez.personality.Sheet
 * @property answers2 the second sheet, for P4 only
 * @property itemMillis how long each item was open, as JSON
 * @property finishedAt null while it is still open
 */
@Entity(tableName = "personality_attempt", indices = [Index("instrument")])
data class PersonalityRow(
    @PrimaryKey val attemptId: String, val instrument: String, val answers: String, val answers2: String?, val itemMillis: String,
    val language: String, val keyVersion: String, val startedAt: Long, val finishedAt: Long?,
)

enum class PracticeFormat { TALENTICS, SOVA }
/**
 * A run that only practises how such a questionnaire feels. It has no score.
 * @property inputMode FIVE or SIX options, RANK or RATE
 * @property limitMs null without a clock
 * @property activeMs how long the statements were on the screen
 * @property own the statements were those of the app, not those of a book
 */
@Entity(tableName = "format_practice")
data class FormatRow(@PrimaryKey val runId: String, val format: PracticeFormat, val inputMode: String, val answers: String, val limitMs: Long?, val startedAt: Long, val finishedAt: Long?, val own: Boolean, val activeMs: Long = 0)

/** These answers are more private than others: no cloud, no widget, no notification, and a backup only when the person asks for it. */
@Dao
interface PersonalityDao {
    @Upsert suspend fun save(row: PersonalityRow)
    @Query("SELECT * FROM personality_attempt ORDER BY startedAt") fun attempts(): Flow<List<PersonalityRow>>
    @Query("SELECT * FROM personality_attempt WHERE attemptId = :id") suspend fun attempt(id: String): PersonalityRow?
    @Query("SELECT * FROM personality_attempt WHERE instrument = :instrument AND finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1") suspend fun open(instrument: String): PersonalityRow?
    @Query("DELETE FROM personality_attempt WHERE attemptId = :id") suspend fun drop(id: String)
    @Query("DELETE FROM personality_attempt") suspend fun dropAll()

    @Upsert suspend fun save(row: FormatRow)
    @Query("SELECT * FROM format_practice WHERE runId = :id") suspend fun formatRun(id: String): FormatRow?
    @Query("SELECT * FROM format_practice WHERE format = :format AND finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1") suspend fun openFormat(format: PracticeFormat): FormatRow?
    @Query("DELETE FROM format_practice") suspend fun dropFormats()
}
