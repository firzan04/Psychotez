package com.assessforge.proedge.core.database

/**
 * Where a pack is between "not installed" and "ready". The percent ranges are what the user sees, so the bar
 * keeps moving after the last byte has arrived. The names are stored in the database: do not rename them.
 */
enum class PackState(val fromPercent: Int = 0, val toPercent: Int = fromPercent) {
    IDLE,
    QUEUED,
    CONNECTING,
    DOWNLOADING_BYTES(0, 84),
    VERIFYING_SHA256(84, 90),
    EXTRACTING_ARCHIVE(90, 96),
    VALIDATING_MANIFEST_AND_MODELS(96, 99),
    COMMITTING_ATOMIC_RENAME(99, 100),
    COMPLETED(100),
    FAILED_NETWORK,
    FAILED_CHECKSUM,
    FAILED_DISK_SPACE,
    FAILED_CORRUPT_ARCHIVE,
    CANCELLED;

    val isWorking: Boolean get() = this in QUEUED..COMMITTING_ATOMIC_RENAME
    val isFailed: Boolean get() = this in FAILED_NETWORK..FAILED_CORRUPT_ARCHIVE

    /** Percent for the whole job, from the part of this step that is done (0 to 1). */
    fun percent(done: Double): Int =
        (fromPercent + (toPercent - fromPercent) * done.coerceIn(0.0, 1.0)).toInt().coerceIn(fromPercent, toPercent)
}

enum class StorageTier { INTERNAL, MICROSD }

/** What the audio check found for one voice or sound. The names are stored in the database. */
enum class AudioHealth { OK, FALLBACK, MISSING, CORRUPT }

enum class AudioKind { NEURAL_TTS, SYSTEM_TTS, AUDIO_CLIP, SYNTH_SFX }
