package com.assessforge.proedge.core.database

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportDao
import id.psychotez.content.db.ItemDao
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReferenceDao
import id.psychotez.content.db.ReviewStore
import id.psychotez.progress.DecisionDao
import id.psychotez.progress.EngineDao
import id.psychotez.progress.InterviewDao
import id.psychotez.progress.ProgressDao
import id.psychotez.progress.PersonalityDao
import id.psychotez.progress.ProgressDatabase
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {
    @Provides
    @Singleton
    fun deviceDatabase(@ApplicationContext context: Context): DeviceDatabase = DeviceDatabase.open(context)

    /** Lies in noBackupFilesDir, which Android never copies anywhere. */
    @Provides
    @Singleton
    fun contentDatabase(@ApplicationContext context: Context): ContentDatabase =
        Room.databaseBuilder<ContentDatabase>(context, context.noBackupFilesDir.resolve("content.db").path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

    /** Lies in the usual folder for databases, because the backup rules of the app name it there. */
    @Provides
    @Singleton
    fun progressDatabase(@ApplicationContext context: Context): ProgressDatabase =
        Room.databaseBuilder<ProgressDatabase>(context, context.getDatabasePath(ProgressDatabase.FILE).path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

    @Provides
    fun progressDao(database: ProgressDatabase): ProgressDao = database.progress()

    @Provides
    fun engineDao(database: ProgressDatabase): EngineDao = database.engine()

    @Provides
    fun personalityDao(database: ProgressDatabase): PersonalityDao = database.personality()

    @Provides
    fun interviewDao(database: ProgressDatabase): InterviewDao = database.interview()

    @Provides
    fun itemDao(database: ContentDatabase): ItemDao = database.items()

    @Provides
    fun importDao(database: ContentDatabase): ImportDao = database.imports()

    @Provides
    @Singleton
    fun questionStore(database: ContentDatabase) = QuestionStore(database)

    @Provides
    @Singleton
    fun reviewStore(database: ContentDatabase, decisions: DecisionDao) = ReviewStore(database, decisions)

    @Provides
    fun decisionDao(database: ProgressDatabase): DecisionDao = database.decisions()

    @Provides
    fun libraryDao(database: ContentDatabase): LibraryDao = database.library()

    @Provides
    fun referenceDao(database: ContentDatabase): ReferenceDao = database.references()

    @Provides
    fun assetPackDao(database: DeviceDatabase): AssetPackDao = database.assetPacks()

    @Provides
    fun audioHealthDao(database: DeviceDatabase): AudioHealthDao = database.audioHealth()

    @Provides
    fun mediaFileDao(database: DeviceDatabase): MediaFileDao = database.media()

    @Provides
    fun aiDao(database: DeviceDatabase): AiDao = database.ai()
}
