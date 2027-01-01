package com.assessforge.proedge.core.importer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Works through the queue of imports, one after the other, also while the app is closed. */
@HiltWorker
class ImportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val library: LibraryRepository,
    private val runner: ImportRunner,
) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo = info(library.running.value)

    override suspend fun doWork(): Result {
        createChannel()
        try {
            setForeground(info(null))
        } catch (error: IllegalStateException) { // Android allows it only while the app is open
            Log.i(TAG, "no foreground service: ${error::class.simpleName}")
        }
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        try {
            var previous = -1L; var told = 0L; var step: ImportStep? = null
            while (true) {
                val job = library.nextJob() ?: break
                if (job.id == previous) break // never the same one again and again
                previous = job.id
                runner.run(job, library.takePassword(job.id), cancelled = { library.isCancelled(job.id) }) { progress ->
                    library.show(progress)
                    // The screen of the app may move all the time. A notification keeps the whole phone busy, so it follows more slowly.
                    val time = System.nanoTime(); if ((time - told > NOTIFY_EVERY_NANOS || progress.step != step) && canNotify()) { told = time; step = progress.step; manager.notify(NOTIFICATION, notification(progress)) }
                }
                Log.i(TAG, "job ${job.id} ended")
            }
        } finally {
            library.show(null)
        }
        return Result.success()
    }

    private fun canNotify() = android.os.Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(applicationContext, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Read again each time, because the user may switch the language while an import runs. */
    private val texts: Context get() = ContextCompat.getContextForLanguage(applicationContext)

    private fun createChannel() = applicationContext.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.import_channel), NotificationManager.IMPORTANCE_LOW))

    private fun info(progress: ImportProgress?) = ForegroundInfo(NOTIFICATION, notification(progress), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun notification(progress: ImportProgress?): Notification = NotificationCompat.Builder(texts, CHANNEL)
        .setSmallIcon(R.drawable.import_ic_notification)
        .setContentTitle(progress?.name ?: texts.getString(R.string.import_starting))
        .setContentText(progress?.let { if (it.step == ImportStep.READING) texts.getString(R.string.import_pages, it.done, it.total) else texts.getString(R.string.import_starting) })
        .setProgress(progress?.total ?: 0, progress?.done ?: 0, progress == null || progress.step != ImportStep.READING)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let {
            PendingIntent.getActivity(applicationContext, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        })
        .apply { if (progress != null) addAction(0, texts.getString(R.string.import_stop), ImportStopReceiver.intent(applicationContext, progress.jobId)) }
        .build()

    private companion object {
        const val TAG = "Import"
        const val CHANNEL = "assessforge_import"
        const val NOTIFICATION = 0x1a90
        const val NOTIFY_EVERY_NANOS = 2_000_000_000L
    }
}

/** The Stop button of the notification. Stopping the worker would only start it again later. */
@AndroidEntryPoint
class ImportStopReceiver : BroadcastReceiver() {
    @Inject lateinit var library: LibraryRepository

    override fun onReceive(context: Context, intent: Intent) = library.cancel(intent.getLongExtra(JOB, 0))

    companion object {
        private const val JOB = "job"
        internal fun intent(context: Context, jobId: Long): PendingIntent = PendingIntent.getBroadcast(
            context, jobId.toInt(), Intent(context, ImportStopReceiver::class.java).putExtra(JOB, jobId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
