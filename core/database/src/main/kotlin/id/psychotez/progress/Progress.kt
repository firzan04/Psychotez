package id.psychotez.progress

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** How a session came to its end. Null in the table while it is still open. */
enum class EndState { FINISHED, INTERRUPTED }

/**
 * One part of a run, or one sheet, game or office scene.
 * @property limitMs the time limit with the extra time already in it, or null without a clock
 * @property timeFactor null means no limit at all
 * @property startedAtElapsed the time since the phone was started. It only makes sense together with [bootCount]
 */
@Entity(tableName = "session", indices = [Index("startedAtWall")])
data class SessionRow(
    @PrimaryKey val id: String,
    val screen: String, val mode: String, val language: String, val level: Int?,
    val limitMs: Long?, val timeFactor: Double?,
    val startedAtWall: Long, val startedAtElapsed: Long, val bootCount: Int,
    val endState: EndState? = null,
    val rulesVersion: Int,
)

/**
 * One question of a session with the last saved answer. Points can always be worked out again.
 * @property ref the id of a question from a book, or the name of the maker
 * @property contentJson a question that the app made is saved whole. A question from a book leaves only its id here
 * @property examined the version of the rules that looked for kinds of mistakes here, or 0
 */
@Entity(
    tableName = "item", primaryKeys = ["sessionId", "position"], indices = [Index("ref")],
    foreignKeys = [ForeignKey(entity = SessionRow::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class ItemRow(
    val sessionId: String, val position: Int,
    val ref: String, val skillId: String, val level: Int?,
    val contentJson: String, val answerJson: String? = null,
    val openedMs: Long = -1, val closedMs: Long = -1, val activeMs: Long = 0,
    val submitted: Boolean = false, val timedOut: Boolean = false, val flagged: Boolean = false,
    val points: Double? = null, val maxPoints: Double = 1.0,
    @ColumnInfo(defaultValue = "0") val examined: Int = 0,
)

/** Something that happened, for the review. Never the text of a question. */
@Entity(
    tableName = "event", indices = [Index("sessionId")],
    foreignKeys = [ForeignKey(entity = SessionRow::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class EventRow(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val sessionId: String, val position: Int, val atMs: Long, val name: String, val dataJson: String? = null)

/**
 * @property packJson the settings as they were at the start, so that an old result stays right
 * @property stateJson where the run stands, to open it again after a restart. Null once it has ended
 */
@Entity(tableName = "pack_run", indices = [Index("packId")])
data class PackRunRow(
    @PrimaryKey val runId: String,
    val packId: String, val packVersion: Int, val packJson: String, val runNo: Int, val seed: Long,
    val startedAt: Long, val endedAt: Long? = null, val endState: EndState? = null, val note: String? = null,
    val stateJson: String? = null,
    /** The part of a day's plan that this run fills, or null. */
    val slotId: String? = null,
)

@Entity(
    tableName = "pack_part", primaryKeys = ["runId", "position"], indices = [Index("sessionId", unique = true)],
    foreignKeys = [
        ForeignKey(entity = PackRunRow::class, parentColumns = ["runId"], childColumns = ["runId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SessionRow::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PackPartRow(val runId: String, val position: Int, val sessionId: String)

/** The highest number that a pack has ever used. A deleted run does not free its number. */
@Entity(tableName = "run_counter")
data class RunCounterRow(@PrimaryKey val packId: String, val last: Int)

/** A pack that the user has changed or put together. */
@Entity(tableName = "own_pack")
data class OwnPackRow(@PrimaryKey val id: String, val packJson: String, val updatedAt: Long)

data class RunCard(
    val runId: String, val packId: String, val runNo: Int, val startedAt: Long, val endState: EndState?,
    val points: Double?, @ColumnInfo(name = "max") val max: Double, val answered: Int,
)
data class SeenRow(val ref: String, val at: Long)
data class PastRun(val runId: String, val packJson: String, val runNo: Int, val startedAt: Long, val endState: EndState?, val n: Int, val points: Double?, @ColumnInfo(name = "max") val max: Double, val activeMs: Long)
data class PastSitting(val id: String, val screen: String, val startedAt: Long, val n: Int, val points: Double?, @ColumnInfo(name = "max") val max: Double, val activeMs: Long)

/** One kind of question before some moment. */
data class SkillCount(val skillId: String, @ColumnInfo(name = "good") val right: Int, val n: Int)
/** One session in short. @property n questions with a right answer. @property asked questions that were on the screen */
data class SessionCount(val id: String, val at: Long, @ColumnInfo(name = "good") val right: Int, val n: Int, val asked: Int, val activeMs: Long)

@Dao
interface ProgressDao {
    @Insert suspend fun addSession(row: SessionRow)
    @Upsert suspend fun saveItems(rows: List<ItemRow>)
    @Insert suspend fun addEvents(rows: List<EventRow>)
    @Insert suspend fun addRun(row: PackRunRow)
    @Insert suspend fun addPart(row: PackPartRow)

    @Query("SELECT last FROM run_counter WHERE packId = :packId") suspend fun lastRunNo(packId: String): Int?
    @Upsert suspend fun saveCounter(row: RunCounterRow)
    /** The number for a new run. */
    @Transaction suspend fun nextRunNo(packId: String): Int = ((lastRunNo(packId) ?: 0) + 1).also { saveCounter(RunCounterRow(packId, it)) }

    @Query("UPDATE pack_run SET stateJson = :state WHERE runId = :runId") suspend fun saveState(runId: String, state: String?)
    @Query("UPDATE pack_run SET endedAt = :at, endState = :end, stateJson = NULL WHERE runId = :runId") suspend fun endRun(runId: String, at: Long, end: EndState)
    @Query("UPDATE pack_run SET note = :note WHERE runId = :runId") suspend fun saveNote(runId: String, note: String?)
    @Query("UPDATE session SET endState = :end WHERE id = :id") suspend fun endSession(id: String, end: EndState)
    @Query("UPDATE item SET points = :points WHERE sessionId = :sessionId AND position = :position") suspend fun savePoints(sessionId: String, position: Int, points: Double?)

    @Query("SELECT * FROM pack_run WHERE runId = :runId") suspend fun run(runId: String): PackRunRow?
    @Query("SELECT * FROM pack_part WHERE runId = :runId ORDER BY position") suspend fun parts(runId: String): List<PackPartRow>
    @Query("SELECT * FROM session WHERE id = :id") suspend fun session(id: String): SessionRow?
    @Query("SELECT * FROM item WHERE sessionId = :sessionId ORDER BY position") suspend fun items(sessionId: String): List<ItemRow>
    @Query("SELECT * FROM event WHERE sessionId = :sessionId ORDER BY seq") suspend fun events(sessionId: String): List<EventRow>
    @Query("SELECT * FROM item WHERE ref IN (:refs) AND submitted = 1") suspend fun answersTo(refs: List<String>): List<ItemRow>

    /** The run that was open when the app was closed. */
    @Query("SELECT * FROM pack_run WHERE endState IS NULL ORDER BY startedAt DESC") suspend fun openRuns(): List<PackRunRow>
    @Query("SELECT * FROM pack_run WHERE endState IS NULL ORDER BY startedAt DESC LIMIT 1") fun openRun(): Flow<PackRunRow?>

    /** Everything that has been on the screen before, with the last time. */
    @Query("SELECT i.ref, MAX(s.startedAtWall) AS at FROM item i JOIN session s ON s.id = i.sessionId WHERE i.openedMs >= 0 GROUP BY i.ref") suspend fun seen(): List<SeenRow>

    @Query("""SELECT r.runId, r.packId, r.runNo, r.startedAt, r.endState, SUM(i.points) AS points, COALESCE(SUM(CASE WHEN i.points IS NULL THEN 0 ELSE i.maxPoints END), 0) AS max, COALESCE(SUM(i.submitted), 0) AS answered
              FROM pack_run r LEFT JOIN pack_part p ON p.runId = r.runId LEFT JOIN item i ON i.sessionId = p.sessionId
              WHERE r.packId = :packId AND r.endState IS NOT NULL GROUP BY r.runId ORDER BY r.runNo DESC""")
    fun runs(packId: String): Flow<List<RunCard>>
    @Query("""SELECT r.runId, r.packJson, r.runNo, r.startedAt, r.endState, COALESCE(SUM(i.submitted), 0) AS n, SUM(i.points) AS points, COALESCE(SUM(CASE WHEN i.points IS NULL THEN 0 ELSE i.maxPoints END), 0) AS max, COALESCE(SUM(i.activeMs), 0) AS activeMs
              FROM pack_run r LEFT JOIN pack_part p ON p.runId = r.runId LEFT JOIN item i ON i.sessionId = p.sessionId
              WHERE r.endState IS NOT NULL AND r.startedAt >= :from AND r.startedAt < :to GROUP BY r.runId ORDER BY r.startedAt DESC LIMIT 500""")
    suspend fun runsBetween(from: Long, to: Long): List<PastRun>
    /** Work that belongs to no pack: the daily session, Checks and single questions. */
    @Query("""SELECT s.id, s.screen, s.startedAtWall AS startedAt, COALESCE(SUM(i.submitted), 0) AS n, SUM(i.points) AS points, COALESCE(SUM(CASE WHEN i.points IS NULL THEN 0 ELSE i.maxPoints END), 0) AS max, COALESCE(SUM(i.activeMs), 0) AS activeMs
              FROM session s LEFT JOIN item i ON i.sessionId = s.id
              WHERE s.screen IN ('DAILY', 'CHECK', 'FREE') AND s.startedAtWall >= :from AND s.startedAtWall < :to GROUP BY s.id ORDER BY s.startedAtWall DESC LIMIT 500""")
    suspend fun sittings(from: Long, to: Long): List<PastSitting>
    /** How some kinds of questions went in practice before a moment. Checks are left out, because their questions are picked to be hard. */
    @Query("""SELECT i.skillId, SUM(CASE WHEN i.points > i.maxPoints - 0.001 THEN 1 ELSE 0 END) AS good, COUNT(*) AS n
              FROM session s JOIN item i ON i.sessionId = s.id
              WHERE s.startedAtWall >= :from AND s.startedAtWall < :before AND s.screen IN ('QUESTIONS', 'DAILY', 'FREE') AND i.submitted = 1 AND i.points IS NOT NULL AND i.skillId IN (:skills) GROUP BY i.skillId""")
    suspend fun skillsBefore(skills: List<String>, from: Long, before: Long): List<SkillCount>
    /** The newest sessions that had at least three questions of some kinds, with only these questions counted. */
    @Query("""SELECT COALESCE(p.runId, s.id) AS id, MIN(s.startedAtWall) AS at, SUM(CASE WHEN i.points > i.maxPoints - 0.001 THEN 1 ELSE 0 END) AS good, COUNT(*) AS n, COUNT(*) AS asked, SUM(i.activeMs) AS activeMs
              FROM session s JOIN item i ON i.sessionId = s.id LEFT JOIN pack_part p ON p.sessionId = s.id
              WHERE s.startedAtWall <= :until AND s.screen IN ('QUESTIONS', 'DAILY', 'FREE') AND i.submitted = 1 AND i.points IS NOT NULL AND i.skillId IN (:skills)
              GROUP BY COALESCE(p.runId, s.id) HAVING COUNT(*) >= 3 ORDER BY at DESC LIMIT :most""")
    suspend fun sessionsWith(skills: List<String>, until: Long, most: Int): List<SessionCount>
    /** The newest runs of one test that came to their end. */
    @Query("""SELECT r.runId AS id, r.startedAt AS at, COALESCE(SUM(CASE WHEN i.points > i.maxPoints - 0.001 THEN 1 ELSE 0 END), 0) AS good, COUNT(i.points) AS n, COALESCE(SUM(CASE WHEN i.openedMs >= 0 THEN 1 ELSE 0 END), 0) AS asked, COALESCE(SUM(i.activeMs), 0) AS activeMs
              FROM pack_run r JOIN pack_part p ON p.runId = r.runId JOIN item i ON i.sessionId = p.sessionId
              WHERE r.packId = :packId AND r.endState = 'FINISHED' AND r.startedAt <= :until GROUP BY r.runId ORDER BY r.startedAt DESC LIMIT :most""")
    suspend fun sessionsOf(packId: String, until: Long, most: Int): List<SessionCount>
    /** The newest sittings of the day's plan. One day can have several. */
    @Query("""SELECT s.id, s.startedAtWall AS at, SUM(CASE WHEN i.points > i.maxPoints - 0.001 THEN 1 ELSE 0 END) AS good, COUNT(i.points) AS n, COUNT(*) AS asked, SUM(i.activeMs) AS activeMs
              FROM session s JOIN item i ON i.sessionId = s.id WHERE s.screen = 'DAILY' AND s.startedAtWall <= :until GROUP BY s.id ORDER BY s.startedAtWall DESC LIMIT :most""")
    suspend fun dailySessions(until: Long, most: Int): List<SessionCount>
    @Query("SELECT packId AS ref, MAX(startedAt) AS at FROM pack_run GROUP BY packId") suspend fun lastRuns(): List<SeenRow>
    @Query("DELETE FROM session WHERE id IN (SELECT sessionId FROM pack_part WHERE runId = :runId)") suspend fun dropSessions(runId: String)
    @Query("DELETE FROM pack_run WHERE runId = :runId") suspend fun dropRun(runId: String)
    @Transaction suspend fun deleteRun(runId: String) { dropSessions(runId); dropRun(runId) }

    @Query("SELECT * FROM own_pack ORDER BY updatedAt DESC") fun ownPacks(): Flow<List<OwnPackRow>>
    @Query("SELECT * FROM own_pack WHERE id = :id") suspend fun ownPack(id: String): OwnPackRow?
    @Upsert suspend fun saveOwnPack(row: OwnPackRow)
    @Query("DELETE FROM own_pack WHERE id = :id") suspend fun deleteOwnPack(id: String)
    /** The tests that came with a question file. */
    @Query("DELETE FROM own_pack WHERE substr(id, 1, length(:start)) = :start") suspend fun deleteOwnPacks(start: String)
    @Transaction suspend fun replaceOwnPacks(start: String, rows: List<OwnPackRow>) { deleteOwnPacks(start); rows.forEach { saveOwnPack(it) } }
}

/** What the user has done. This is the only database that a backup may copy, so it never holds the text of a book. */
@Database(
    entities = [SessionRow::class, ItemRow::class, EventRow::class, PackRunRow::class, PackPartRow::class, RunCounterRow::class, OwnPackRow::class,
        AttemptRow::class, LadderRow::class, SkillStateRow::class, AbilityRow::class, CheckRow::class, CheckItemRow::class, CardRow::class, DayPlanRow::class, SlotRow::class, DayLogRow::class,
        RuleRow::class, TargetRow::class, RealResultRow::class, ShiftRow::class, ParamsRow::class, SnapshotRow::class, ExamPlanRow::class, ExamPartRow::class,
        PersonalityRow::class, FormatRow::class,
        InterviewRunRow::class, InterviewTakeRow::class, InterviewRatingRow::class, InterviewWordRow::class, InterviewFormatRow::class,
        MistakeRow::class, NoteRow::class, DecisionRow::class],
    version = ProgressDatabase.VERSION, exportSchema = true, autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4), AutoMigration(4, 5), AutoMigration(5, 6)],
)
abstract class ProgressDatabase : RoomDatabase() {
    abstract fun progress(): ProgressDao
    abstract fun engine(): EngineDao
    abstract fun personality(): PersonalityDao
    abstract fun interview(): InterviewDao
    abstract fun review(): ReviewDao
    abstract fun decisions(): DecisionDao
    companion object { const val FILE = "progress.db"; const val VERSION = 6 }
}
