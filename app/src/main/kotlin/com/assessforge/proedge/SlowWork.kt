package com.assessforge.proedge

import android.os.StrictMode
import android.os.strictmode.Violation
import android.util.Log
import java.util.concurrent.Executor

/** In test builds: finds work with files or the network that our own code does on the main thread, where it would hold up the screen. */
object SlowWork {
    private val own = listOf("com.assessforge.", "id.psychotez.")
    /** What was found. The tests on a phone fail when there is anything. */
    val found = mutableListOf<Violation>()

    fun watch(where: Executor) = StrictMode.setThreadPolicy(
        StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyListener(where) { v ->
            // Android itself reads files on the main thread, too. Only our own code counts.
            val line = v.stackTrace.firstOrNull { frame -> own.any { frame.className.startsWith(it) } && !frame.className.startsWith(javaClass.name) } ?: return@penaltyListener
            Log.w("SlowWork", "${v.javaClass.simpleName} on the main thread: $line"); found += v
        }.build(),
    )
}
