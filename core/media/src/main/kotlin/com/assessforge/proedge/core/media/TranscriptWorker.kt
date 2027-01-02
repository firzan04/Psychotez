package com.assessforge.proedge.core.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.model.Lang
import id.psychotez.interview.Span
import id.psychotez.interview.Transcript
import id.psychotez.interview.answerFacts
import id.psychotez.interview.correct
import id.psychotez.progress.InterviewDao
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.TranscriptState
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

val InterviewJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** @property share from 0 to 1 */
data class Writing(val takeId: String, val share: Float)

/** Turns recorded answers into text in the background, one after the other. */
@Singleton
class Transcripts @Inject constructor(@param:ApplicationContext private val context: Context, private val dao: InterviewDao, private val media: MediaFiles, private val transcriber: Transcriber) {
    private val mutableNow = MutableStateFlow<Writing?>(null); val now: StateFlow<Writing?> = mutableNow.asStateFlow()
    private val tries = context.getSharedPreferences("speech_tries", Context.MODE_PRIVATE)
    val waiting: Flow<Int> = dao.toRead()

    /** Puts a take in the queue, also one that was read before, for example with a better pack. */
    suspend fun ask(takeId: String) {
        val take = dao.take(takeId).first() ?: return; tries.edit { remove(takeId) }
        dao.save(take.copy(transcriptState = TranscriptState.WAITING)); start()
    }
    fun start() { WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<TranscriptWorker>().build()) }

    /** Deletes every text. What was counted in it stays, and so do the recordings. */
    suspend fun forgetAll() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK).await()
        for (t in dao.takes().first()) if (t.transcriptJson != null || t.transcriptState != TranscriptState.NONE) dao.save(t.copy(transcriptJson = null, transcriptState = if (t.factsJson == null) TranscriptState.NONE else TranscriptState.FACTS))
    }

    /** Reads everything that waits. A take that ended the app three times is left alone, so that it cannot do it for ever. */
    suspend fun readAll(show: (Writing) -> Unit) {
        try {
            while (true) {
                val take = dao.nextToRead() ?: break; val n = tries.getInt(take.takeId, 0) + 1; tries.edit(commit = true) { putInt(take.takeId, n) }
                if (n > MOST_TRIES) { dao.save(take.copy(transcriptState = TranscriptState.FAILED)); continue }
                dao.save(take.copy(transcriptState = TranscriptState.RUNNING)); val done = read(take, show)
                // The person may have written a note in the meantime.
                dao.take(take.takeId).first()?.let { dao.save(it.copy(transcriptState = done.transcriptState, transcriptJson = done.transcriptJson, factsJson = done.factsJson)) }
                tries.edit { remove(take.takeId) }
            }
        } finally { mutableNow.value = null }
    }

    private suspend fun read(take: InterviewTakeRow, show: (Writing) -> Unit): InterviewTakeRow {
        val file = take.mediaId?.let { media.find(it) } ?: return take.copy(transcriptState = TranscriptState.FAILED); val run = dao.run(take.runId) ?: return take.copy(transcriptState = TranscriptState.FAILED)
        return try {
            val before = take.transcriptJson?.let { InterviewJson.decodeFromString(Transcript.serializer(), it) }; val lang = Lang.valueOf(run.language)
            val heard = transcriber.read(File(file.path), lang, words = before?.live != true) { share -> Writing(take.takeId, share).let { mutableNow.value = it; show(it) } }
            val rules = dao.words().first().mapNotNull { w -> w.replacement?.let { w.word to it } }.toMap()
            // A spoken conversation with a model brings its own words. Only their places in the recording are still missing.
            val said = if (before?.live == true) before.over(heard.speech, heard.lengthMs) else heard.transcript
            val text = said?.let { t -> t.copy(said = t.said.map { it.copy(text = correct(it.text, rules)) }, asked = before?.asked) }
            finish(take, text, text ?: Transcript(lang, "", emptyList(), heard.speech, before?.asked), heard.speech, heard.good, heard.lengthMs)
        } catch (error: IOException) {
            Log.w(TAG, "take not read: ${error.message}"); take.copy(transcriptState = TranscriptState.FAILED)
        } catch (error: IllegalStateException) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "take not read", error); take.copy(transcriptState = TranscriptState.FAILED)
        }
    }
    private fun finish(take: InterviewTakeRow, text: Transcript?, kept: Transcript, speech: List<Span>, good: Int?, lengthMs: Long): InterviewTakeRow {
        val limit = take.answerLimitMs
        return take.copy(
            transcriptState = if (text == null) TranscriptState.FACTS else TranscriptState.DONE,
            // Without text the places of the pauses are still worth keeping, for the marks on the time line.
            transcriptJson = InterviewJson.encodeToString(Transcript.serializer(), kept),
            factsJson = InterviewJson.encodeToString(id.psychotez.interview.AnswerFacts.serializer(), answerFacts(lengthMs, limit, text, speech, good)),
        )
    }

    private companion object { const val WORK = "transcripts"; const val MOST_TRIES = 3; const val TAG = "Transcripts" }
}

@HiltWorker
class TranscriptWorker @AssistedInject constructor(@Assisted context: Context, @Assisted parameters: WorkerParameters, private val transcripts: Transcripts) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo = info(null)

    override suspend fun doWork(): Result {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.media_channel), NotificationManager.IMPORTANCE_LOW))
        try { setForeground(info(null)) } catch (error: IllegalStateException) { Log.i("Transcripts", "no foreground service: ${error::class.simpleName}") } // Android allows it only while the app is open
        var shown = 0L
        transcripts.readAll { now -> val time = System.nanoTime(); if (time - shown > SHOW_EVERY_NANOS && canNotify()) { shown = time; manager.notify(NOTIFICATION, notification(now)) } }
        return Result.success()
    }

    private fun canNotify() = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(applicationContext, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    /** Read again each time, because the user may switch the language in the meantime. */
    private val texts: Context get() = ContextCompat.getContextForLanguage(applicationContext)
    private fun info(now: Writing?) = ForegroundInfo(NOTIFICATION, notification(now), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    private fun notification(now: Writing?): Notification = NotificationCompat.Builder(texts, CHANNEL)
        .setSmallIcon(R.drawable.media_ic_notification)
        .setContentTitle(texts.getString(R.string.media_writing))
        .setProgress(100, ((now?.share ?: 0f) * 100).toInt(), now == null)
        .setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let { PendingIntent.getActivity(applicationContext, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) })
        .build()

    private companion object { const val CHANNEL = "assessforge_transcripts"; const val NOTIFICATION = 0x1a91; const val SHOW_EVERY_NANOS = 500_000_000L }
}
