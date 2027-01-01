package com.assessforge.proedge.core.session

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** Time that nobody can change in the settings. It starts again at zero when the phone starts, so [bootCount] goes with it. */
interface SessionClock {
    /** Milliseconds since the phone was started, also while it slept. */
    fun elapsed(): Long
    fun wall(): Long
    val bootCount: Int
}

internal class PhoneClock(private val context: Context) : SessionClock {
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun wall() = System.currentTimeMillis()
    override val bootCount get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}
