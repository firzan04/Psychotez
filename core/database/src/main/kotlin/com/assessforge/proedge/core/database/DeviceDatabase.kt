package com.assessforge.proedge.core.database

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

@Dao
interface AssetPackDao {
    @Query("SELECT * FROM asset_packs ORDER BY packId")
    fun observeAll(): Flow<List<AssetPackRow>>

    @Query("SELECT * FROM asset_packs ORDER BY packId")
    suspend fun all(): List<AssetPackRow>

    @Query("SELECT * FROM asset_packs WHERE packId = :packId")
    suspend fun find(packId: String): AssetPackRow?

    @Upsert
    suspend fun save(row: AssetPackRow)

    @Query("DELETE FROM asset_packs WHERE packId = :packId")
    suspend fun delete(packId: String)

    @Query("UPDATE asset_packs SET completionSeen = 1 WHERE packId = :packId")
    suspend fun markCompletionSeen(packId: String)
}

@Dao
interface AudioHealthDao {
    @Query("SELECT * FROM audio_health_registry ORDER BY kind, voiceOrSfxId")
    fun observeAll(): Flow<List<AudioHealthRow>>

    @Upsert
    suspend fun save(rows: List<AudioHealthRow>)

    @Query("DELETE FROM audio_health_registry WHERE lastTestedAt < :before")
    suspend fun deleteOlderThan(before: Long)
}

/**
 * Facts about this phone only: installed packs and working voices. It lies in noBackupFilesDir, because after a
 * restore on another phone every row would be wrong. The question bank (content.db) and the user's results
 * (progress.db) are separate files and come with the next phase.
 */
@Database(entities = [AssetPackRow::class, AudioHealthRow::class], version = 1, exportSchema = true)
abstract class DeviceDatabase : RoomDatabase() {
    abstract fun assetPacks(): AssetPackDao
    abstract fun audioHealth(): AudioHealthDao

    companion object {
        const val FILE_NAME = "device.db"

        fun open(context: Context): DeviceDatabase =
            Room.databaseBuilder<DeviceDatabase>(context, context.noBackupFilesDir.resolve(FILE_NAME).path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
