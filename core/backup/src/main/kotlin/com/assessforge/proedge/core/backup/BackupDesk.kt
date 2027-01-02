package com.assessforge.proedge.core.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.backup.BackupRefusal
import id.psychotez.backup.Manifest
import id.psychotez.backup.RestoreReport
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the page with the backup shows. */
sealed interface DeskWork {
    data class Busy(val saving: Boolean) : DeskWork
    data class Saved(val name: String, val manifest: Manifest) : DeskWork
    /** The place did not take the file, or gave back something else than was written. */
    data object NotSaved : DeskWork
    data class Restored(val report: RestoreReport, val createdAt: String) : DeskWork
    /** @property why null when the file cannot be opened at all */
    data class Refused(val why: BackupRefusal?) : DeskWork
}

/** Writes and reads backup files for the page with the two buttons. It goes on when the page is closed. */
@Singleton
class BackupDesk @Inject constructor(@param:ApplicationContext private val context: Context, private val store: BackupStore, private val settings: AppSettings, private val reminders: Reminders, private val clock: SessionClock) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow<DeskWork?>(null); val work: StateFlow<DeskWork?> = mutable.asStateFlow()
    fun seen() { mutable.value = mutable.value as? DeskWork.Busy }

    fun save(to: Uri, includes: Manifest.Includes) = start(saving = true) {
        try {
            val manifest = (context.contentResolver.openOutputStream(to, "w") ?: throw FileNotFoundException("the file does not open")).use { store.write(it, includes) }
            // Only a file that was read back from its place counts.
            val wrong = open(to).use { store.check(it) }; if (wrong != null) throw IOException("read back as $wrong")
            settings.saved(clock.wall()); DeskWork.Saved(name(to), manifest)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "backup not written: ${error::class.simpleName}"); runCatching { DocumentsContract.deleteDocument(context.contentResolver, to) }; DeskWork.NotSaved
        }
    }

    fun restore(from: Uri) = start(saving = false) {
        try {
            when (val r = open(from).use { file -> store.read(file) { old -> ContextCompat.getContextForLanguage(context).getString(R.string.backup_was_number, old) } }) {
                is Restored.Refused -> DeskWork.Refused(r.why)
                is Restored.Done -> { reminders.plan(fresh = true); DeskWork.Restored(r.report, r.createdAt) }
            }
        } catch (error: IOException) { Log.w(TAG, "backup not read: ${error::class.simpleName}"); DeskWork.Refused(null) } catch (error: SecurityException) { Log.w(TAG, "backup not read: ${error::class.simpleName}"); DeskWork.Refused(null) }
    }

    private fun start(saving: Boolean, act: suspend () -> DeskWork) {
        synchronized(this) { if (mutable.value is DeskWork.Busy) return; mutable.value = DeskWork.Busy(saving) }
        scope.launch { var end: DeskWork = if (saving) DeskWork.NotSaved else DeskWork.Refused(null); try { end = act() } finally { mutable.value = end } }
    }
    private fun open(uri: Uri): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("the file does not open")
    private fun name(uri: Uri): String = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull().orEmpty()

    private companion object { const val TAG = "Backup" }
}
