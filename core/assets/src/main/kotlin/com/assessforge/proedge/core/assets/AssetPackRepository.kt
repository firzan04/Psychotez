package com.assessforge.proedge.core.assets

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.assessforge.proedge.core.database.AssetPackDao
import com.assessforge.proedge.core.database.AssetPackRow
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.database.StorageTier
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class PackStatus(val pack: AssetPack, val row: AssetPackRow)

/** A pack that passed every check, and its folder. */
data class ReadyPack(val pack: AssetPack, val dir: File)

data class HealReport(val ready: Int, val finishing: Int, val damaged: List<String>, val freedBytes: Long)

sealed interface ImportStatus {
    data class Copying(val fileName: String) : ImportStatus
    data class Accepted(val packName: String) : ImportStatus
    data class Refused(val reason: Reason, val fileName: String) : ImportStatus
    enum class Reason { NOT_A_PACK, NO_SPACE, UNREADABLE }
}

/** The one place that starts, stops and lists packs. Screens and the audio engine only talk to this class. */
@Singleton
class AssetPackRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: AssetPackDao,
    private val installer: PackInstaller,
    private val storage: StorageRootProvider,
) {
    private val workManager get() = WorkManager.getInstance(context)
    internal val importState = MutableStateFlow<ImportStatus?>(null)

    /** One change at a time per pack, so that a check at the start cannot overwrite a download that just began. */
    private val gates = ConcurrentHashMap<String, Mutex>()
    private suspend fun <T> alone(packId: String, block: suspend () -> T): T = gates.getOrPut(packId) { Mutex() }.withLock { block() }

    val catalog: AssetCatalog by lazy {
        context.assets.open(AssetCatalog.FILE_NAME).use { AssetCatalog.parse(it.readBytes().decodeToString()) }
    }

    val importStatus: Flow<ImportStatus?> get() = importState

    /** Catalogue packs in catalogue order, then the user's own models. */
    val packs: Flow<List<PackStatus>> = dao.observeAll().map { rows ->
        val byId = rows.associateBy { it.packId }
        catalog.packs.map { PackStatus(it, byId[it.id] ?: newRow(it)) } +
            rows.filter { it.packId.startsWith(CUSTOM) }.map { PackStatus(it.toCustomPack(), it) }
    }.flowOn(Dispatchers.Default)

    val readyPacks: Flow<List<ReadyPack>> = packs.map { all ->
        all.filter { it.row.state == PackState.COMPLETED }.mapNotNull { status -> status.row.localDirPath?.let { ReadyPack(status.pack, File(it)) } }
    }.distinctUntilChanged()

    suspend fun find(packId: String): AssetPack? = catalog[packId] ?: dao.find(packId)?.takeIf { packId.startsWith(CUSTOM) }?.toCustomPack()

    /** Starts or continues. [clean] throws away what is there and starts from zero. */
    suspend fun download(packId: String, clean: Boolean = false) = alone(packId) {
        val pack = find(packId)
        if (dao.find(packId)?.state?.isWorking == false) {
            // The worker has written its result and ends within a moment. A quick tap on "Retry" must not get lost in it.
            withTimeoutOrNull(5_000) { workManager.getWorkInfosForUniqueWorkFlow(workName(packId)).first { infos -> infos.all { it.state.isFinished } } }
        }
        if (pack != null && !isActive(packId)) start(pack, clean)
    }

    private suspend fun start(pack: AssetPack, clean: Boolean) {
        val packId = pack.id
        val old = dao.find(packId)
        val tier = storage.settings.value.tier.takeIf { storage.dir(it) != null } ?: StorageTier.INTERNAL
        if (clean) storage.roots().forEach { installer.delete(pack, it.dir, alsoInstalled = true) }
        // A half download stays where it is, also when the user has chosen another place since.
        val useTier = if (!clean && old != null && old.bytesDownloaded > 0 && storage.dir(old.storageTier) != null) old.storageTier else tier
        dao.save(newRow(pack).copy(state = PackState.QUEUED, storageTier = useTier, bytesDownloaded = if (clean) 0 else old?.bytesDownloaded ?: 0))
        enqueue(pack, ExistingWorkPolicy.KEEP, needsNetwork = !isComplete(pack, useTier))
    }

    suspend fun downloadAll(ids: List<String>) = ids.forEach { id ->
        if (dao.find(id)?.state != PackState.COMPLETED) download(id)
    }

    /** Stops the job and deletes what had been downloaded. */
    suspend fun cancel(packId: String) = alone(packId) { stop(packId) }

    private suspend fun stop(packId: String) {
        workManager.cancelUniqueWork(workName(packId))
        workManager.getWorkInfosForUniqueWorkFlow(workName(packId)).first { infos -> infos.all { it.state.isFinished } }
        val pack = find(packId) ?: return
        val row = dao.find(packId) ?: return
        if (row.state == PackState.COMPLETED) return // it was faster than the finger
        storage.dir(row.storageTier)?.let { installer.delete(pack, it, alsoInstalled = false) }
        dao.save(newRow(pack).copy(state = PackState.CANCELLED, storageTier = row.storageTier))
    }

    suspend fun delete(packId: String) = alone(packId) {
        if (isActive(packId)) stop(packId)
        find(packId)?.let { pack ->
            // The row goes first, so that nobody opens a file that is being deleted.
            if (packId.startsWith(CUSTOM)) dao.delete(packId) else dao.save(newRow(pack))
            storage.roots().forEach { installer.delete(pack, it.dir, alsoInstalled = true) }
        }
    }

    /** Wi-Fi only on or off also counts for jobs that are waiting for a network now. */
    suspend fun setWifiOnly(wifiOnly: Boolean) {
        storage.setWifiOnly(wifiOnly)
        dao.all().filter { it.state == PackState.QUEUED }.forEach { row ->
            find(row.packId)?.let { enqueue(it, ExistingWorkPolicy.REPLACE, needsNetwork = true) }
        }
    }

    suspend fun markCompletionSeen(packId: String) = dao.markCompletionSeen(packId)

    /** Copies a file the user picked. The worker finds out which pack it is. */
    suspend fun importFile(uri: Uri) {
        val request = OneTimeWorkRequestBuilder<PackImportWorker>().setInputData(workDataOf(PackImportWorker.URI to uri.toString())).build()
        workManager.enqueueUniqueWork(IMPORT, ExistingWorkPolicy.KEEP, request)
    }

    fun clearImportStatus() { importState.value = null }

    /**
     * Compares the database with the storage and trusts the storage. Finished files get their last step, damaged
     * packs get a repair button, and left-overs go. Runs quickly at every start, and with [deep] from the
     * "Self-Heal & Verify All" button, which reads every byte.
     */
    suspend fun selfHeal(deep: Boolean): HealReport = withContext(Dispatchers.IO) {
        val roots = storage.roots()
        val known = catalog.packs + dao.all().filter { it.packId.startsWith(CUSTOM) }.map { it.toCustomPack() }
        val results = known.associateWith { pack -> alone(pack.id) { heal(pack, roots, deep) } }
        val keep = known.map { it.id }.toSet() + IMPORT
        HealReport(
            ready = results.values.count { it == Healed.READY },
            finishing = results.values.count { it == Healed.FINISHING },
            damaged = results.filterValues { it == Healed.DAMAGED }.keys.map { it.name },
            freedBytes = roots.sumOf { installer.removeOrphans(it.dir, keep) },
        )
    }

    private enum class Healed { READY, FINISHING, DAMAGED, NOTHING }

    private suspend fun heal(pack: AssetPack, roots: List<StorageRoot>, deep: Boolean): Healed {
        val old = dao.find(pack.id)
        val jobs = jobs(pack.id).filter { !it.state.isFinished }
        if (jobs.isNotEmpty()) {
            // The app was killed during a download, and WorkManager has not started it again yet.
            if (jobs.none { it.state == WorkInfo.State.RUNNING } && old != null) dao.save(old.copy(state = PackState.QUEUED, bytesPerSecond = 0))
            return Healed.NOTHING
        }
        val fresh = newRow(pack).copy(storageTier = old?.storageTier ?: StorageTier.INTERNAL)
        val found = roots.map { it to installer.inspect(pack, it.dir, deep) }

        found.firstNotNullOfOrNull { (root, disk) -> (disk as? PackOnDisk.Ready)?.let { root to it } }?.let { (root, disk) ->
            dao.save(finishedRow(pack, root.tier, disk.dir, disk.installed, seen = old?.state == PackState.COMPLETED && old.completionSeen))
            return Healed.READY
        }
        found.firstNotNullOfOrNull { (root, disk) -> (disk as? PackOnDisk.Damaged)?.let { root to it } }?.let { (root, disk) ->
            dao.save(fresh.copy(state = PackState.FAILED_CORRUPT_ARCHIVE, storageTier = root.tier, errorMessage = "damaged: ${disk.files.take(3).joinToString()}"))
            return Healed.DAMAGED
        }
        val (root, partBytes) = found.map { (root, disk) -> root to (disk as PackOnDisk.Absent).partBytes }.maxByOrNull { it.second } ?: return Healed.NOTHING
        when {
            partBytes > 0 && partBytes == pack.bytes -> {
                dao.save(fresh.copy(state = PackState.QUEUED, storageTier = root.tier, bytesDownloaded = partBytes))
                enqueue(pack, ExistingWorkPolicy.KEEP, needsNetwork = false)
                return Healed.FINISHING
            }
            partBytes > 0 -> dao.save(
                fresh.copy(
                    state = if (old != null && old.state.isFailed) old.state else PackState.FAILED_NETWORK, storageTier = root.tier,
                    bytesDownloaded = partBytes, errorMessage = old?.errorMessage ?: "interrupted",
                ),
            )
            old != null && (old.state.isFailed || old.state == PackState.CANCELLED) -> Unit // keeps its message
            // Also for a pack on a memory card that is out: it cannot be used now, and comes back with the card.
            else -> dao.save(fresh)
        }
        return Healed.NOTHING
    }

    internal suspend fun startImported(pack: AssetPack, tier: StorageTier, file: File) = alone(pack.id) {
        if (isActive(pack.id)) stop(pack.id)
        installer.adoptFile(pack, file.parentFile!!, file)
        dao.save(newRow(pack).copy(state = PackState.QUEUED, storageTier = tier, bytesDownloaded = pack.bytes))
        enqueue(pack, ExistingWorkPolicy.REPLACE, needsNetwork = false)
    }

    private fun isComplete(pack: AssetPack, tier: StorageTier): Boolean =
        pack.bytes > 0 && storage.dir(tier)?.let { File(it, "${pack.id}.part").length() } == pack.bytes

    private suspend fun jobs(packId: String): List<WorkInfo> = workManager.getWorkInfosForUniqueWorkFlow(workName(packId)).first()

    private suspend fun isActive(packId: String): Boolean = jobs(packId).any { !it.state.isFinished }

    private fun enqueue(pack: AssetPack, policy: ExistingWorkPolicy, needsNetwork: Boolean) {
        val network = when {
            !needsNetwork -> NetworkType.NOT_REQUIRED
            storage.settings.value.wifiOnly -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }
        val request = OneTimeWorkRequestBuilder<AssetPackDownloadWorker>()
            .setInputData(workDataOf(AssetPackDownloadWorker.PACK_ID to pack.id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        workManager.enqueueUniqueWork(workName(pack.id), policy, request)
    }

    companion object {
        /** Ids of models that the user brought along. */
        const val CUSTOM = "custom-"
        internal const val IMPORT = "import"
        internal const val IMPORT_URL = "import:"

        fun workName(packId: String) = "pack:$packId"

        internal fun newRow(pack: AssetPack) = AssetPackRow(
            packId = pack.id, displayName = pack.name, category = pack.category.name, version = pack.version,
            downloadUrl = pack.url, expectedSha256 = pack.sha256, expectedBytes = pack.bytes, updatedAt = System.currentTimeMillis(),
        )

        internal fun finishedRow(pack: AssetPack, tier: StorageTier, dir: File, installed: InstalledPack, seen: Boolean) = newRow(pack).copy(
            state = PackState.COMPLETED, percent = 100, bytesDownloaded = pack.bytes, storageTier = tier,
            localDirPath = dir.path, verifiedAt = installed.installedAt, completionSeen = seen,
        )

        private fun AssetPackRow.toCustomPack() = AssetPack(
            id = packId, name = displayName, category = PackCategory.LLM, version = version, url = downloadUrl, sha256 = expectedSha256,
            bytes = expectedBytes, format = PackFormat.SINGLE_FILE, license = "", fileName = downloadUrl.removePrefix(IMPORT_URL).substringAfterLast('/'),
        )
    }
}
