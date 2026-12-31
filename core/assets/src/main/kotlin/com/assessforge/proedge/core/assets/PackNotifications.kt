package com.assessforge.proedge.core.assets

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.assessforge.proedge.core.database.PackState
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The quiet notification during a download and the loud one at the end. They have separate ids and channels. */
@Singleton
class PackNotifications @Inject constructor(@param:ApplicationContext private val appContext: Context) {
    private val manager = NotificationManagerCompat.from(appContext)

    /** Read again each time, because the user may switch the language while a download runs. */
    private val context: Context get() = ContextCompat.getContextForLanguage(appContext)

    /** Also renames the channels after a change of language. */
    fun createChannels() {
        val system = appContext.getSystemService(NotificationManager::class.java)
        system.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.assets_channel_progress), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_DONE, context.getString(R.string.assets_channel_done), NotificationManager.IMPORTANCE_HIGH).apply {
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 80, 90, 80)
                },
            ),
        )
    }

    /** False when the user would not see the "ready" notification. The app then shows a banner instead. */
    fun canTellWhenDone(): Boolean = allowed() && manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL_DONE)?.importance != NotificationManager.IMPORTANCE_NONE

    fun foregroundInfo(pack: AssetPack, progress: PackProgress, cancel: PendingIntent): ForegroundInfo = foreground(
        progressKey(pack),
        base(CHANNEL_PROGRESS)
            .setContentTitle(context.getString(R.string.assets_downloading, pack.name))
            .setContentText(describe(progress))
            .setProgress(100, progress.percent, progress.state == PackState.QUEUED || (progress.state == PackState.DOWNLOADING_BYTES && progress.totalBytes == null))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, context.getString(R.string.assets_cancel), cancel)
            .build(),
    )

    fun importInfo(cancel: PendingIntent): ForegroundInfo = foreground(
        "progress:import",
        base(CHANNEL_PROGRESS)
            .setContentTitle(context.getString(R.string.assets_importing))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.assets_cancel), cancel)
            .build(),
    )

    /**
     * Needed when Android did not allow a foreground service. Otherwise the service takes its notification away itself,
     * but a job that ends within a second can overtake it, so the second look comes a little later.
     */
    fun removeProgress(pack: AssetPack) {
        val id = progressKey(pack).hashCode()
        manager.cancel(id)
        Handler(Looper.getMainLooper()).postDelayed({ manager.cancel(id) }, SECOND_LOOK_MILLIS)
    }

    private fun progressKey(pack: AssetPack) = "progress:${pack.id}"

    fun update(info: ForegroundInfo) = post(info.notificationId, info.notification)

    fun showDone(pack: AssetPack) = post(
        "done:${pack.id}".hashCode(),
        base(CHANNEL_DONE)
            .setContentTitle(context.getString(R.string.assets_done_title, pack.name))
            .setContentText(context.getString(R.string.assets_done_text, pack.name))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.assets_done_text, pack.name)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .build(),
    )

    fun showFailed(pack: AssetPack) = post(
        "done:${pack.id}".hashCode(),
        base(CHANNEL_DONE)
            .setContentTitle(context.getString(R.string.assets_failed_title, pack.name))
            .setContentText(context.getString(R.string.assets_failed_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build(),
    )

    fun describe(progress: PackProgress): String {
        val received = Formatter.formatShortFileSize(context, progress.receivedBytes)
        val total = progress.totalBytes?.let { Formatter.formatShortFileSize(context, it) }
        return when (progress.state) {
            PackState.DOWNLOADING_BYTES -> listOfNotNull(
                if (total == null) received else context.getString(R.string.assets_bytes_of, received, total),
                progress.bytesPerSecond.takeIf { it > 0 }?.let { context.getString(R.string.assets_per_second, Formatter.formatShortFileSize(context, it)) },
            ).joinToString(" · ")
            PackState.VERIFYING_SHA256 -> context.getString(R.string.assets_step_verifying)
            PackState.EXTRACTING_ARCHIVE -> context.getString(R.string.assets_step_unpacking)
            PackState.VALIDATING_MANIFEST_AND_MODELS, PackState.COMMITTING_ATOMIC_RENAME -> context.getString(R.string.assets_step_checking)
            else -> context.getString(R.string.assets_step_connecting)
        }
    }

    private fun base(channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.assets_ic_notification)
        .setContentIntent(
            appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.let {
                PendingIntent.getActivity(appContext, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            },
        )

    private fun foreground(key: String, notification: Notification) =
        ForegroundInfo(key.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun allowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked in allowed()
    private fun post(id: Int, notification: Notification) {
        if (allowed()) manager.notify(id, notification)
    }

    companion object {
        private const val SECOND_LOOK_MILLIS = 1_500L
        const val CHANNEL_PROGRESS = "assessforge_download_progress"
        const val CHANNEL_DONE = "assessforge_download_done"
    }
}
