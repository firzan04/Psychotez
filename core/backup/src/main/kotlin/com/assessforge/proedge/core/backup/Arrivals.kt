package com.assessforge.proedge.core.backup

import android.content.Context
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.db.ReviewStore
import id.psychotez.progress.ProgressDatabase
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something that the Today page should say once. */
enum class News {
    /** The app was stopped by an error. */ CRASH,
    /** Android has brought the answers of another phone. */ BACK,
    /** Soon the history is too big for Android's own copy. */ GROWING,
}

/** Looks after the history when the app starts: whether it came from another phone, and whether it needs a file of its own. */
class Arrivals @Inject constructor(
    @param:ApplicationContext private val context: Context, private val progress: ProgressDatabase, private val engine: EngineStore, private val review: ReviewStore, private val sheets: SheetImporter, private val reminders: Reminders, private val clock: SessionClock, private val crash: CrashBook,
) {
    private val settings get() = engine.settings

    /** @param newPhone there were answers when the app started, but none of the files that no backup holds */
    suspend fun atStart(newPhone: Boolean) = withContext(Dispatchers.IO) {
        if (newPhone && progress.engine().lastSeq() != null) { engine.replaceLog { }; sheets.bringBack(); settings.historyBack(true); reminders.plan(fresh = true) }
        // Decisions from before there was a second copy of them.
        review.rememberOldDecisions(); sheets.remember()
    }

    suspend fun news(): News? = withContext(Dispatchers.IO) {
        val s = settings.now(); val stopped = crash.at; if (stopped != null && stopped > s.crashSeen) return@withContext News.CRASH; if (s.historyBack) return@withContext News.BACK
        val file = context.getDatabasePath(ProgressDatabase.FILE); if (file.length() + File(file.path + "-wal").length() < MUCH) return@withContext null
        val now = Instant.ofEpochMilli(clock.wall()); if (s.savedAt > now.minus(FRESH_DAYS, ChronoUnit.DAYS).toEpochMilli()) return@withContext null
        val today = now.atZone(ZoneOffset.UTC).toLocalDate(); News.GROWING.takeIf { s.saveLater?.let { ChronoUnit.DAYS.between(LocalDate.parse(it), today) < LATER_DAYS } != true }
    }
    suspend fun seen(news: News) { when (news) { News.CRASH -> settings.crashSeen(crash.at ?: 0); News.BACK -> settings.historyBack(false); News.GROWING -> settings.saveLater(Instant.ofEpochMilli(clock.wall()).atZone(ZoneOffset.UTC).toLocalDate().toString()) } }

    private companion object { const val MUCH = 20_000_000L; const val FRESH_DAYS = 30L; const val LATER_DAYS = 7L }
}
