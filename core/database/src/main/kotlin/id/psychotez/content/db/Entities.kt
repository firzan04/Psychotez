package id.psychotez.content.db

import androidx.room3.*
import id.psychotez.content.model.*

// ---- where content comes from ----
@Entity(tableName = "source_file")
data class SourceFileEntity(
    @PrimaryKey val sha256: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "byte_size") val byteSize: Long,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    @ColumnInfo(name = "profile_id") val profileId: String?,
    @ColumnInfo(name = "stored_path") val storedPath: String?,
    val rights: Rights,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(
    tableName = "bank",
    foreignKeys = [ForeignKey(entity = SourceFileEntity::class, parentColumns = ["sha256"], childColumns = ["source_sha256"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("source_sha256")],
)
data class BankEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_sha256") val sourceSha256: String?,
    @ColumnInfo(name = "title_id") val titleId: String,
    @ColumnInfo(name = "title_en") val titleEn: String,
    @ColumnInfo(name = "number_locale") val numberLocale: String,
    @ColumnInfo(name = "shuffle_options") val shuffleOptions: Boolean,
    @ColumnInfo(name = "expected_items") val expectedItems: Int?,
    /** Off: its questions stay, but practice leaves them out. */
    val enabled: Boolean = true,
)

@Entity(tableName = "skill")
data class SkillEntity(
    @PrimaryKey val id: String,
    val domain: Domain,
    @ColumnInfo(name = "title_id") val titleId: String,
    @ColumnInfo(name = "title_en") val titleEn: String,
)

@Entity(
    tableName = "bank_section",
    foreignKeys = [
        ForeignKey(entity = BankEntity::class, parentColumns = ["id"], childColumns = ["bank_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SkillEntity::class, parentColumns = ["id"], childColumns = ["skill_id"]),
    ],
    indices = [Index(value = ["bank_id", "ordinal"], unique = true), Index("skill_id")],
)
data class BankSectionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    val ordinal: Int,
    @ColumnInfo(name = "skill_id") val skillId: String?,
    @ColumnInfo(name = "title_id") val titleId: String?,
    @ColumnInfo(name = "title_en") val titleEn: String?,
    @ColumnInfo(name = "instruction_id") val instructionId: String?,
    @ColumnInfo(name = "instruction_en") val instructionEn: String?,
    @ColumnInfo(name = "hint_id") val hintId: String?,
    @ColumnInfo(name = "hint_en") val hintEn: String?,
    @ColumnInfo(name = "target_seconds") val targetSeconds: Int,
    @ColumnInfo(name = "target_seconds_guessed") val targetSecondsGuessed: Boolean,
    @ColumnInfo(name = "expected_items") val expectedItems: Int?,
)

// ---- questions ----
@Entity(
    tableName = "stimulus",
    foreignKeys = [ForeignKey(entity = BankEntity::class, parentColumns = ["id"], childColumns = ["bank_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bank_id")],
)
data class StimulusEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "content_hash") val contentHash: String,
)

@Entity(
    tableName = "stimulus_body",
    primaryKeys = ["stimulus_id", "lang"],
    foreignKeys = [ForeignKey(entity = StimulusEntity::class, parentColumns = ["id"], childColumns = ["stimulus_id"], onDelete = ForeignKey.CASCADE)],
)
data class StimulusBodyEntity(
    @ColumnInfo(name = "stimulus_id") val stimulusId: String,
    val lang: Lang,
    val origin: TextOrigin,
    @ColumnInfo(name = "blocks_json") val blocksJson: String,
)

@Entity(
    tableName = "item",
    foreignKeys = [
        ForeignKey(entity = BankEntity::class, parentColumns = ["id"], childColumns = ["bank_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = BankSectionEntity::class, parentColumns = ["id"], childColumns = ["section_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = SkillEntity::class, parentColumns = ["id"], childColumns = ["skill_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StimulusEntity::class, parentColumns = ["id"], childColumns = ["stimulus_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["skill_id", "usage", "status", "level_key"]),
        Index(value = ["bank_id", "status"]),
        Index(value = ["section_id", "ordinal"]),
        Index(value = ["content_hash"], unique = true),
        Index(value = ["clone_group_id"]),
        Index(value = ["stimulus_id", "stimulus_ordinal"]),
        Index(value = ["figure_hash"]),
    ],
)
data class ItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "bank_id") val bankId: String,
    @ColumnInfo(name = "section_id") val sectionId: String,
    val ordinal: Int,
    @ColumnInfo(name = "skill_id") val skillId: String,
    val domain: Domain,
    val type: ItemType,
    val usage: Usage,
    val status: ItemStatus,
    @ColumnInfo(name = "status_reason") val statusReason: String?,
    @ColumnInfo(name = "level_key") val levelKey: Int?,
    @ColumnInfo(name = "level_conflict") val levelConflict: Boolean,
    @ColumnInfo(name = "step_count") val stepCount: Int?,
    @ColumnInfo(name = "option_count") val optionCount: Int,
    @ColumnInfo(name = "target_seconds") val targetSeconds: Int,
    @ColumnInfo(name = "review_mode") val reviewMode: ReviewMode,
    @ColumnInfo(name = "source_lang") val sourceLang: Lang,
    @ColumnInfo(name = "translation_policy") val translationPolicy: TranslationPolicy,
    @ColumnInfo(name = "stimulus_id") val stimulusId: String?,
    @ColumnInfo(name = "stimulus_ordinal") val stimulusOrdinal: Int?,
    @ColumnInfo(name = "clone_group_id") val cloneGroupId: String?,
    @ColumnInfo(name = "content_hash") val contentHash: String,
    @ColumnInfo(name = "figure_hash") val figureHash: String?,
    @ColumnInfo(name = "active_key_origin") val activeKeyOrigin: KeyOrigin?,
    val revision: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "item_body",
    foreignKeys = [ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["item_id", "lang"], unique = true)],
)
data class ItemBodyEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "row_id") val rowId: Long = 0,
    @ColumnInfo(name = "item_id") val itemId: String,
    val lang: Lang,
    val origin: TextOrigin,
    @ColumnInfo(name = "body_json") val bodyJson: String,
    @ColumnInfo(name = "plain_text") val plainText: String,
)

@Entity(tableName = "item_fts")
@Fts5(contentEntity = ItemBodyEntity::class, contentRowId = "row_id", tokenizer = FtsOptions.TOKENIZER_UNICODE61)
data class ItemFtsEntity(@ColumnInfo(name = "plain_text") val plainText: String)

@Entity(
    tableName = "answer_key",
    primaryKeys = ["item_id", "origin"],
    foreignKeys = [ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
)
data class AnswerKeyEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    val origin: KeyOrigin,
    @ColumnInfo(name = "key_json") val keyJson: String,
    val evidence: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "explanation",
    primaryKeys = ["item_id", "lang", "origin"],
    foreignKeys = [ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
)
data class ExplanationEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    val lang: Lang,
    val origin: TextOrigin,
    @ColumnInfo(name = "blocks_json") val blocksJson: String,
)

@Entity(
    tableName = "item_tag",
    primaryKeys = ["tag", "item_id"],
    foreignKeys = [ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("item_id")],
    withoutRowId = true,
)
data class ItemTagEntity(val tag: String, @ColumnInfo(name = "item_id") val itemId: String)

@Entity(tableName = "asset")
data class AssetEntity(
    @PrimaryKey val sha256: String,
    val kind: AssetKind,
    @ColumnInfo(name = "width_pt") val widthPt: Float,
    @ColumnInfo(name = "height_pt") val heightPt: Float,
    @ColumnInfo(name = "vector_json") val vectorJson: String?,
    @ColumnInfo(name = "file_path") val filePath: String?,
    @ColumnInfo(name = "byte_size") val byteSize: Int,
)

@Entity(
    tableName = "item_asset",
    primaryKeys = ["item_id", "slot", "asset_sha256"],
    foreignKeys = [
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = AssetEntity::class, parentColumns = ["sha256"], childColumns = ["asset_sha256"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("asset_sha256")],
    withoutRowId = true,
)
data class ItemAssetEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    val slot: String,
    @ColumnInfo(name = "asset_sha256") val assetSha256: String,
)

@Entity(
    tableName = "item_source_ref",
    primaryKeys = ["source_sha256", "printed_id"],
    foreignKeys = [
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SourceFileEntity::class, parentColumns = ["sha256"], childColumns = ["source_sha256"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("item_id")],
)
data class ItemSourceRefEntity(
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    @ColumnInfo(name = "printed_id") val printedId: String,
    @ColumnInfo(name = "item_id") val itemId: String,
    val page: Int,
    @ColumnInfo(name = "key_page") val keyPage: Int?,
    @ColumnInfo(name = "printed_level") val printedLevel: Int?,
    @ColumnInfo(name = "profile_version") val profileVersion: Int,
)

@Entity(
    tableName = "duplicate_pair",
    primaryKeys = ["item_a", "item_b"],
    foreignKeys = [
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_a"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_b"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("item_b"), Index("decision")],
)
data class DuplicatePairEntity(
    @ColumnInfo(name = "item_a") val itemA: String,
    @ColumnInfo(name = "item_b") val itemB: String,
    val score: Float,
    val decision: PairDecision,
)

// ---- reference books ----
@Entity(
    tableName = "reference_page",
    foreignKeys = [ForeignKey(entity = SourceFileEntity::class, parentColumns = ["sha256"], childColumns = ["source_sha256"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["source_sha256", "page"], unique = true)],
)
data class ReferencePageEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "row_id") val rowId: Long = 0,
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    val page: Int,
    val method: PageMethod,
    val confidence: Float?,
    val text: String,
)

@Entity(tableName = "reference_fts")
@Fts5(contentEntity = ReferencePageEntity::class, contentRowId = "row_id", tokenizer = FtsOptions.TOKENIZER_UNICODE61)
data class ReferenceFtsEntity(val text: String)

// ---- import staging ----
@Entity(
    tableName = "import_job",
    foreignKeys = [ForeignKey(entity = SourceFileEntity::class, parentColumns = ["sha256"], childColumns = ["source_sha256"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("source_sha256"), Index("state")],
)
data class ImportJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
    @ColumnInfo(name = "profile_id") val profileId: String,
    @ColumnInfo(name = "profile_version") val profileVersion: Int,
    val state: JobState,
    @ColumnInfo(name = "failure_code") val failureCode: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    /** Which corrections were used. Another value means that the file has to be read again. */
    val corrections: String? = null,
    /** Counts for the report, as JSON. */
    val report: String? = null,
)

@Entity(
    tableName = "import_page",
    primaryKeys = ["job_id", "page"],
    foreignKeys = [ForeignKey(entity = ImportJobEntity::class, parentColumns = ["id"], childColumns = ["job_id"], onDelete = ForeignKey.CASCADE)],
)
data class ImportPageEntity(
    @ColumnInfo(name = "job_id") val jobId: Long,
    val page: Int,
    val state: PageState,
    val method: PageMethod,
    val confidence: Float?,
    val attempts: Int,
    @ColumnInfo(name = "lines_blob", typeAffinity = ColumnInfo.BLOB) val linesBlob: ByteArray?,
)

@Entity(
    tableName = "import_candidate",
    foreignKeys = [ForeignKey(entity = ImportJobEntity::class, parentColumns = ["id"], childColumns = ["job_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["job_id", "printed_id"], unique = true), Index(value = ["job_id", "state"])],
)
data class ImportCandidateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "job_id") val jobId: Long,
    @ColumnInfo(name = "printed_id") val printedId: String,
    @ColumnInfo(name = "section_code") val sectionCode: String,
    val page: Int,
    val state: CandidateState,
    @ColumnInfo(name = "draft_json") val draftJson: String,
    @ColumnInfo(name = "item_id") val itemId: String?,
)

@Entity(
    tableName = "import_issue",
    foreignKeys = [
        ForeignKey(entity = ImportJobEntity::class, parentColumns = ["id"], childColumns = ["job_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["job_id", "severity"]), Index(value = ["item_id", "resolved_at"])],
)
data class ImportIssueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "job_id") val jobId: Long,
    @ColumnInfo(name = "item_id") val itemId: String?,
    @ColumnInfo(name = "printed_id") val printedId: String?,
    val page: Int?,
    val severity: Severity,
    val code: String,
    val detail: String?,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long?,
)
