package com.assessforge.proedge

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.LibraryRepository
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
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

    /** Housekeeping must never take the app down. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> Log.e("AssessForge", "background job failed", error) },
    )

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            demo.get().atStart()
            library.get().cleanUp()
        }
        scope.launch {
            // First finish what the last run left behind, then look at the voices again whenever a pack comes or goes.
            packs.get().selfHeal(deep = false)
            packs.get().readyPacks.collect { audioHealth.get().check(deep = false) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { audio.get().releaseIdle() }
    }
}
