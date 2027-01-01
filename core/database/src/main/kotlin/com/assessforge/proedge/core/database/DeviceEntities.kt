package com.assessforge.proedge.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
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
