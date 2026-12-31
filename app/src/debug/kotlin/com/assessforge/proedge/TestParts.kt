package com.assessforge.proedge

import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.StorageRootProvider
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.AssetPackDao
import com.assessforge.proedge.core.database.DeviceDatabase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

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
}
