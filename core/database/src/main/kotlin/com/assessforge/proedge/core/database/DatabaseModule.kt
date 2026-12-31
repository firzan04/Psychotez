package com.assessforge.proedge.core.database

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {
    @Provides
    @Singleton
    fun deviceDatabase(@ApplicationContext context: Context): DeviceDatabase = DeviceDatabase.open(context)

    @Provides
    fun assetPackDao(database: DeviceDatabase): AssetPackDao = database.assetPacks()

    @Provides
    fun audioHealthDao(database: DeviceDatabase): AudioHealthDao = database.audioHealth()
}
