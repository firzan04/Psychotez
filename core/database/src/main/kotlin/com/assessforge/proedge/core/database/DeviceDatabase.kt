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

@Dao
interface AiDao {
    @Upsert suspend fun save(row: AiResultRow)
    @Query("SELECT * FROM ai_result WHERE resultId = :id") suspend fun find(id: String): AiResultRow?
    @Query("SELECT * FROM ai_result WHERE refId = :ref AND task = :task AND hidden = 0 ORDER BY createdAt DESC LIMIT 1") suspend fun latest(ref: String, task: String): AiResultRow?
    @Query("UPDATE ai_result SET hidden = 1 WHERE resultId = :id") suspend fun hide(id: String)
    @Query("DELETE FROM ai_result WHERE refId = :ref") suspend fun dropRef(ref: String)
    @Query("SELECT DISTINCT refId FROM ai_result") suspend fun refs(): List<String>
    @Query("SELECT COUNT(*) FROM ai_result") fun count(): Flow<Int>
    @Query("DELETE FROM ai_result") suspend fun dropAll()

    @Query("SELECT * FROM ai_usage WHERE month = :month ORDER BY usdEstimate DESC") fun usage(month: String): Flow<List<AiUsageRow>>
    @Query("SELECT COALESCE(SUM(usdEstimate), 0) FROM ai_usage WHERE month = :month") suspend fun spent(month: String): Double
    @Query("INSERT INTO ai_usage(month, modelId, requests, tokensIn, tokensOut, usdEstimate) VALUES(:month, :model, 1, :tokensIn, :tokensOut, :usd) ON CONFLICT(month, modelId) DO UPDATE SET requests = requests + 1, tokensIn = tokensIn + :tokensIn, tokensOut = tokensOut + :tokensOut, usdEstimate = usdEstimate + :usd")
    suspend fun add(month: String, model: String, tokensIn: Long, tokensOut: Long, usd: Double)
}

/**
 * Facts about this phone only: installed packs, working voices, recorded files and texts of models. It lies in noBackupFilesDir, because after a
 * restore on another phone every row would be wrong. The question bank (content.db) and the user's results
 * (progress.db) are separate files.
 */
@Database(entities = [AssetPackRow::class, AudioHealthRow::class, MediaFileRow::class, AiResultRow::class, AiUsageRow::class], version = 3, exportSchema = true, autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3)])
abstract class DeviceDatabase : RoomDatabase() {
    abstract fun assetPacks(): AssetPackDao
    abstract fun audioHealth(): AudioHealthDao
    abstract fun media(): MediaFileDao
    abstract fun ai(): AiDao

    companion object {
        const val FILE_NAME = "device.db"

        fun open(context: Context): DeviceDatabase =
            Room.databaseBuilder<DeviceDatabase>(context, context.noBackupFilesDir.resolve(FILE_NAME).path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
