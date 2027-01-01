package id.psychotez.progress

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.AnswerClass
import id.psychotez.engine.Band
import id.psychotez.engine.Bar
import id.psychotez.engine.DayState
import id.psychotez.engine.Kind
import id.psychotez.engine.SlotState
import id.psychotez.engine.Stage
import id.psychotez.engine.Stop
import id.psychotez.engine.Tier
import kotlinx.coroutines.flow.Flow

// Tables of the practice engine. Days are ISO dates such as 2027-01-04, moments are milliseconds since 1970.
// Facts that nobody may change: attempt, check_session, day_plan, plan_slot, training_rule, position_target, external_result, engine_params.
// Everything else can be worked out from them again.

/**
 * The log. A row is only ever added.
 * @property seq one counter for attempts, Checks and target positions, so that their order is never in doubt
 * @property sessionId and [position] lead to the saved answer in `item`
 */
@Entity(tableName = "attempt", indices = [Index("seq", unique = true), Index("dayKey"), Index("skillId"), Index("itemId"), Index("slotId"), Index("checkId")])
data class AttemptRow(
    @PrimaryKey val attemptId: String, val seq: Long,
    val itemId: String?, val skillId: String?, val cardId: String?, val slotId: String?, val checkId: String?,
    val kind: Kind, @ColumnInfo(name = "class") val cls: AnswerClass, val correct: Boolean?, val guessedFlag: Boolean, val drillRight: Int?, val drillWrong: Int?,
    val activeMillis: Long, val targetSeconds: Int, val answeredAt: Long, val dayKey: String, val credit: Int, val planFinished: Tier?,
    val predictedP: Double?, val ratingBefore: Double?, val difficultyUsed: Double?, val varianceUsed: Double?,
    val sessionId: String?, val position: Int?, val engineVersion: Int,
)
@Entity(tableName = "difficulty_ladder") data class LadderRow(@PrimaryKey val scope: String, val levelCount: Int, val offsets: String, val covariance: String)
@Entity(tableName = "skill_state")
data class SkillStateRow(
    @PrimaryKey val skillId: String, val rating: Double, val ratingVar: Double, val pLearned: Double, val stage: Stage, val evidenceCount: Int, val evidenceDays: Int, val evidenceDay: String?, val evidenceTemplates: String,
    val lastFour: String, val speedIndex: Double, val speedCount: Int, val lastPractisedDay: String?,
)
@Entity(tableName = "ability_state") data class AbilityRow(@PrimaryKey val domain: AbilityDomain, val mean: Double, val variance: Double, val lastCheckAt: Long, val lastDay: String, val lastCheckId: String)
enum class CheckKind { PLACEMENT, REGULAR }
/** @property leftAt when the person left the open Check, so that it can end after half an hour */
@Entity(tableName = "check_session", indices = [Index("startSeq", unique = true)])
data class CheckRow(
    @PrimaryKey val checkId: String, val startSeq: Long, val endSeq: Long?, val seed: Long, val domain: AbilityDomain, val kind: CheckKind, val slotId: String?, val dayKey: String,
    val startedAt: Long, val endedAt: Long?, val leftAt: Long?, val stopReason: Stop?, val itemCount: Int = 0, val mean: Double? = null, val se: Double? = null, val lowEffort: Boolean = false, val used: Boolean = false,
)
@Entity(tableName = "check_item", primaryKeys = ["checkId", "position"], foreignKeys = [ForeignKey(entity = CheckRow::class, parentColumns = ["checkId"], childColumns = ["checkId"], onDelete = ForeignKey.CASCADE)])
data class CheckItemRow(val checkId: String, val position: Int, val itemId: String, val b: Double, val variance: Double, val c: Double, val correct: Boolean, val meanAfter: Double, val seAfter: Double)
enum class CardKind { METHOD, FACT }
@Entity(tableName = "review_card", indices = [Index("dueDay")])
data class CardRow(@PrimaryKey val cardId: String, val kind: CardKind, val skillId: String, val itemId: String?, val stability: Double, val difficulty: Double, val lastReviewDay: String, val dueDay: String, val reps: Int, val lapses: Int, val missSlot: String?)
@Entity(tableName = "day_plan") data class DayPlanRow(@PrimaryKey val dayKey: String, val tier: Tier, val seed: Long, val inputSnapshot: String, val createdAt: Long, val finishedTier: Tier?)
@Entity(tableName = "plan_slot", indices = [Index("dayKey")])
data class SlotRow(
    @PrimaryKey val slotId: String, val dayKey: String, val position: Int, val kind: Kind, val ref: String, val targetP: Double, val plannedSeconds: Int, val state: SlotState, val itemId: String?,
    val extra: Boolean, val replaced: Int, val credited: Int,
)
@Entity(tableName = "day_log") data class DayLogRow(@PrimaryKey val dayKey: String, val credit: Int, val finishedTier: Tier?, val lastAnswerAt: Long, val redated: Boolean)
/** @property restDays numbers of weekdays, 1 for Monday */
@Entity(tableName = "training_rule")
data class RuleRow(@PrimaryKey val effectiveFrom: String, val defaultTier: Tier, val reviewShare: Double, val stretchShare: Double, val useBlocks: Boolean, val restDays: String, val minTier: Tier, val autoFreeze: Boolean)
@Entity(tableName = "position_target") data class TargetRow(@PrimaryKey val seq: Long, val clusterCode: String?, val weights: String, val layout: String?, val bar: Bar, val timeScored: Boolean, val examDate: String?)
@Entity(tableName = "external_result") data class RealResultRow(@PrimaryKey val resultId: String, val testName: String, val takenOn: String, val band: Band, val compositeThen: Double, val varianceThen: Double)
@Entity(tableName = "position_shift") data class ShiftRow(val shift: Double, val shiftVar: Double, @PrimaryKey val id: Int = 0)
@Entity(tableName = "engine_params") data class ParamsRow(@PrimaryKey val engineVersion: Int, val json: String)
/** What the widget on the home screen shows. [dayKey] tells it whether this is still today. */
@Entity(tableName = "snapshot")
data class SnapshotRow(val dayKey: String, val streak: Int, val freezeHalves: Int, val tier: Tier, val credit: Int, val goalSeconds: Int, val dueReviews: Int, val dayState: DayState, @PrimaryKey val id: Int = 0)

/** A test that the person will sit. It stays on this phone and in the person's own backup. */
@Entity(tableName = "exam_plan") data class ExamPlanRow(@PrimaryKey val planId: String, val title: String, val opensAt: Long, val closesAt: Long, val zone: String, val oneSitting: Boolean, val clusterCode: String?, val resultAsked: Boolean, val updatedAt: Long)
@Entity(tableName = "exam_part", primaryKeys = ["planId", "position"], foreignKeys = [ForeignKey(entity = ExamPlanRow::class, parentColumns = ["planId"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE)])
data class ExamPartRow(val planId: String, val position: Int, val packId: String, val packJson: String?, val minutes: Int)

/** Answers in practice on one day. */
data class DrillCount(val at: Long, @ColumnInfo(name = "good") val right: Int, val activeMillis: Long)
data class DayShare(val dayKey: String, val good: Int, val n: Int)
data class RatingPoint(val dayKey: String, val rating: Double)
data class PredictionRow(val predictedP: Double, val correct: Boolean)
data class DayKind(val dayKey: String, val kind: Kind, val n: Int, val good: Int, val seconds: Int)
data class SlowSkill(val skillId: String, val n: Int)

@Dao
interface EngineDao {
    // ---- the log ----
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun addAttempts(rows: List<AttemptRow>)
    @Query("SELECT EXISTS(SELECT 1 FROM attempt WHERE attemptId = :id)") suspend fun hasAttempt(id: String): Boolean
    @Query("SELECT * FROM attempt ORDER BY seq") suspend fun attempts(): List<AttemptRow>
    @Query("SELECT MAX(s) FROM (SELECT MAX(seq) AS s FROM attempt UNION ALL SELECT MAX(startSeq) FROM check_session UNION ALL SELECT MAX(endSeq) FROM check_session UNION ALL SELECT MAX(seq) FROM position_target)") suspend fun lastSeq(): Long?
    @Query("SELECT predictedP, correct FROM (SELECT seq, predictedP, correct FROM attempt WHERE class = 'SCORED' AND kind IN ('PRACTICE', 'STRETCH', 'REVIEW') AND predictedP IS NOT NULL AND correct IS NOT NULL ORDER BY seq DESC LIMIT :most) ORDER BY seq") suspend fun predictions(most: Int): List<PredictionRow>
    @Query("SELECT dayKey, kind, SUM(itemId IS NOT NULL OR kind = 'SPEED') AS n, COALESCE(SUM(correct), 0) AS good, SUM(activeMillis) / 1000 AS seconds FROM attempt WHERE dayKey >= :from AND class NOT IN ('VOID') GROUP BY dayKey, kind ORDER BY dayKey") suspend fun kindsSince(from: String): List<DayKind>
    /** Right answers that were too slow to count, by skill. */
    @Query("SELECT skillId, COUNT(*) AS n FROM attempt WHERE class = 'SCORED' AND correct = 1 AND targetSeconds > 0 AND activeMillis > :factor * targetSeconds * 1000 AND skillId IS NOT NULL AND dayKey >= :from GROUP BY skillId") suspend fun slowSince(from: String, factor: Double): List<SlowSkill>
    /** The share of right answers by day, without Checks, repeats and answers that were only guesses. */
    @Query("SELECT dayKey, COALESCE(SUM(correct), 0) AS good, COUNT(correct) AS n FROM attempt WHERE dayKey >= :from AND class = 'SCORED' AND kind IN ('PRACTICE', 'STRETCH', 'REVIEW') GROUP BY dayKey ORDER BY dayKey") suspend fun shares(from: String): List<DayShare>
    /** The newest speed drills of one kind. */
    @Query("SELECT answeredAt AS at, COALESCE(drillRight, 0) AS good, activeMillis FROM attempt WHERE skillId = :skillId AND drillRight IS NOT NULL ORDER BY seq DESC LIMIT :most") suspend fun drills(skillId: String, most: Int): List<DrillCount>
    /** The rating of a skill before the first answer of each day. */
    @Query("SELECT dayKey, ratingBefore AS rating FROM attempt a WHERE skillId = :skillId AND ratingBefore IS NOT NULL AND seq = (SELECT MIN(seq) FROM attempt b WHERE b.skillId = a.skillId AND b.dayKey = a.dayKey AND b.ratingBefore IS NOT NULL) ORDER BY seq") suspend fun ratings(skillId: String): List<RatingPoint>
    /** Wrong although the engine was nearly sure that it would be right. */
    @Query("SELECT * FROM attempt WHERE class = 'SCORED' AND correct = 0 AND predictedP >= :p AND activeMillis >= :share * targetSeconds * 1000 AND itemId IS NOT NULL ORDER BY seq DESC") suspend fun suspects(p: Double, share: Double): List<AttemptRow>

    /** Ended runs that the log does not know yet, oldest first. */
    @Query("SELECT runId FROM pack_run WHERE endState IS NOT NULL AND NOT EXISTS (SELECT 1 FROM attempt WHERE attemptId = 'run:' || runId) ORDER BY endedAt") suspend fun uncounted(): List<String>

    // ---- what is worked out from it ----
    @Upsert suspend fun saveLadders(rows: List<LadderRow>)
    @Upsert suspend fun saveSkills(rows: List<SkillStateRow>)
    @Upsert suspend fun saveAbilities(rows: List<AbilityRow>)
    @Upsert suspend fun saveCards(rows: List<CardRow>)
    @Upsert suspend fun saveDays(rows: List<DayLogRow>)
    @Upsert suspend fun saveSnapshot(row: SnapshotRow)
    @Query("SELECT * FROM difficulty_ladder ORDER BY scope") suspend fun ladders(): List<LadderRow>
    @Query("SELECT * FROM skill_state ORDER BY skillId") suspend fun skills(): List<SkillStateRow>
    @Query("SELECT * FROM ability_state ORDER BY domain") suspend fun abilities(): List<AbilityRow>
    @Query("SELECT * FROM review_card ORDER BY cardId") suspend fun cards(): List<CardRow>
    @Query("SELECT * FROM day_log ORDER BY dayKey") suspend fun days(): List<DayLogRow>
    @Query("SELECT * FROM snapshot") fun snapshot(): Flow<SnapshotRow?>
    @Query("DELETE FROM difficulty_ladder") suspend fun clearLadders()
    @Query("DELETE FROM skill_state") suspend fun clearSkills()
    @Query("DELETE FROM ability_state") suspend fun clearAbilities()
    @Query("DELETE FROM review_card") suspend fun clearCards()
    @Query("DELETE FROM day_log") suspend fun clearDays()
    @Query("DELETE FROM day_log WHERE dayKey IN (:days)") suspend fun dropDays(days: List<String>)
    @Transaction suspend fun clearDerived() { clearLadders(); clearSkills(); clearAbilities(); clearCards(); clearDays() }

    // ---- Checks ----
    @Upsert suspend fun saveCheck(row: CheckRow)
    @Upsert suspend fun saveCheckItems(rows: List<CheckItemRow>)
    @Query("SELECT * FROM check_session ORDER BY startSeq") suspend fun checks(): List<CheckRow>
    @Query("SELECT * FROM check_session WHERE checkId = :id") suspend fun check(id: String): CheckRow?
    @Query("SELECT * FROM check_session WHERE endSeq IS NOT NULL ORDER BY endSeq DESC") fun finishedChecks(): Flow<List<CheckRow>>
    @Query("SELECT * FROM check_item WHERE checkId = :id ORDER BY position") suspend fun checkItems(id: String): List<CheckItemRow>

    // ---- plans and rules ----
    @Upsert suspend fun savePlan(row: DayPlanRow)
    @Upsert suspend fun saveSlots(rows: List<SlotRow>)
    @Query("DELETE FROM plan_slot WHERE slotId IN (:ids)") suspend fun dropSlots(ids: List<String>)
    @Query("SELECT * FROM day_plan WHERE dayKey = :day") suspend fun plan(day: String): DayPlanRow?
    @Query("SELECT * FROM day_plan ORDER BY dayKey") suspend fun plans(): List<DayPlanRow>
    @Query("SELECT * FROM plan_slot WHERE dayKey = :day ORDER BY position") suspend fun slots(day: String): List<SlotRow>
    @Query("SELECT COUNT(*) FROM plan_slot WHERE dayKey = :day AND kind = 'REVIEW' AND state = 'DONE'") suspend fun reviewsDone(day: String): Int
    @Upsert suspend fun saveRule(row: RuleRow)
    @Query("SELECT * FROM training_rule ORDER BY effectiveFrom") suspend fun rules(): List<RuleRow>
    @Upsert suspend fun saveParams(row: ParamsRow)
    @Query("SELECT * FROM engine_params ORDER BY engineVersion DESC LIMIT 1") suspend fun params(): ParamsRow?

    // ---- the position ----
    @Insert suspend fun addTarget(row: TargetRow)
    @Query("SELECT * FROM position_target ORDER BY seq") suspend fun targets(): List<TargetRow>
    @Upsert suspend fun saveResult(row: RealResultRow)
    @Query("DELETE FROM external_result WHERE resultId = :id") suspend fun dropResult(id: String)
    @Query("SELECT * FROM external_result ORDER BY takenOn, resultId") suspend fun results(): List<RealResultRow>
    @Upsert suspend fun saveShift(row: ShiftRow)

    // ---- the test to come ----
    @Upsert suspend fun saveExam(row: ExamPlanRow)
    @Query("DELETE FROM exam_part WHERE planId = :id") suspend fun dropParts(id: String)
    @Insert suspend fun addParts(rows: List<ExamPartRow>)
    @Transaction suspend fun replaceExam(row: ExamPlanRow, parts: List<ExamPartRow>) { saveExam(row); dropParts(row.planId); addParts(parts) }
    @Query("DELETE FROM exam_plan WHERE planId = :id") suspend fun dropExam(id: String)
    @Query("SELECT * FROM exam_plan ORDER BY opensAt") fun exams(): Flow<List<ExamPlanRow>>
    @Query("SELECT * FROM exam_part WHERE planId = :id ORDER BY position") suspend fun parts(id: String): List<ExamPartRow>
}
