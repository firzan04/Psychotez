package com.assessforge.proedge

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.ModelList
import com.assessforge.proedge.core.ai.PhoneModel
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.backup.Arrivals
import com.assessforge.proedge.core.backup.CrashBook
import com.assessforge.proedge.core.database.DeviceDatabase
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.feature.widget.Widgets
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import id.psychotez.content.db.ContentDatabase
import id.psychotez.progress.ProgressDatabase
import javax.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class AssessForgeApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var packs: Lazy<AssetPackRepository>
    @Inject lateinit var audio: Lazy<UnifiedAudioEngine>
    @Inject lateinit var audioHealth: Lazy<AudioHealthRegistry>

    @Inject lateinit var library: Lazy<LibraryRepository>
    @Inject lateinit var demo: Lazy<DemoSet>
    @Inject lateinit var models: Lazy<ModelList>
    @Inject lateinit var model: Lazy<PhoneModel>
    @Inject lateinit var desk: Lazy<AiDesk>
    @Inject lateinit var content: Lazy<ContentDatabase>
    @Inject lateinit var widgets: Lazy<Widgets>
    @Inject lateinit var arrivals: Lazy<Arrivals>

    /** Housekeeping must never take the app down. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> Log.e("AssessForge", "background job failed", error) },
    )

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        CrashBook(this).watch()
        // Looked at before anything opens them. The second file is in no backup, so answers without it came from another phone.
        val newPhone = getDatabasePath(ProgressDatabase.FILE).exists() && !noBackupFilesDir.resolve(DeviceDatabase.FILE_NAME).exists()
        scope.launch {
            demo.get().atStart()
            library.get().cleanUp()
            // Texts about a book that was taken out of the library go too.
            desk.get().tidy { content.get().items().item(it) == null }
        }
        scope.launch { arrivals.get().atStart(newPhone) }
        if (BuildConfig.DEBUG) SlowWork.watch(mainExecutor)
        scope.launch { models.get().load() }
        scope.launch { widgets.get().keep() }
        scope.launch {
            // First finish what the last run left behind, then look at the voices again whenever a pack comes or goes.
            packs.get().selfHeal(deep = false)
            packs.get().readyPacks.collect { audioHealth.get().check(deep = false) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { audio.get().releaseIdle(); model.get().releaseIdle() }
    }
}
