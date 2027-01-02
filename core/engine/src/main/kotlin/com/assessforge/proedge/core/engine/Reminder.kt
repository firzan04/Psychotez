package com.assessforge.proedge.core.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.assessforge.proedge.core.session.SessionClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** One quiet reminder a day, around the time that the person chose. Android may bring it later. */
class Reminders @Inject constructor(@param:ApplicationContext private val context: Context, private val engine: EngineStore, private val clock: SessionClock) {
    private val manager = NotificationManagerCompat.from(context)

    /** @param fresh the time was changed, so the old appointment goes */
    suspend fun plan(fresh: Boolean) {
        val work = WorkManager.getInstance(context); val minutes = engine.settings.now().reminder ?: return work.cancelUniqueWork(WORK).let { }
        work.enqueueUniqueWork(WORK, if (fresh) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request(minutes))
    }
    /** The next one, asked for by the one that is at work now. */
    internal suspend fun again() { engine.settings.now().reminder?.let { WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request(it)) } }
    private fun request(minutes: Int) = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(untilNext(minutes, Instant.ofEpochMilli(clock.wall()), ZoneId.systemDefault()).toMillis(), TimeUnit.MILLISECONDS).build()

    /** Nothing on a rest day, after a finished plan, and when the app has not been used for a while: then it would only annoy. */
    suspend fun isWanted(): Boolean {
        val s = engine.settings.now(); if (s.reminder == null || !s.started) return false; val today = engine.today.first()
        return !today.rest && today.reached == null && s.lastOpened?.let { ChronoUnit.DAYS.between(LocalDate.parse(it), today.day) < QUIET_AFTER } == true
    }
    fun canShow() = allowed() && manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    @SuppressLint("MissingPermission") // checked in canShow()
    fun show() {
        val texts = ContextCompat.getContextForLanguage(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.engine_channel_reminder), NotificationManager.IMPORTANCE_DEFAULT)); if (!canShow()) return
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        manager.notify(ID, NotificationCompat.Builder(texts, CHANNEL).setSmallIcon(R.drawable.engine_ic_reminder).setContentTitle(texts.getString(R.string.engine_reminder)).setContentIntent(open).setAutoCancel(true).build())
    }
    /** The plan is done or the app is open, so the reminder has nothing left to say. */
    fun clear() = manager.cancel(ID)
    private fun allowed() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val WORK = "daily-reminder"; const val CHANNEL = "assessforge_reminder"; const val USUAL = 19 * 60; private const val ID = 7_301; private const val QUIET_AFTER = 5L
        /** How long it is until [minutes] after midnight on the clock of the phone. A time that has just passed means tomorrow. */
        fun untilNext(minutes: Int, now: Instant, zone: ZoneId): Duration {
            val time = LocalTime.of(minutes / 60, minutes % 60); val here = now.atZone(zone); val today = here.toLocalDate().atTime(time).atZone(zone)
            return Duration.between(now, if (today.toInstant() > now.plusSeconds(60)) today else here.toLocalDate().plusDays(1).atTime(time).atZone(zone))
        }
    }
}

@HiltWorker
class ReminderWorker @AssistedInject constructor(@Assisted context: Context, @Assisted parameters: WorkerParameters, private val reminders: Reminders) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        try { if (reminders.isWanted()) reminders.show() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Reminder", "no reminder today", e) }
        reminders.again(); return Result.success()
    }
}
