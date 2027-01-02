package com.assessforge.proedge.core.assets

import android.content.Context
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.assessforge.proedge.core.database.StorageTier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Takes a file from a memory card or a computer. The SHA-256 tells which pack it is, whatever its name. A GGUF
 * model that is not in the catalogue becomes a pack of its own.
 */
@HiltWorker
class PackImportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val repository: AssetPackRepository,
    private val storage: StorageRootProvider,
    private val notifications: PackNotifications,
) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo =
        notifications.importInfo(WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val uri = inputData.getString(URI)?.toUri() ?: return@withContext Result.failure()
        val (name, size) = nameAndSize(uri)
        repository.importState.value = ImportStatus.Copying(name)
        notifications.createChannels()
        try {
            setForeground(getForegroundInfo())
        } catch (error: IllegalStateException) {
            Log.i(TAG, "no foreground service: ${error.message}")
        }
        val tier = storage.settings.value.tier.takeIf { storage.dir(it) != null } ?: StorageTier.INTERNAL
        val root = checkNotNull(storage.dir(tier))
        val copy = File(root, "${AssetPackRepository.IMPORT}.part")
        var refused = true
        try {
            if (size != null && size * 1.05 > root.usableSpace) return@withContext refuse(ImportStatus.Reason.NO_SPACE, name)
            val digest = MessageDigest.getInstance("SHA-256")
            val input = applicationContext.contentResolver.openInputStream(uri) ?: return@withContext refuse(ImportStatus.Reason.UNREADABLE, name)
            input.use {
                FileOutputStream(copy).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val sha256 = digest.hex()
            val pack = repository.catalog.bySha256(sha256) ?: customModel(name, copy, sha256)
                ?: return@withContext refuse(ImportStatus.Reason.NOT_A_PACK, name)
            repository.startImported(pack, tier, copy)
            refused = false
            repository.importState.value = ImportStatus.Accepted(pack.name)
            Result.success()
        } catch (error: IOException) {
            Log.w(TAG, "import failed", error)
            refuse(if (error.isDiskFull()) ImportStatus.Reason.NO_SPACE else ImportStatus.Reason.UNREADABLE, name)
        } catch (error: SecurityException) { // the permission for the file has ended
            Log.w(TAG, "import failed", error)
            refuse(ImportStatus.Reason.UNREADABLE, name)
        } finally {
            if (refused) copy.delete()
            if (isStopped) repository.importState.value = null
        }
    }

    private fun refuse(reason: ImportStatus.Reason, name: String): Result {
        repository.importState.value = ImportStatus.Refused(reason, name)
        return Result.failure()
    }

    private fun customModel(name: String, file: File, sha256: String): AssetPack? {
        if (file.length() < 8 || !PackManifestVerifier.isGguf(file)) return null
        val fileName = (if (name.endsWith(".gguf", ignoreCase = true)) name else "$name.gguf").takeIf(AssetPack::isPlainFileName) ?: "model.gguf"
        return AssetPack(
            id = AssetPackRepository.CUSTOM + sha256.take(16), name = fileName.dropLast(5), category = PackCategory.LLM, version = "1",
            url = AssetPackRepository.IMPORT_URL + fileName, sha256 = sha256, bytes = file.length(), format = PackFormat.SINGLE_FILE,
            license = "", fileName = fileName,
        )
    }

    private fun nameAndSize(uri: android.net.Uri): Pair<String, Long?> = runCatching {
        applicationContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else cursor.getString(0).orEmpty() to if (cursor.isNull(1)) null else cursor.getLong(1)
        }
    }.getOrNull() ?: (uri.lastPathSegment.orEmpty().substringAfterLast('/') to null)

    companion object {
        const val URI = "uri"
        private const val TAG = "PackImport"
    }
}
