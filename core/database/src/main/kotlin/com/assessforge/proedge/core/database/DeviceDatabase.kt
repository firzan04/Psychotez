package com.assessforge.proedge.core.database

import android.content.Context
import androidx.room3.AutoMigration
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

@Dao
interface MediaFileDao {
    @Upsert suspend fun save(row: MediaFileRow)
    @Query("SELECT * FROM media_file ORDER BY createdAt DESC") fun observeAll(): Flow<List<MediaFileRow>>
    @Query("SELECT * FROM media_file WHERE mediaId = :id") suspend fun find(id: String): MediaFileRow?
    @Query("DELETE FROM media_file WHERE mediaId = :id") suspend fun delete(id: String)
}

/**
 * Facts about this phone only: installed packs, working voices and recorded files. It lies in noBackupFilesDir, because after a
 * restore on another phone every row would be wrong. The question bank (content.db) and the user's results
 * (progress.db) are separate files.
 */
@Database(entities = [AssetPackRow::class, AudioHealthRow::class, MediaFileRow::class], version = 2, exportSchema = true, autoMigrations = [AutoMigration(1, 2)])
abstract class DeviceDatabase : RoomDatabase() {
    abstract fun assetPacks(): AssetPackDao
    abstract fun audioHealth(): AudioHealthDao
    abstract fun media(): MediaFileDao

    companion object {
        const val FILE_NAME = "device.db"

        fun open(context: Context): DeviceDatabase =
            Room.databaseBuilder<DeviceDatabase>(context, context.noBackupFilesDir.resolve(FILE_NAME).path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
