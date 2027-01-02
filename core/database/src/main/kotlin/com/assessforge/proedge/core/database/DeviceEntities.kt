package com.assessforge.proedge.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** One downloadable pack: what is on this phone and how far the current job is. */
@Entity(tableName = "asset_packs")
data class AssetPackRow(
    @PrimaryKey val packId: String,
    val displayName: String,
    val category: String,
    val version: String,
    val downloadUrl: String,
    val expectedSha256: String,
    val expectedBytes: Long,
    val bytesDownloaded: Long = 0,
    /** True when neither the server nor the catalogue tells how big the file is. The bar then has no percent. */
    val isIndeterminateSize: Boolean = false,
    val bytesPerSecond: Long = 0,
    val percent: Int = 0,
    @ColumnInfo(defaultValue = "IDLE") val state: PackState = PackState.IDLE,
    val storageTier: StorageTier = StorageTier.INTERNAL,
    /** The folder the pack was put in. Null until it is ready. */
    val localDirPath: String? = null,
    /** A short technical note for the diagnostics, never shown as the main message. */
    val errorMessage: String? = null,
    val verifiedAt: Long? = null,
    /** False until the user has seen that this pack is ready. */
    val completionSeen: Boolean = true,
    val updatedAt: Long = 0,
)

/** The last result of the audio check for one voice or sound. */
@Entity(tableName = "audio_health_registry")
data class AudioHealthRow(
    @PrimaryKey val voiceOrSfxId: String,
    val packId: String?,
    val kind: AudioKind,
    val locale: String?,
    val resolvedPath: String?,
    val sampleRateHz: Int,
    val status: AudioHealth,
    val lastTestedAt: Long,
    val lastErrorMsg: String?,
)

enum class MediaKind { INTERVIEW_VIDEO, INTERVIEW_VOICE }
/** A recording on this phone. Recordings are never part of a backup. */
@Entity(tableName = "media_file")
data class MediaFileRow(@PrimaryKey val mediaId: String, val path: String, val kind: MediaKind, val durationMs: Long, val sizeBytes: Long, val createdAt: Long)

/**
 * A text that a model wrote, after the checks. It can repeat words of an imported book or of an answer, so it lies here,
 * where no backup reaches it, and goes when its question or recording goes.
 *
 * @property refId the question or the recording
 * @property checks what the checks took out, as JSON
 * @property hidden the user marked it as wrong
 */
@Entity(tableName = "ai_result", indices = [Index("refId")])
data class AiResultRow(@PrimaryKey val resultId: String, val task: String, val refId: String, val provider: String, val modelId: String, val promptVersion: Int, val language: String, val json: String, val checks: String, val createdAt: Long, @ColumnInfo(defaultValue = "0") val hidden: Boolean = false)

/** What the models of a provider have cost in one month, as the app adds it up. [month] is such as 2026-12. */
@Entity(tableName = "ai_usage", primaryKeys = ["month", "modelId"])
data class AiUsageRow(val month: String, val modelId: String, val requests: Int, val tokensIn: Long, val tokensOut: Long, val usdEstimate: Double)
