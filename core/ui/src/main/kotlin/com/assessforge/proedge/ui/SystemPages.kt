package com.assessforge.proedge.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri

/** Opens pages of the phone's settings. Phones without the wanted page get the app's own info page. */
object SystemPages {
    val isXiaomi: Boolean = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }

    fun notifications(context: Context) = open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))

    @SuppressLint("BatteryLife") // long downloads on MIUI are the reason for this request
    fun battery(context: Context) = open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()))

    fun xiaomiPermissions(context: Context) = open(context, Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName))

    fun display(context: Context) = open(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))

    fun speechEngines(context: Context) = open(context, Intent("com.android.settings.TTS_SETTINGS"))

    private fun open(context: Context, intent: Intent) {
        val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
        for (candidate in listOf(intent, appInfo)) {
            try {
                context.startActivity(candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // try the next one
            } catch (_: SecurityException) {
                // some MIUI versions protect the page
            }
        }
    }
}
