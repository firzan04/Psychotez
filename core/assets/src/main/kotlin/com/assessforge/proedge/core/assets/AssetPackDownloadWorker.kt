package com.assessforge.proedge.core.assets

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.assessforge.proedge.core.database.AssetPackDao
import com.assessforge.proedge.core.database.PackState
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs [PackInstaller] for one pack inside WorkManager, so that the job survives a closed app, a restart and the
 * battery manager of MIUI. All decisions are in the installer. This class writes them to the database and to the
 * notification.
 */
@HiltWorker
class AssetPackDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val repository: AssetPackRepository,
    private val dao: AssetPackDao,
    private val installer: PackInstaller,
    private val storage: StorageRootProvider,
    private val notifications: PackNotifications,
) : CoroutineWorker(context, parameters) {
    private val workManager get() = WorkManager.getInstance(applicationContext)
    private val cancelIntent by lazy { workManager.createCancelPendingIntent(id) }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val pack = checkNotNull(inputData.getString(PACK_ID)?.let { repository.find(it) })
        return notifications.foregroundInfo(pack, PackProgress(PackState.QUEUED, 0), cancelIntent)
    }

    override suspend fun doWork(): Result {
        val pack = inputData.getString(PACK_ID)?.let { repository.find(it) } ?: return Result.failure()
        val row = dao.find(pack.id) ?: AssetPackRepository.newRow(pack)
        val root = storage.dir(row.storageTier)
        if (root == null) {
            dao.save(row.copy(state = PackState.FAILED_DISK_SPACE, errorMessage = "the memory card is not available", updatedAt = System.currentTimeMillis()))
            return Result.failure()
        }
        notifications.createChannels()
        try {
            setForeground(notifications.foregroundInfo(pack, PackProgress(PackState.QUEUED, 0), cancelIntent))
        } catch (error: IllegalStateException) {
            // Android 12 and later refuse this while the app is in the background. The job still runs, in shorter turns.
            Log.i(TAG, "no foreground service for ${pack.id}: ${error.message}")
        }

        val latest = MutableStateFlow(PackProgress(PackState.CONNECTING, row.percent, row.bytesDownloaded, pack.bytes.takeIf { it > 0 }))
        val result = try {
            coroutineScope {
                val reporter = launch { report(pack, latest) }
                try {
                    installer.install(pack, root) { latest.value = it }
                } finally {
                    reporter.cancel()
                }
            }
        } catch (stopped: CancellationException) {
            notifications.removeProgress(pack)
            withContext(NonCancellable) { afterStop(pack, root) }
            throw stopped
        }
        notifications.removeProgress(pack)

        return when (result) {
            is InstallResult.Ready -> {
                dao.save(AssetPackRepository.finishedRow(pack, row.storageTier, result.dir, result.installed, seen = false))
                notifications.showDone(pack)
                Result.success()
            }
            is InstallResult.Failed -> {
                Log.w(TAG, "${pack.id}: ${result.state} ${result.detail}")
                val part = (installer.inspect(pack, root) as? PackOnDisk.Absent)?.partBytes ?: 0
                dao.save(
                    AssetPackRepository.newRow(pack).copy(
                        state = result.state, storageTier = row.storageTier, bytesDownloaded = part,
                        errorMessage = if (result.missingBytes > 0) "$MISSING${result.missingBytes}" else result.detail,
                    ),
                )
                notifications.showFailed(pack)
                Result.failure()
            }
        }
    }

    /** Four times a second to the database, once a second to the notification: Android drops faster updates. */
    private suspend fun report(pack: AssetPack, latest: MutableStateFlow<PackProgress>) {
        var saved: PackProgress? = null
        var shown: PackProgress? = null
        var round = 0
        while (true) {
            val now = latest.value
            if (now != saved) {
                dao.find(pack.id)?.let { row ->
                    dao.save(
                        row.copy(
                            // The worker announces "ready" itself, together with the folder.
                            state = if (now.state == PackState.COMPLETED) PackState.COMMITTING_ATOMIC_RENAME else now.state,
                            percent = now.percent, bytesDownloaded = now.receivedBytes, bytesPerSecond = now.bytesPerSecond,
                            isIndeterminateSize = now.totalBytes == null, errorMessage = null, updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                saved = now
            }
            if (round++ % 4 == 0 && now != shown) {
                notifications.update(notifications.foregroundInfo(pack, now, cancelIntent))
                shown = now
            }
            delay(250)
        }
    }

    /** Stopped by the user: clean up. Stopped by Android, for example because the Wi-Fi is gone: wait for the next turn. */
    private suspend fun afterStop(pack: AssetPack, root: java.io.File) {
        val row = dao.find(pack.id) ?: return
        val byUser = workManager.getWorkInfoByIdFlow(id).first()?.state == WorkInfo.State.CANCELLED
        if (byUser) {
            installer.delete(pack, root, alsoInstalled = false)
            dao.save(AssetPackRepository.newRow(pack).copy(state = PackState.CANCELLED, storageTier = row.storageTier))
        } else {
            dao.save(row.copy(state = PackState.QUEUED, bytesPerSecond = 0, updatedAt = System.currentTimeMillis()))
        }
    }

    companion object {
        const val PACK_ID = "packId"
        private const val TAG = "AssetPackDownload"

        /** Before the number of missing bytes in [com.assessforge.proedge.core.database.AssetPackRow.errorMessage]. */
        const val MISSING = "missing bytes: "
    }
}
