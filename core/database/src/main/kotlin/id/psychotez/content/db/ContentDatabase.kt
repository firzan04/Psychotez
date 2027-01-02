package id.psychotez.content.db

import androidx.room3.*

/** The question bank. It holds nothing about the person's answers, and no question ever leaves the phone with a backup. */
@Database(
    entities = [
        SourceFileEntity::class, BankEntity::class, SkillEntity::class, BankSectionEntity::class,
        StimulusEntity::class, StimulusBodyEntity::class,
        ItemEntity::class, ItemBodyEntity::class, ItemFtsEntity::class, AnswerKeyEntity::class, ExplanationEntity::class,
        ItemTagEntity::class, AssetEntity::class, ItemAssetEntity::class, ItemSourceRefEntity::class, DuplicatePairEntity::class,
        ReferencePageEntity::class, ReferenceFtsEntity::class,
        ImportJobEntity::class, ImportPageEntity::class, ImportCandidateEntity::class, ImportIssueEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ContentDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun imports(): ImportDao
    abstract fun library(): LibraryDao
    abstract fun references(): ReferenceDao
}
