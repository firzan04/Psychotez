package com.assessforge.proedge.core.backup

import android.content.Context
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ReviewStore
import id.psychotez.progress.ProgressDatabase
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object BackupModule {
    @Provides @Singleton
    fun backups(@ApplicationContext context: Context, db: ProgressDatabase, engine: EngineStore, review: ReviewStore, sheets: SheetImporter, clock: SessionClock) =
        BackupStore(db, engine, review, sheets, clock, context.noBackupFilesDir.resolve("backup"), version(context))

    @Provides @Singleton fun runFiles(@ApplicationContext context: Context, db: ProgressDatabase, runs: RunStore) = RunFiles(db, runs, version(context))
    @Provides @Singleton fun crash(@ApplicationContext context: Context) = CrashBook(context)
    private fun version(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}
