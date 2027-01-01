package id.psychotez.content.db

import androidx.room3.*
import id.psychotez.content.model.*
import kotlinx.coroutines.flow.Flow

/** What the practice engine reads. Names match the adaptive practice specification. */
data class PoolItem(
    @ColumnInfo(name = "id") val itemId: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "skill_id") val skillId: String,
    val domain: Domain,
    @ColumnInfo(name = "level_key") val levelKey: Int?,
    @ColumnInfo(name = "level_conflict") val levelConflict: Boolean,
    @ColumnInfo(name = "step_count") val stepCount: Int?,
    @ColumnInfo(name = "option_count") val optionCount: Int,
    @ColumnInfo(name = "target_seconds") val targetSeconds: Int,
    @ColumnInfo(name = "review_mode") val reviewMode: ReviewMode,
    @ColumnInfo(name = "clone_group_id") val cloneGroupId: String?,
    @ColumnInfo(name = "stimulus_id") val stimulusId: String?,
    @ColumnInfo(name = "stimulus_ordinal") val stimulusOrdinal: Int?,
)
/** Every question for practice, also those that left it, because the log still speaks of them. */
data class EngineRow(
    val id: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "skill_id") val skillId: String,
    @ColumnInfo(name = "level_key") val level: Int?,
    @ColumnInfo(name = "level_conflict") val levelConflict: Boolean,
    @ColumnInfo(name = "step_count") val stepCount: Int?,
    @ColumnInfo(name = "option_count") val options: Int,
    @ColumnInfo(name = "target_seconds") val seconds: Int,
    @ColumnInfo(name = "review_mode") val reviewMode: ReviewMode,
    @ColumnInfo(name = "clone_group_id") val cloneGroupId: String?,
    @ColumnInfo(name = "stimulus_id") val stimulusId: String?,
    @ColumnInfo(name = "stimulus_ordinal") val stimulusOrdinal: Int?,
    val explained: Boolean, val active: Boolean,
    @ColumnInfo(name = "bad_key") val badKey: Boolean,
    @ColumnInfo(name = "own_key") val ownKey: Boolean,
)
/** What a pack looks at when it chooses its questions. */
data class PackItem(
    val id: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "section_id") val sectionId: String,
    @ColumnInfo(name = "skill_id") val skillId: String,
    val type: ItemType,
    @ColumnInfo(name = "level_key") val level: Int?,
    @ColumnInfo(name = "level_conflict") val levelConflict: Boolean,
    @ColumnInfo(name = "option_count") val options: Int,
    @ColumnInfo(name = "stimulus_id") val stimulusId: String?,
    val shuffle: Boolean,
)
data class SkillCount(@ColumnInfo(name = "skill_id") val skillId: String, val n: Int, val templates: Int)
/** A kind of question with what the books have of it. @property seconds the usual time for one */
data class SkillStock(val id: String, @ColumnInfo(name = "title_id") val titleId: String, @ColumnInfo(name = "title_en") val titleEn: String, val n: Int, val seconds: Double)
data class StatusCount(@ColumnInfo(name = "bank_id") val bankId: String, val status: ItemStatus, val n: Int)
data class SearchHit(@ColumnInfo(name = "item_id") val itemId: String, val lang: Lang, val snippet: String)
data class SourceRefRow(@ColumnInfo(name = "item_id") val itemId: String, @ColumnInfo(name = "printed_id") val printedId: String, val page: Int, @ColumnInfo(name = "printed_level") val printedLevel: Int?)
data class ComparableText(@ColumnInfo(name = "item_id") val itemId: String, @ColumnInfo(name = "bank_id") val bankId: String, @ColumnInfo(name = "plain_text") val text: String)
data class PageHit(@ColumnInfo(name = "source_sha256") val sourceSha256: String, val page: Int, val snippet: String)

@Dao
interface ItemDao {
    @Query("""SELECT id, bank_id, skill_id, domain, level_key, level_conflict, step_count, option_count, target_seconds, review_mode,
                     clone_group_id, stimulus_id, stimulus_ordinal
              FROM item WHERE skill_id = :skillId AND usage = 'PRACTICE' AND status = 'ACTIVE'
                AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'look_alike' AND t.item_id = item.id)
                AND bank_id IN (SELECT id FROM bank WHERE enabled = 1) ORDER BY id""")
    suspend fun pool(skillId: String): List<PoolItem>

    /** own_key: the person chose the right answer, so earlier answers may have to be looked at again. */
    @Query("""SELECT i.id, i.bank_id, i.skill_id, i.level_key, i.level_conflict, i.step_count, i.option_count, i.target_seconds, i.review_mode, i.clone_group_id, i.stimulus_id, i.stimulus_ordinal,
                     EXISTS(SELECT 1 FROM explanation e WHERE e.item_id = i.id) AS explained,
                     (i.status = 'ACTIVE' AND b.enabled = 1 AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'look_alike' AND t.item_id = i.id)) AS active,
                     (i.status <> 'ACTIVE' AND i.status_reason IS NOT NULL AND i.status_reason IN ('NOT_A_QUESTION', 'REPORTED')) AS bad_key, COALESCE(i.active_key_origin = 'USER', 0) AS own_key
              FROM item i JOIN bank b ON b.id = i.bank_id WHERE i.usage = 'PRACTICE'""")
    suspend fun forEngine(): List<EngineRow>
    /** Changes whenever a question comes, goes or gets another status. */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), 0) || ':' || COALESCE(SUM(status = 'ACTIVE'), 0) || ':' || (SELECT COALESCE(GROUP_CONCAT(id), '') FROM bank WHERE enabled = 1) FROM item")
    fun libraryMark(): Flow<String>
    @Query("""SELECT (b.shuffle_options AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'fixed-order' AND t.item_id = i.id)) FROM item i JOIN bank b ON b.id = i.bank_id WHERE i.id = :itemId""")
    suspend fun mayShuffle(itemId: String): Boolean?

    /** Everything that a pack may use, in the order of the books. */
    @Query("""SELECT i.id, i.bank_id, i.section_id, i.skill_id, i.type, i.level_key, i.level_conflict, i.option_count, i.stimulus_id,
                     (b.shuffle_options AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'fixed-order' AND t.item_id = i.id)) AS shuffle
              FROM item i JOIN bank b ON b.id = i.bank_id JOIN bank_section s ON s.id = i.section_id
              WHERE i.usage = :usage AND i.status = 'ACTIVE' AND b.enabled = 1
                AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'look_alike' AND t.item_id = i.id)
              ORDER BY i.bank_id, s.ordinal, i.ordinal, i.id""")
    suspend fun forPacks(usage: Usage): List<PackItem>

    @Query("""SELECT skill_id, COUNT(*) AS n, COUNT(DISTINCT COALESCE(clone_group_id, id)) AS templates
              FROM item WHERE usage = 'PRACTICE' AND status = 'ACTIVE'
                AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'look_alike' AND t.item_id = item.id)
                AND bank_id IN (SELECT id FROM bank WHERE enabled = 1) GROUP BY skill_id""")
    fun activeCounts(): Flow<List<SkillCount>>

    @Query("""SELECT k.id, k.title_id, k.title_en, COUNT(*) AS n, AVG(i.target_seconds) AS seconds FROM item i JOIN skill k ON k.id = i.skill_id JOIN bank b ON b.id = i.bank_id
              WHERE i.usage = 'PRACTICE' AND i.status = 'ACTIVE' AND b.enabled = 1 AND NOT EXISTS (SELECT 1 FROM item_tag t WHERE t.tag = 'look_alike' AND t.item_id = i.id)
              GROUP BY k.id HAVING COUNT(*) >= :least ORDER BY k.domain, k.id""")
    suspend fun stock(least: Int): List<SkillStock>

    @Query("SELECT * FROM item WHERE id = :itemId")
    suspend fun item(itemId: String): ItemEntity?

    @Query("""SELECT * FROM item_body WHERE item_id = :itemId
              ORDER BY CASE lang WHEN :lang THEN 0 WHEN 'ZXX' THEN 1 ELSE 2 END LIMIT 1""")
    suspend fun body(itemId: String, lang: Lang): ItemBodyEntity?

    @Query("""SELECT k.* FROM answer_key k JOIN item i ON i.id = k.item_id AND i.active_key_origin = k.origin
              WHERE k.item_id = :itemId""")
    suspend fun activeKey(itemId: String): AnswerKeyEntity?

    @Query("SELECT * FROM answer_key WHERE item_id = :itemId")
    suspend fun allKeys(itemId: String): List<AnswerKeyEntity>

    @Query("""SELECT * FROM explanation WHERE item_id = :itemId
              ORDER BY CASE lang WHEN :lang THEN 0 ELSE 1 END, CASE origin WHEN 'USER' THEN 0 WHEN 'SOURCE' THEN 1 ELSE 2 END LIMIT 1""")
    suspend fun explanation(itemId: String, lang: Lang): ExplanationEntity?

    @Query("""SELECT * FROM stimulus_body WHERE stimulus_id = :stimulusId
              ORDER BY CASE lang WHEN :lang THEN 0 WHEN 'ZXX' THEN 1 ELSE 2 END LIMIT 1""")
    suspend fun stimulus(stimulusId: String, lang: Lang): StimulusBodyEntity?

    @Query("SELECT * FROM bank_section WHERE id = :sectionId")
    suspend fun section(sectionId: String): BankSectionEntity?

    @Query("SELECT id FROM item WHERE stimulus_id = :stimulusId AND status = 'ACTIVE' ORDER BY stimulus_ordinal")
    suspend fun stimulusItems(stimulusId: String): List<String>

    @Query("SELECT a.* FROM asset a JOIN item_asset x ON x.asset_sha256 = a.sha256 WHERE x.item_id = :itemId")
    suspend fun assets(itemId: String): List<AssetEntity>

    @Query("""SELECT b.item_id, b.lang, snippet(item_fts, 0, '[', ']', '…', 12) AS snippet
              FROM item_fts JOIN item_body b ON b.row_id = item_fts.rowid JOIN item i ON i.id = b.item_id
              WHERE item_fts MATCH :match AND i.status <> 'RETIRED' ORDER BY rank LIMIT :limit""")
    suspend fun search(match: String, limit: Int): List<SearchHit>

    @Query("SELECT * FROM item WHERE status IN ('NEEDS_REVIEW', 'UNKEYED') AND bank_id = :bankId ORDER BY section_id, ordinal LIMIT :limit OFFSET :offset")
    suspend fun reviewQueue(bankId: String, limit: Int, offset: Int): List<ItemEntity>

    @Query("SELECT bank_id, status, COUNT(*) AS n FROM item GROUP BY bank_id, status")
    fun statusCounts(): Flow<List<StatusCount>>

    @Query("UPDATE item SET status = :status, status_reason = :reason, active_key_origin = :keyOrigin, updated_at = :now WHERE id = :itemId")
    suspend fun setStatus(itemId: String, status: ItemStatus, reason: String?, keyOrigin: KeyOrigin?, now: Long)

    /** Pass the stored row_id for a body that exists: Room 3.1 throws on a clash with the (item_id, lang) index. */
    @Upsert suspend fun upsertBodies(rows: List<ItemBodyEntity>)
    @Upsert suspend fun upsertKeys(rows: List<AnswerKeyEntity>)
    @Upsert suspend fun upsertExplanations(rows: List<ExplanationEntity>)

    /** User enters or confirms a key: it always wins and makes the question usable. */
    @Transaction
    suspend fun confirmKey(key: AnswerKeyEntity) {
        require(key.origin == KeyOrigin.USER)
        upsertKeys(listOf(key))
        setStatus(key.itemId, ItemStatus.ACTIVE, null, KeyOrigin.USER, key.updatedAt)
    }
}

/** A question of one language, with what it needs to be read in the other one. */
data class TextRow(
    val id: String, @ColumnInfo(name = "skill_id") val skillId: String, @ColumnInfo(name = "translation_policy") val policy: TranslationPolicy, @ColumnInfo(name = "stimulus_id") val stimulusId: String?,
    val lang: Lang, @ColumnInfo(name = "body_json") val bodyJson: String,
)

@Dao
interface ImportDao {
    // ---- the other language ----
    @Query("""SELECT i.id, i.skill_id, i.translation_policy, i.stimulus_id, b.lang, b.body_json FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE'
              WHERE i.bank_id = :bankId AND i.status <> 'RETIRED' AND i.id > :after ORDER BY i.id LIMIT :limit""")
    suspend fun textRows(bankId: String, after: String, limit: Int): List<TextRow>
    @Query("SELECT * FROM item_body WHERE item_id IN (:ids) AND origin <> 'SOURCE'") suspend fun otherBodies(ids: List<String>): List<ItemBodyEntity>
    @Query("SELECT * FROM explanation WHERE item_id IN (:ids)") suspend fun explanationsOf(ids: List<String>): List<ExplanationEntity>
    @Query("SELECT * FROM stimulus_body WHERE stimulus_id IN (SELECT id FROM stimulus WHERE bank_id = :bankId)") suspend fun stimulusBodies(bankId: String): List<StimulusBodyEntity>
    @Query("DELETE FROM item_body WHERE item_id IN (:ids) AND origin = 'MACHINE'") suspend fun dropMachineBodies(ids: List<String>)
    @Query("DELETE FROM explanation WHERE item_id IN (:ids) AND origin = 'MACHINE'") suspend fun dropMachineExplanations(ids: List<String>)
    @Query("DELETE FROM stimulus_body WHERE stimulus_id IN (:ids) AND origin = 'MACHINE'") suspend fun dropMachineStimuli(ids: List<String>)
    @Query("SELECT id FROM bank") suspend fun bankIds(): List<String>
    @Query("SELECT * FROM bank_section WHERE bank_id = :bankId") suspend fun sectionsOf(bankId: String): List<BankSectionEntity>
    @Query("UPDATE source_file SET display_name = :name WHERE sha256 = :sha AND display_name <> :name") suspend fun renameSource(sha: String, name: String)

    @Upsert suspend fun putSkills(rows: List<SkillEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addBank(row: BankEntity): Long
    @Query("UPDATE bank SET source_sha256 = :sha WHERE id = :bankId")
    suspend fun setBankSource(bankId: String, sha: String)
    @Upsert suspend fun putSections(rows: List<BankSectionEntity>)
    @Query("UPDATE bank_section SET hint_id = :hint, instruction_id = :instructionId, instruction_en = :instructionEn WHERE id = :sectionId")
    suspend fun setSectionTexts(sectionId: String, hint: String?, instructionId: String?, instructionEn: String?)
    @Upsert suspend fun putStimuli(rows: List<StimulusEntity>)
    @Upsert suspend fun putStimulusBodies(rows: List<StimulusBodyEntity>)

    @Query("SELECT * FROM source_file WHERE sha256 = :sha")
    suspend fun source(sha: String): SourceFileEntity?

    @Query("SELECT * FROM import_job WHERE source_sha256 = :sha ORDER BY id DESC LIMIT 1")
    suspend fun lastJob(sha: String): ImportJobEntity?

    @Query("SELECT * FROM import_job WHERE source_sha256 = :sha AND state = 'DONE' ORDER BY id DESC LIMIT 1")
    suspend fun lastDone(sha: String): ImportJobEntity?

    @Query("UPDATE import_job SET state = :state, failure_code = NULL, finished_at = NULL WHERE id = :jobId")
    suspend fun setJobState(jobId: Long, state: JobState)
    @Query("UPDATE import_job SET profile_id = :profileId, profile_version = :version, corrections = :corrections WHERE id = :jobId")
    suspend fun describeJob(jobId: Long, profileId: String, version: Int, corrections: String?)
    @Query("UPDATE import_job SET report = :report WHERE id = :jobId")
    suspend fun setReport(jobId: Long, report: String)
    @Query("DELETE FROM import_job WHERE id = :jobId")
    suspend fun dropJob(jobId: Long)
    /** Only the newest import of a file is worth a report. */
    @Query("DELETE FROM import_job WHERE source_sha256 = :sha AND id <> :keep")
    suspend fun dropOtherJobs(sha: String, keep: Long)
    @Query("UPDATE source_file SET page_count = :pages WHERE sha256 = :sha")
    suspend fun setPageCount(sha: String, pages: Int)
    @Query("UPDATE source_file SET profile_id = :profileId WHERE sha256 = :sha")
    suspend fun setSourceProfile(sha: String, profileId: String)

    @Query("SELECT * FROM import_job WHERE id = :jobId")
    suspend fun job(jobId: Long): ImportJobEntity?

    @Query("UPDATE import_page SET attempts = attempts + 1 WHERE job_id = :jobId AND page = :page")
    suspend fun startPage(jobId: Long, page: Int)

    @Query("UPDATE import_page SET state = :state, method = :method, confidence = :confidence WHERE job_id = :jobId AND page = :page")
    suspend fun closePage(jobId: Long, page: Int, state: PageState, method: PageMethod, confidence: Float?)

    @Query("SELECT * FROM import_page WHERE job_id = :jobId ORDER BY page")
    suspend fun allPages(jobId: Long): List<ImportPageEntity>

    @Query("SELECT item_id, printed_id, page, printed_level FROM item_source_ref WHERE source_sha256 = :sha")
    suspend fun refs(sha: String): List<SourceRefRow>

    @Query("SELECT * FROM item WHERE id = :itemId")
    suspend fun item(itemId: String): ItemEntity?

    @Query("SELECT * FROM item_body WHERE item_id = :itemId AND origin = 'SOURCE'")
    suspend fun sourceBody(itemId: String): ItemBodyEntity?

    @Query("SELECT * FROM answer_key WHERE item_id = :itemId")
    suspend fun keys(itemId: String): List<AnswerKeyEntity>

    @Query("SELECT * FROM explanation WHERE item_id = :itemId AND origin = 'SOURCE'")
    suspend fun sourceExplanation(itemId: String): ExplanationEntity?

    @Query("DELETE FROM answer_key WHERE item_id = :itemId AND origin <> 'USER'")
    suspend fun dropKeys(itemId: String)
    @Query("DELETE FROM explanation WHERE item_id = :itemId AND origin = 'SOURCE'")
    suspend fun dropExplanation(itemId: String)
    @Query("DELETE FROM item_body WHERE item_id = :itemId AND origin = 'SOURCE'")
    suspend fun dropBody(itemId: String)
    @Query("DELETE FROM item_asset WHERE item_id = :itemId")
    suspend fun dropItemAssets(itemId: String)
    @Query("DELETE FROM item_tag WHERE item_id = :itemId")
    suspend fun dropTags(itemId: String)
    @Query("UPDATE item_source_ref SET item_id = :to WHERE item_id = :from")
    suspend fun moveRefs(from: String, to: String)
    @Query("DELETE FROM import_issue WHERE job_id = :jobId")
    suspend fun dropIssues(jobId: Long)
    @Query("DELETE FROM import_candidate WHERE job_id = :jobId")
    suspend fun dropCandidates(jobId: Long)
    @Query("UPDATE import_issue SET resolved_at = :now WHERE item_id = :itemId AND resolved_at IS NULL")
    suspend fun resolveIssues(itemId: String, now: Long)

    @Query("""SELECT i.id AS item_id, i.bank_id, b.plain_text FROM item i JOIN item_body b ON b.item_id = i.id AND b.origin = 'SOURCE'
              WHERE i.skill_id = :skillId AND i.figure_hash IS NULL AND i.status <> 'RETIRED'""")
    suspend fun comparable(skillId: String): List<ComparableText>
    @Query("SELECT DISTINCT skill_id FROM item WHERE bank_id = :bankId")
    suspend fun skillsOf(bankId: String): List<String>

    // Removing a bank keeps the bare rows, because old answers refer to them.
    @Query("DELETE FROM item_body WHERE item_id IN (SELECT id FROM item WHERE bank_id = :bankId)") suspend fun dropBodiesOf(bankId: String)
    @Query("DELETE FROM answer_key WHERE item_id IN (SELECT id FROM item WHERE bank_id = :bankId)") suspend fun dropKeysOf(bankId: String)
    @Query("DELETE FROM explanation WHERE item_id IN (SELECT id FROM item WHERE bank_id = :bankId)") suspend fun dropExplanationsOf(bankId: String)
    @Query("DELETE FROM item_asset WHERE item_id IN (SELECT id FROM item WHERE bank_id = :bankId)") suspend fun dropItemAssetsOf(bankId: String)
    @Query("DELETE FROM duplicate_pair WHERE item_a IN (SELECT id FROM item WHERE bank_id = :bankId) OR item_b IN (SELECT id FROM item WHERE bank_id = :bankId)") suspend fun dropPairsOf(bankId: String)
    @Query("DELETE FROM stimulus_body WHERE stimulus_id IN (SELECT id FROM stimulus WHERE bank_id = :bankId)") suspend fun dropStimulusBodiesOf(bankId: String)
    @Query("DELETE FROM import_job WHERE source_sha256 = (SELECT source_sha256 FROM bank WHERE id = :bankId)") suspend fun dropJobsOf(bankId: String)
    @Query("UPDATE item SET status = 'RETIRED', status_reason = 'BANK_REMOVED', active_key_origin = NULL, updated_at = :now WHERE bank_id = :bankId") suspend fun retireAllOf(bankId: String, now: Long)
    /** Questions of an older version of a file that the new one no longer has. */
    @Query("""UPDATE item SET status = 'RETIRED', status_reason = 'NOT_IN_FILE', updated_at = :now
              WHERE bank_id = :bankId AND status <> 'RETIRED' AND id NOT IN (SELECT item_id FROM item_source_ref WHERE source_sha256 = :sha)""") suspend fun retireOthers(bankId: String, sha: String, now: Long)
    @Query("DELETE FROM import_job WHERE id <> :jobId AND source_sha256 IN (SELECT r.source_sha256 FROM item_source_ref r JOIN item i ON i.id = r.item_id WHERE i.bank_id = :bankId)") suspend fun dropOlderJobs(bankId: String, jobId: Long)
    @Query("DELETE FROM asset WHERE sha256 IN (:hashes)") suspend fun dropAssets(hashes: List<String>)

    @Transaction
    suspend fun removeBank(bankId: String, now: Long) {
        dropBodiesOf(bankId); dropKeysOf(bankId); dropExplanationsOf(bankId); dropItemAssetsOf(bankId); dropPairsOf(bankId); dropStimulusBodiesOf(bankId)
        dropJobsOf(bankId)
        retireAllOf(bankId, now)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addSource(row: SourceFileEntity): Long
    @Insert suspend fun addJob(row: ImportJobEntity): Long
    /** Both at once, because a source without a job or a question is thrown away. */
    @Transaction suspend fun begin(source: SourceFileEntity, job: ImportJobEntity): Long { addSource(source); return addJob(job) }
    @Upsert suspend fun upsertPages(rows: List<ImportPageEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCandidates(rows: List<ImportCandidateEntity>)
    @Insert suspend fun addIssues(rows: List<ImportIssueEntity>)

    /**
     * A job that Android stopped is still RUNNING and comes first. A PAUSED one waits for an answer of the user.
     * Question files and sheets are saved at once and keep no copy of their file, so the queue has nothing to read for them.
     */
    @Query("""SELECT j.* FROM import_job j JOIN source_file f ON f.sha256 = j.source_sha256 WHERE j.state IN ('QUEUED', 'RUNNING') AND f.stored_path IS NOT NULL
              ORDER BY j.state = 'RUNNING' DESC, j.created_at, j.id LIMIT 1""")
    suspend fun nextJob(): ImportJobEntity?
    /** The app ended while it saved a file of which it keeps no copy. Only the user can add that one again. */
    @Query("""UPDATE import_job SET state = 'FAILED', failure_code = :code, finished_at = :now
              WHERE state = 'RUNNING' AND created_at < :began AND source_sha256 IN (SELECT sha256 FROM source_file WHERE stored_path IS NULL)""")
    suspend fun closeUnfinished(began: Long, code: String, now: Long)

    @Query("SELECT page FROM import_page WHERE job_id = :jobId AND state = 'PENDING' ORDER BY page")
    suspend fun pendingPages(jobId: Long): List<Int>

    @Query("SELECT * FROM import_page WHERE job_id = :jobId AND page BETWEEN :first AND :last ORDER BY page")
    suspend fun pages(jobId: Long, first: Int, last: Int): List<ImportPageEntity>

    @Query("SELECT * FROM import_candidate WHERE job_id = :jobId AND state = 'VALID' ORDER BY id LIMIT :limit")
    suspend fun nextToPromote(jobId: Long, limit: Int): List<ImportCandidateEntity>

    @Query("SELECT id FROM item WHERE content_hash = :hash")
    suspend fun itemByContent(hash: String): String?

    @Query("SELECT item_id FROM item_source_ref WHERE source_sha256 = :sha AND printed_id = :printedId")
    suspend fun itemByPrintedId(sha: String, printedId: String): String?

    @Insert suspend fun insertItems(rows: List<ItemEntity>)
    @Update suspend fun updateItems(rows: List<ItemEntity>)
    @Insert suspend fun insertBodies(rows: List<ItemBodyEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putKeys(rows: List<AnswerKeyEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putExplanations(rows: List<ExplanationEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putAssets(rows: List<AssetEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putItemAssets(rows: List<ItemAssetEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putTags(rows: List<ItemTagEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSourceRefs(rows: List<ItemSourceRefEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putPairs(rows: List<DuplicatePairEntity>)

    @Query("UPDATE import_candidate SET state = :state, item_id = :itemId WHERE id = :id")
    suspend fun closeCandidate(id: Long, state: CandidateState, itemId: String?)

    @Query("UPDATE import_job SET state = :state, failure_code = :code, finished_at = :now WHERE id = :jobId")
    suspend fun closeJob(jobId: Long, state: JobState, code: String?, now: Long?)

    @Query("DELETE FROM import_page WHERE job_id = :jobId")
    suspend fun dropPages(jobId: Long)

    @Query("SELECT severity, COUNT(*) AS n FROM import_issue WHERE job_id = :jobId AND resolved_at IS NULL GROUP BY severity")
    fun issueCounts(jobId: Long): Flow<Map<@MapColumn(columnName = "severity") Severity, @MapColumn(columnName = "n") Int>>

    /** Assets that no question uses any more. Delete raster files first, then these rows. */
    @Query("SELECT * FROM asset WHERE NOT EXISTS (SELECT 1 FROM item_asset x WHERE x.asset_sha256 = asset.sha256)")
    suspend fun orphanAssets(): List<AssetEntity>
}

@Dao
interface ReferenceDao {
    @Query("DELETE FROM reference_page WHERE source_sha256 = :sha")
    suspend fun dropBook(sha: String)
    @Query("SELECT COUNT(*) FROM reference_page WHERE source_sha256 = :sha")
    suspend fun pages(sha: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPages(rows: List<ReferencePageEntity>)

    @Query("""SELECT p.source_sha256, p.page, snippet(reference_fts, 0, '[', ']', '…', 16) AS snippet
              FROM reference_fts JOIN reference_page p ON p.row_id = reference_fts.rowid
              WHERE reference_fts MATCH :match ORDER BY rank LIMIT :limit""")
    suspend fun search(match: String, limit: Int): List<PageHit>
}
