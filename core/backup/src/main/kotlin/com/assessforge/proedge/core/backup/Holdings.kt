package com.assessforge.proedge.core.backup

import android.app.ActivityManager
import android.content.Context
import androidx.room3.PooledConnection
import androidx.room3.RoomDatabase
import androidx.room3.immediateTransaction
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.KeySafe
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.core.media.MediaFiles
import com.assessforge.proedge.core.media.Transcripts
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.ai.AiPlace
import id.psychotez.content.db.ContentDatabase
import id.psychotez.progress.ProgressDatabase
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Kinds of data that can be deleted on their own. */
enum class Held { PRACTICE, PERSONALITY, VIDEOS, TRANSCRIPTS, FORMS, BOOKS, PACKS, KEYS, EVERYTHING }
/** @property count answers, questionnaires, recordings, texts, forms, books, packs or keys. @property bytes null when the size means nothing */
data class Holding(val what: Held, val count: Int, val bytes: Long?)

/** What the app keeps on this phone, and how to get rid of it. */
class Holdings @Inject constructor(
    @param:ApplicationContext private val context: Context, private val progress: ProgressDatabase, private val content: ContentDatabase, private val engine: EngineStore, private val media: MediaFiles, private val transcripts: Transcripts,
    private val library: LibraryRepository, private val packs: AssetPackRepository, private val keys: KeySafe, private val desk: AiDesk,
) {
    private val forms get() = context.filesDir.resolve("forms")

    suspend fun look(): List<Holding> = withContext(Dispatchers.IO) {
        val inside = context.noBackupFilesDir; val recordings = media.all.first(); val installed = packs.packs.first().filter { it.row.localDirPath != null || it.row.bytesDownloaded > 0 }
        val drafts = forms.listFiles().orEmpty(); val books = content.library().banks().first().count { it.id != DemoSet.BANK && !it.id.startsWith("demo") } + content.library().books().first().size
        progress.useReaderConnection { c ->
            listOf(
                Holding(Held.PRACTICE, c.number("SELECT COUNT(*) FROM item WHERE openedMs >= 0").toInt(), fileSize(context.getDatabasePath(ProgressDatabase.FILE))),
                Holding(Held.PERSONALITY, c.number("SELECT COUNT(*) FROM personality_attempt").toInt(), null), Holding(Held.VIDEOS, recordings.size, recordings.sumOf { File(it.path).length() }),
                Holding(Held.TRANSCRIPTS, c.number("SELECT COUNT(*) FROM interview_take WHERE transcriptState = 'DONE'").toInt(), null), Holding(Held.FORMS, drafts.count { it.extension == "json" }, null),
                Holding(Held.BOOKS, books, fileSize(inside.resolve("content.db")) + folderSize(inside.resolve("sources")) + folderSize(inside.resolve("pictures"))),
                Holding(Held.PACKS, installed.size, installed.sumOf { s -> s.row.localDirPath?.let { folderSize(File(it)) } ?: s.row.bytesDownloaded }), Holding(Held.KEYS, keys.places.first().size, null),
            )
        }
    }

    suspend fun delete(what: Held): Unit = withContext(Dispatchers.IO) {
        when (what) {
            Held.PRACTICE -> { engine.replaceLog { progress.useWriterConnection { c -> c.immediateTransaction { for (t in PRACTICE) usePrepared("DELETE FROM `$t`") { it.step() } } } }; desk.dropAll() }
            Held.PERSONALITY -> { progress.personality().dropAll(); progress.personality().dropFormats() }
            Held.VIDEOS -> media.all.first().forEach { media.delete(it.mediaId) }
            Held.TRANSCRIPTS -> { transcripts.forgetAll(); progress.interview().takes().first().forEach { desk.drop(it.takeId) } }
            Held.FORMS -> forms.deleteRecursively().let { }
            Held.BOOKS -> { content.library().banks().first().filter { it.id != DemoSet.BANK && !it.id.startsWith("demo") }.forEach { library.removeBank(it.id) }; content.library().books().first().forEach { library.removeBook(it.sha256) } }
            Held.PACKS -> packs.packs.first().filter { it.row.localDirPath != null || it.row.bytesDownloaded > 0 }.forEach { packs.delete(it.pack.id) }
            Held.KEYS -> AiPlace.entries.filter { it.cloud }.forEach { keys.delete(it) }
            // Android empties the app and closes it, as its own button in the settings does.
            Held.EVERYTHING -> context.getSystemService(ActivityManager::class.java).clearApplicationUserData().let { }
        }
        // A database only marks deleted rows as free. Written anew, the file no longer holds them.
        when (what) { Held.PRACTICE, Held.PERSONALITY, Held.TRANSCRIPTS -> progress.writeAnew(); Held.BOOKS -> content.writeAnew(); else -> Unit }
    }

    private suspend fun RoomDatabase.writeAnew() = useWriterConnection { c -> for (sql in listOf("VACUUM", "PRAGMA wal_checkpoint(TRUNCATE)")) c.usePrepared(sql) { while (it.step()) Unit } }
    private suspend fun PooledConnection.number(sql: String): Long = usePrepared(sql) { it.step(); it.getLong(0) }
    private fun fileSize(f: File) = f.length() + File(f.path + "-wal").length()
    private fun folderSize(f: File): Long = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private companion object {
        /** Answers, results, plans, notes and what follows from them. Aims, test days, own packs and own keys stay. */
        val PRACTICE = listOf(
            "pack_run", "session", "run_counter", "attempt", "check_item", "check_session", "plan_slot", "day_plan", "skill_note", "format_practice", "external_result", "position_shift",
            "difficulty_ladder", "skill_state", "ability_state", "review_card", "day_log", "snapshot",
        )
    }
}
