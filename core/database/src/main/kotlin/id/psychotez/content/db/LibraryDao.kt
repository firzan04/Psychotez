package id.psychotez.content.db

import androidx.room3.*
import id.psychotez.content.model.*
import kotlinx.coroutines.flow.Flow

/** One bank on the library screen. [active] counts what practice may use, [other] statements and interview prompts. */
data class BankCard(
    val id: String,
    @ColumnInfo(name = "title_id") val titleId: String,
    @ColumnInfo(name = "title_en") val titleEn: String,
    val enabled: Boolean,
    val total: Int, val active: Int, val other: Int, val review: Int, val unkeyed: Int,
)
data class SectionCard(
    val id: String,
    @ColumnInfo(name = "title_id") val titleId: String?,
    @ColumnInfo(name = "title_en") val titleEn: String?,
    @ColumnInfo(name = "skill_id") val skillId: String?,
    val total: Int, val active: Int, val review: Int,
)
data class JobCard(
    val id: Long,
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    @ColumnInfo(name = "display_name") val name: String,
    @ColumnInfo(name = "profile_id") val profileId: String,
    val state: JobState,
    @ColumnInfo(name = "failure_code") val failureCode: String?,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    val report: String?,
)
data class BookCard(
    @ColumnInfo(name = "sha256") val sha256: String,
    @ColumnInfo(name = "display_name") val name: String,
    @ColumnInfo(name = "page_count") val pages: Int,
    val searchable: Int, val weak: Int,
)
data class ReviewCounts(val confirm: Int, @ColumnInfo(name = "no_key") val noKey: Int, val text: Int, val repeats: Int) { val all get() = confirm + noKey + text + repeats }
data class ReviewRow(
    @ColumnInfo(name = "id") val itemId: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "status_reason") val reason: String?,
    @ColumnInfo(name = "plain_text") val text: String,
)
data class QuestionHit(
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "title_id") val titleId: String,
    @ColumnInfo(name = "title_en") val titleEn: String,
    val snippet: String,
)
data class BookHit(
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    @ColumnInfo(name = "display_name") val name: String,
    val page: Int, val confidence: Float?, val snippet: String,
)
data class SourcePlace(
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    @ColumnInfo(name = "display_name") val name: String,
    @ColumnInfo(name = "printed_id") val printedId: String,
    val page: Int,
)

data class OwnQuestion(
    val id: String,
    @ColumnInfo(name = "body_json") val bodyJson: String,
    @ColumnInfo(name = "key_json") val keyJson: String?,
    @ColumnInfo(name = "blocks_json") val explanationJson: String?,
    @ColumnInfo(name = "skill_id") val skillId: String,
    @ColumnInfo(name = "level_key") val level: Int?,
    @ColumnInfo(name = "target_seconds") val seconds: Int,
    @ColumnInfo(name = "source_lang") val lang: Lang,
)

data class SectionStock(val ref: String, val n: Int)

/** What the library, the search and the review screen show and change. */
data class PatternCount(val code: String, val n: Int)

/** [twice] of [total] can be read in both languages. */
data class LanguageCount(val total: Int, val twice: Int)

@Dao
interface LibraryDao {
    @Query("""SELECT b.id, b.title_id, b.title_en, b.enabled, COUNT(*) AS total,
                     SUM(i.status = 'ACTIVE' AND i.usage = 'PRACTICE') AS active, SUM(i.status = 'ACTIVE' AND i.usage <> 'PRACTICE') AS other,
                     SUM(i.status = 'NEEDS_REVIEW') AS review, SUM(i.status = 'UNKEYED') AS unkeyed
              FROM bank b JOIN item i ON i.bank_id = b.id WHERE i.status <> 'RETIRED' GROUP BY b.id ORDER BY b.rowid""")
    fun banks(): Flow<List<BankCard>>

    @Query("SELECT * FROM bank WHERE id = :bankId")
    fun bank(bankId: String): Flow<BankEntity?>

    @Query("SELECT * FROM bank WHERE id = :bankId")
    suspend fun bankRow(bankId: String): BankEntity?

    @Query("SELECT COUNT(*) FROM item WHERE bank_id = :bankId AND status <> 'RETIRED'")
    suspend fun liveItems(bankId: String): Int

    /** The codes that a book prints beside its patterns, for one kind of question. */
    @Query("""SELECT substr(t.tag, 9) AS code, COUNT(*) AS n FROM item_tag t JOIN item i ON i.id = t.item_id WHERE i.skill_id = :skillId AND i.status <> 'RETIRED' AND t.tag LIKE 'pattern:%' GROUP BY t.tag ORDER BY t.tag""")
    suspend fun patterns(skillId: String): List<PatternCount>

    /** What a section can offer for practice, without puzzles that nobody can solve fairly. */
    @Query("""SELECT id FROM item WHERE bank_id = :bankId AND (:sectionId IS NULL OR section_id = :sectionId) AND usage = 'PRACTICE' AND status = 'ACTIVE'
              AND id NOT IN (SELECT item_id FROM item_tag WHERE tag = 'look_alike') ORDER BY section_id, ordinal""")
    suspend fun ready(bankId: String, sectionId: String?): List<String>

    /** Questionnaires and lists of statements, by section, with how many of their items can be shown. */
    @Query("""SELECT i.section_id AS ref, COUNT(*) AS n FROM item i JOIN bank b ON b.id = i.bank_id WHERE i.usage = 'INSTRUMENT' AND i.status = 'ACTIVE' AND b.enabled = 1 GROUP BY i.section_id""")
    fun instruments(): Flow<List<SectionStock>>
    @Query("SELECT id FROM item WHERE section_id = :sectionId AND usage = 'INSTRUMENT' AND status = 'ACTIVE' ORDER BY ordinal")
    suspend fun instrument(sectionId: String): List<String>
    /** Interview questions from books, in the order of the book. */
    @Query("SELECT i.id FROM item i JOIN bank b ON b.id = i.bank_id WHERE i.usage = 'INTERVIEW' AND i.status = 'ACTIVE' AND b.enabled = 1 ORDER BY i.section_id, i.ordinal")
    fun interview(): Flow<List<String>>
    /** Whether a book whose file is called something like this can be searched. */
    @Query("SELECT EXISTS(SELECT 1 FROM source_file s WHERE s.display_name LIKE :name AND EXISTS (SELECT 1 FROM reference_page p WHERE p.source_sha256 = s.sha256))")
    suspend fun hasBook(name: String): Boolean

    @Query("UPDATE bank SET enabled = :enabled WHERE id = :bankId")
    suspend fun setEnabled(bankId: String, enabled: Boolean)

    /** Of the questions with words in them: how many can be read in both languages? */
    @Query("""SELECT COUNT(*) AS total, COALESCE(SUM(n > 1), 0) AS twice FROM (SELECT COUNT(DISTINCT b.lang) AS n, MIN(b.lang) AS one FROM item i JOIN item_body b ON b.item_id = i.id
              WHERE i.bank_id = :bankId AND i.status = 'ACTIVE' AND i.usage = 'PRACTICE' GROUP BY i.id) WHERE n > 1 OR one <> 'ZXX'""")
    fun languages(bankId: String): Flow<LanguageCount>

    @Query("""SELECT s.id, s.title_id, s.title_en, s.skill_id, COUNT(*) AS total, SUM(i.status = 'ACTIVE' AND i.usage = 'PRACTICE') AS active,
                     SUM(i.status IN ('NEEDS_REVIEW', 'UNKEYED')) AS review
              FROM bank_section s JOIN item i ON i.section_id = s.id WHERE s.bank_id = :bankId AND i.status <> 'RETIRED' GROUP BY s.id ORDER BY s.ordinal""")
    fun sections(bankId: String): Flow<List<SectionCard>>

    @Query("""SELECT j.id, j.source_sha256, f.display_name, j.profile_id, j.state, j.failure_code, j.finished_at, j.report
              FROM import_job j JOIN source_file f ON f.sha256 = j.source_sha256 WHERE j.state <> 'RUNNING' OR f.stored_path IS NOT NULL ORDER BY j.id DESC""")
    fun jobs(): Flow<List<JobCard>>

    @Query("""SELECT j.id, j.source_sha256, f.display_name, j.profile_id, j.state, j.failure_code, j.finished_at, j.report
              FROM import_job j JOIN source_file f ON f.sha256 = j.source_sha256
              WHERE j.state = 'DONE' AND EXISTS (SELECT 1 FROM item_source_ref r JOIN item i ON i.id = r.item_id WHERE r.source_sha256 = j.source_sha256 AND i.bank_id = :bankId) ORDER BY j.id""")
    fun jobsOf(bankId: String): Flow<List<JobCard>>

    @Query("SELECT * FROM import_issue WHERE job_id = :jobId AND resolved_at IS NULL ORDER BY severity DESC, code, page, id LIMIT :limit")
    suspend fun issues(jobId: Long, limit: Int): List<ImportIssueEntity>

    @Query("""SELECT f.sha256, f.display_name, f.page_count, COUNT(*) AS searchable, COALESCE(SUM(p.confidence < 0.8), 0) AS weak
              FROM source_file f JOIN reference_page p ON p.source_sha256 = f.sha256 GROUP BY f.sha256 ORDER BY f.display_name""")
    fun books(): Flow<List<BookCard>>

    // ---- review ----
    @Query("""SELECT COALESCE(SUM(status = 'NEEDS_REVIEW' AND status_reason = 'CONFIRM_KEY'), 0) AS confirm, COALESCE(SUM(status = 'UNKEYED'), 0) AS no_key,
                     COALESCE(SUM(status = 'NEEDS_REVIEW' AND status_reason IS NOT 'CONFIRM_KEY'), 0) AS text,
                     (SELECT COUNT(*) FROM duplicate_pair p JOIN item a ON a.id = p.item_a JOIN item b ON b.id = p.item_b
                      WHERE p.decision = 'PENDING' AND a.status <> 'RETIRED' AND b.status <> 'RETIRED'
                        AND a.bank_id IN (SELECT id FROM bank WHERE enabled = 1) AND b.bank_id IN (SELECT id FROM bank WHERE enabled = 1)) AS repeats
              FROM item WHERE bank_id IN (SELECT id FROM bank WHERE enabled = 1)""")
    fun reviewCounts(): Flow<ReviewCounts>

    @Query("""SELECT i.id, i.bank_id, i.status_reason, b.plain_text FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE'
              WHERE i.status = 'NEEDS_REVIEW' AND i.status_reason = 'CONFIRM_KEY' AND i.bank_id IN (SELECT id FROM bank WHERE enabled = 1) ORDER BY i.section_id, i.ordinal""")
    suspend fun toConfirm(): List<ReviewRow>

    @Query("""SELECT i.id, i.bank_id, i.status_reason, b.plain_text FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE'
              WHERE i.status = 'UNKEYED' AND i.bank_id IN (SELECT id FROM bank WHERE enabled = 1) ORDER BY i.section_id, i.ordinal""")
    suspend fun withoutKey(): List<ReviewRow>

    @Query("""SELECT i.id, i.bank_id, i.status_reason, b.plain_text FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE'
              WHERE i.status = 'NEEDS_REVIEW' AND i.status_reason IS NOT 'CONFIRM_KEY' AND i.bank_id IN (SELECT id FROM bank WHERE enabled = 1) ORDER BY i.section_id, i.ordinal""")
    suspend fun toCheck(): List<ReviewRow>

    @Query("""SELECT p.* FROM duplicate_pair p JOIN item a ON a.id = p.item_a JOIN item b ON b.id = p.item_b
              WHERE p.decision = 'PENDING' AND a.status <> 'RETIRED' AND b.status <> 'RETIRED'
                AND a.bank_id IN (SELECT id FROM bank WHERE enabled = 1) AND b.bank_id IN (SELECT id FROM bank WHERE enabled = 1) ORDER BY p.score DESC, p.item_a""")
    suspend fun repeats(): List<DuplicatePairEntity>

    @Query("SELECT * FROM duplicate_pair WHERE item_a = :a AND item_b = :b") suspend fun pairOf(a: String, b: String): DuplicatePairEntity?

    @Query("UPDATE duplicate_pair SET decision = :decision WHERE item_a = :a AND item_b = :b")
    suspend fun decide(a: String, b: String, decision: PairDecision)

    @Query("SELECT * FROM answer_key WHERE origin = 'USER'") suspend fun userKeys(): List<AnswerKeyEntity>
    @Query("SELECT * FROM item WHERE status = 'RETIRED' AND status_reason = :reason") suspend fun retiredFor(reason: String): List<ItemEntity>
    @Query("SELECT * FROM duplicate_pair WHERE decision = :decision") suspend fun decidedPairs(decision: PairDecision): List<DuplicatePairEntity>

    @Query("DELETE FROM answer_key WHERE item_id = :itemId AND origin = 'USER'")
    suspend fun dropUserKey(itemId: String)

    @Query("SELECT * FROM import_issue WHERE item_id = :itemId AND resolved_at IS NULL")
    suspend fun openIssues(itemId: String): List<ImportIssueEntity>
    @Query("UPDATE import_issue SET resolved_at = :time WHERE id IN (:ids)")
    suspend fun setResolved(ids: List<Long>, time: Long?)

    @Query("""SELECT r.source_sha256, f.display_name, r.printed_id, r.page FROM item_source_ref r JOIN source_file f ON f.sha256 = r.source_sha256
              WHERE r.item_id = :itemId ORDER BY f.added_at, r.page""")
    suspend fun places(itemId: String): List<SourcePlace>

    @Query("SELECT * FROM item_source_ref WHERE item_id = :itemId")
    suspend fun refsOf(itemId: String): List<ItemSourceRefEntity>
    @Query("SELECT * FROM asset WHERE sha256 = :sha256")
    suspend fun asset(sha256: String): AssetEntity?

    // ---- search ----
    @Query("""SELECT b.item_id, i.bank_id, k.title_id, k.title_en, snippet(item_fts, 0, '[', ']', '…', 14) AS snippet
              FROM item_fts JOIN item_body b ON b.row_id = item_fts.rowid JOIN item i ON i.id = b.item_id JOIN bank k ON k.id = i.bank_id
              WHERE item_fts MATCH :match AND i.status <> 'RETIRED' ORDER BY rank LIMIT :limit""")
    suspend fun searchQuestions(match: String, limit: Int): List<QuestionHit>

    @Query("""SELECT p.source_sha256, f.display_name, p.page, p.confidence, snippet(reference_fts, 0, '[', ']', '…', 18) AS snippet
              FROM reference_fts JOIN reference_page p ON p.row_id = reference_fts.rowid JOIN source_file f ON f.sha256 = p.source_sha256
              WHERE reference_fts MATCH :match ORDER BY rank LIMIT :limit""")
    suspend fun searchBooks(match: String, limit: Int): List<BookHit>

    @Query("SELECT * FROM reference_page WHERE source_sha256 = :sha AND page = :page")
    suspend fun bookPage(sha: String, page: Int): ReferencePageEntity?

    @Query("""SELECT i.id, b.body_json, k.key_json, e.blocks_json, i.skill_id, i.level_key, i.target_seconds, i.source_lang
              FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE' LEFT JOIN answer_key k ON k.item_id = i.id AND k.origin = i.active_key_origin
              LEFT JOIN explanation e ON e.item_id = i.id AND e.origin = 'SOURCE' WHERE i.bank_id = :bankId AND i.status <> 'RETIRED' ORDER BY i.skill_id, i.ordinal, i.id""")
    suspend fun ownQuestions(bankId: String): List<OwnQuestion>

    // ---- files ----
    @Query("SELECT sha256 FROM source_file WHERE sha256 LIKE :prefix || '%'")
    suspend fun sourcesStarting(prefix: String): List<String>
    @Query("SELECT * FROM source_file")
    suspend fun sources(): List<SourceFileEntity>
    /** Files that no import, no question and no book needs any more. */
    @Query("""DELETE FROM source_file WHERE NOT EXISTS (SELECT 1 FROM import_job j WHERE j.source_sha256 = source_file.sha256)
              AND NOT EXISTS (SELECT 1 FROM reference_page p WHERE p.source_sha256 = source_file.sha256)
              AND NOT EXISTS (SELECT 1 FROM item_source_ref r JOIN item i ON i.id = r.item_id WHERE r.source_sha256 = source_file.sha256 AND i.status <> 'RETIRED')""")
    suspend fun dropUnusedSources()
}
