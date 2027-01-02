package com.assessforge.proedge.core.assets

import android.content.Context
import android.os.Environment
import androidx.core.content.edit
import com.assessforge.proedge.core.database.StorageTier
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StorageRoot(val tier: StorageTier, val dir: File, val freeBytes: Long, val totalBytes: Long)

/** Where packs may go: the phone itself, or the memory card when one is in. Neither is part of a cloud backup. */
@Singleton
class StorageRootProvider @Inject constructor(@param:ApplicationContext private val context: Context) {
    data class Settings(val tier: StorageTier, val wifiOnly: Boolean)

    private val preferences = context.getSharedPreferences("asset_storage", Context.MODE_PRIVATE)
    private val mutableSettings = MutableStateFlow(
        Settings(
            tier = StorageTier.entries.find { it.name == preferences.getString(TIER, null) } ?: StorageTier.INTERNAL,
            wifiOnly = preferences.getBoolean(WIFI_ONLY, true),
        ),
    )
    val settings: StateFlow<Settings> = mutableSettings.asStateFlow()

    fun select(tier: StorageTier) = change(mutableSettings.value.copy(tier = tier))
    fun setWifiOnly(wifiOnly: Boolean) = change(mutableSettings.value.copy(wifiOnly = wifiOnly))

    private fun change(new: Settings) {
        preferences.edit { putString(TIER, new.tier.name); putBoolean(WIFI_ONLY, new.wifiOnly) }
        mutableSettings.value = new
    }

    /** The folder for [tier], or null when the memory card is out or write protected. */
    fun dir(tier: StorageTier): File? = when (tier) {
        StorageTier.INTERNAL -> File(context.noBackupFilesDir, FOLDER)
        // Entry 0 is the built-in shared storage. Android leaves gaps for cards that are not ready.
        StorageTier.MICROSD -> context.getExternalFilesDirs(null).drop(1).filterNotNull().firstOrNull {
            Environment.isExternalStorageRemovable(it) && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        }?.let { File(it, FOLDER) }
    }?.takeIf { it.isDirectory || it.mkdirs() }

    fun roots(): List<StorageRoot> = StorageTier.entries.mapNotNull { tier ->
        dir(tier)?.let { StorageRoot(tier, it, it.usableSpace, it.totalSpace) }
    }

    private companion object {
        const val FOLDER = "packs"
        const val TIER = "tier"
        const val WIFI_ONLY = "wifi_only"
    }
}
