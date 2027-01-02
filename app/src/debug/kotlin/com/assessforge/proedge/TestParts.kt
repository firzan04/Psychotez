package com.assessforge.proedge

import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.AiSettings
import com.assessforge.proedge.core.ai.KeySafe
import com.assessforge.proedge.core.ai.ModelList
import com.assessforge.proedge.core.ai.PhoneModel
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.assets.StorageRootProvider
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.AssetPackDao
import com.assessforge.proedge.core.database.DeviceDatabase
import com.assessforge.proedge.core.backup.Arrivals
import com.assessforge.proedge.core.backup.BackupDesk
import com.assessforge.proedge.core.backup.BackupStore
import com.assessforge.proedge.core.backup.CrashBook
import com.assessforge.proedge.core.backup.Holdings
import com.assessforge.proedge.core.backup.RunFiles
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.ImportFolders
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.media.Microphone
import com.assessforge.proedge.core.media.SoundTrack
import com.assessforge.proedge.core.media.StudioCamera
import com.assessforge.proedge.core.media.TakeCheck
import com.assessforge.proedge.core.media.Transcriber
import com.assessforge.proedge.core.media.Transcripts
import com.assessforge.proedge.core.session.Feeder
import com.assessforge.proedge.core.session.QuestionLoader
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.feature.code.JsRunner
import com.assessforge.proedge.feature.interview.InterviewStore
import com.assessforge.proedge.feature.personality.PersonalityStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.assessforge.proedge.feature.widget.Widgets
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.imports.Catalogue
import id.psychotez.progress.ProgressDatabase

/** Lets the instrumented tests reach the same objects that the app uses. Debug builds only. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TestParts {
    fun packs(): AssetPackRepository
    fun packDao(): AssetPackDao
    fun database(): DeviceDatabase
    fun storage(): StorageRootProvider
    fun audio(): UnifiedAudioEngine
    fun audioHealth(): AudioHealthRegistry
    fun content(): ContentDatabase
    fun library(): LibraryRepository
    fun folders(): ImportFolders
    fun sheets(): SheetImporter
    fun demo(): DemoSet
    fun questions(): QuestionStore
    fun review(): ReviewStore
    fun catalogue(): Catalogue
    fun pictures(): ContentPictures
    fun progress(): ProgressDatabase
    fun feeder(): Feeder
    fun loader(): QuestionLoader
    fun runs(): RunStore
    fun engine(): EngineStore
    fun backups(): BackupStore
    fun backupDesk(): BackupDesk
    fun holdings(): Holdings
    fun runFiles(): RunFiles
    fun arrivals(): Arrivals
    fun crash(): CrashBook
    fun settings(): AppSettings
    fun widgets(): Widgets
    fun personality(): PersonalityStore
    fun interviews(): InterviewStore
    fun transcripts(): Transcripts
    fun transcriber(): Transcriber
    fun camera(): StudioCamera
    fun takeCheck(): TakeCheck
    fun soundTrack(): SoundTrack
    fun microphone(): Microphone
    fun reminders(): Reminders
    fun javaScript(): JsRunner
    fun desk(): AiDesk
    fun phoneModel(): PhoneModel
    fun keys(): KeySafe
    fun aiSettings(): AiSettings
    fun models(): ModelList
    fun heavy(): HeavyWork
}
