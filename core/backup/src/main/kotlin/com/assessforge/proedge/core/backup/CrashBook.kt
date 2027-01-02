package com.assessforge.proedge.core.backup

import android.content.Context
import android.os.Build
import id.psychotez.crash.crashText
import java.io.File
import java.time.Instant

/** Keeps the last error that stopped the app, on this phone. It leaves only as a file that the user saves. */
class CrashBook(private val file: File, private val version: String) {
    constructor(context: Context) : this(context.noBackupFilesDir.resolve("crash.txt"), context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty())

    /** From now on an error is written down before Android closes the app. */
    fun watch() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> try { write(thread.name, error) } catch (_: Throwable) { } finally { before?.uncaughtException(thread, error) } }
    }
    internal fun write(thread: String, error: Throwable) =
        file.writeText(crashText(error, listOf("Time" to Instant.now().toString(), "App" to version, "Android" to "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})", "Phone" to "${Build.MANUFACTURER} ${Build.MODEL}", "Thread" to thread)))

    fun read(): String? = file.takeIf { it.isFile }?.readText()
    val at: Long? get() = file.lastModified().takeIf { it > 0 }
    fun forget() { file.delete() }
}
