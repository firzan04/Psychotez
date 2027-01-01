package com.assessforge.proedge.core.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.ai.AiAsk
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask
import id.psychotez.content.model.Lang
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

enum class JobKind { TRY_OUT, RATER_CHECK, PREPARE }
/** What a model does in the background. [id] is the pack or the place. */
data class JobNow(val kind: JobKind, val id: String, val done: Int, val of: Int)

/** Long work for a model: trying out a file, the rater check, and explanations that are written while the phone is charging. */
@Singleton
class ModelJobs @Inject constructor(@param:ApplicationContext private val context: Context, private val desk: AiDesk, private val phone: PhoneModel) {
    private val mutableNow = MutableStateFlow<JobNow?>(null); val now: StateFlow<JobNow?> = mutableNow.asStateFlow()
    private val file = File(context.noBackupFilesDir, "ai_waiting.json"); private val lock = Mutex(); private val mutableWaiting = MutableStateFlow(0)
    /** How many explanations are still to be written. */
    val waiting: StateFlow<Int> = mutableWaiting.asStateFlow()

    fun tryOut(packId: String, lang: Lang) = start(JobKind.TRY_OUT, packId, lang)
    fun checkRater(place: AiPlace) = start(JobKind.RATER_CHECK, place.name, Lang.EN)
    private fun start(kind: JobKind, id: String, lang: Lang) { mutableNow.value = JobNow(kind, id, 0, 0); WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<ModelWorker>().setInputData(workDataOf(KIND to kind.name, ID to id, LANG to lang.name)).build()) }
    fun stop() { WorkManager.getInstance(context).cancelUniqueWork(WORK); mutableNow.value = null }

    /** Writes the explanations for these mistakes as soon as the phone hangs on the charger. Only for the model on the phone, the others take seconds. */
    suspend fun prepare(asks: List<AiAsk>) { lock.withLock { val all = (read() + asks).distinctBy { it.id(AiPlace.PHONE, "") }.takeLast(MOST); write(all) }; enqueuePrepare(ExistingWorkPolicy.KEEP) }
    private fun enqueuePrepare(policy: ExistingWorkPolicy) { WorkManager.getInstance(context).enqueueUniqueWork(WORK_PREPARE, policy, OneTimeWorkRequestBuilder<ModelWorker>().setInputData(workDataOf(KIND to JobKind.PREPARE.name)).setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build()) }
    suspend fun forget() { lock.withLock { write(emptyList()) }; WorkManager.getInstance(context).cancelUniqueWork(WORK_PREPARE) }
    suspend fun look() = lock.withLock { mutableWaiting.value = read().size }

    private suspend fun read(): List<AiAsk> = withContext(Dispatchers.IO) { try { if (file.isFile) json.decodeFromString(ASKS, file.readText()) else emptyList() } catch (_: IOException) { emptyList() } catch (_: SerializationException) { emptyList() } }
    private suspend fun write(all: List<AiAsk>) = withContext(Dispatchers.IO) { if (all.isEmpty()) file.delete() else file.writeText(json.encodeToString(ASKS, all)); mutableWaiting.value = all.size }

    internal suspend fun work(kind: JobKind, id: String, lang: Lang, show: (JobNow) -> Unit) {
        fun tell(done: Int, of: Int) { val n = JobNow(kind, id, done, of); mutableNow.value = n; show(n) }
        try {
            when (kind) {
                JobKind.TRY_OUT -> phone.installed.first().find { it.pack.id == id }?.let { pack -> desk.tryOut(pack, lang) { tell(it, PhoneModel.TRIES) } }
                JobKind.RATER_CHECK -> desk.checkRater(AiPlace.valueOf(id), ::tell)
                JobKind.PREPARE -> prepared(::tell)
            }
        } finally { mutableNow.value = null }
    }

    /** One after the other, for nine minutes at most. Android ends a job soon after that, so the rest gets a job of its own. */
    private suspend fun prepared(tell: (Int, Int) -> Unit) {
        val from = System.nanoTime(); val all = lock.withLock { read() }; var left = all; var done = 0
        for (ask in all) {
            if (desk.choices.first().place(AiTask.EXPLAIN) != AiPlace.PHONE) { lock.withLock { write(emptyList()) }; return }
            if (System.nanoTime() - from > NINE_MINUTES) { enqueuePrepare(ExistingWorkPolicy.APPEND_OR_REPLACE); return }
            tell(done, all.size); var end: AiEvent? = null; desk.ask(ask).collect { end = it }
            // Somebody uses the camera or a voice. The next time the phone charges there is another try.
            if ((end as? AiEvent.Failed)?.why == AiFailure.BUSY) { enqueuePrepare(ExistingWorkPolicy.APPEND_OR_REPLACE); return }
            done++; left = left - ask; lock.withLock { write(read().filter { it != ask }) }
        }
    }

    internal companion object { const val WORK = "model"; const val WORK_PREPARE = "model_prepare"; const val KIND = "kind"; const val ID = "id"; const val LANG = "lang"; private const val MOST = 60; private const val NINE_MINUTES = 9 * 60_000_000_000L; private val json = Json { ignoreUnknownKeys = true }; private val ASKS = ListSerializer(AiAsk.serializer()) }
}

@HiltWorker
class ModelWorker @AssistedInject constructor(@Assisted context: Context, @Assisted parameters: WorkerParameters, private val jobs: ModelJobs) : CoroutineWorker(context, parameters) {
    private val kind get() = JobKind.valueOf(checkNotNull(inputData.getString(ModelJobs.KIND)))
    override suspend fun getForegroundInfo(): ForegroundInfo = info(null)

    override suspend fun doWork(): Result {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.ai_channel), NotificationManager.IMPORTANCE_LOW))
        // Work that the user started goes on when the app is left. What waits for the charger works quietly.
        if (kind != JobKind.PREPARE) try { setForeground(info(null)) } catch (error: IllegalStateException) { Log.i("ModelJobs", "no foreground service: ${error::class.simpleName}") }
        jobs.work(kind, inputData.getString(ModelJobs.ID).orEmpty(), inputData.getString(ModelJobs.LANG)?.let(Lang::valueOf) ?: Lang.EN) { now -> if (kind != JobKind.PREPARE && canNotify()) manager.notify(NOTIFICATION, notification(now)) }
        return Result.success()
    }

    private fun canNotify() = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(applicationContext, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    private val texts: Context get() = ContextCompat.getContextForLanguage(applicationContext)
    private fun info(now: JobNow?) = ForegroundInfo(NOTIFICATION, notification(now), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    private fun notification(now: JobNow?): Notification = NotificationCompat.Builder(texts, CHANNEL).setSmallIcon(R.drawable.ai_ic_notification)
        .setContentTitle(texts.getString(if (kind == JobKind.RATER_CHECK) R.string.ai_job_rater else R.string.ai_job_try)).setProgress(now?.of ?: 0, now?.done ?: 0, now == null || now.of == 0).setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let { PendingIntent.getActivity(applicationContext, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }).build()

    private companion object { const val CHANNEL = "assessforge_model"; const val NOTIFICATION = 0x1a92 }
}
