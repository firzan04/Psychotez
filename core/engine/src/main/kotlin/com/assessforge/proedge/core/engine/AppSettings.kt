package com.assessforge.proedge.core.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Choices that are not results. The backup rules of the app name this file. */
class AppSettings internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { File(context.filesDir, "datastore/settings.preferences_pb") })

    /**
     * @property started whether the first steps are done
     * @property reminder minutes after midnight on the phone's own clock, or null for no reminder
     * @property checkLater the day on which the offer of a Check was put off
     * @property suggested the last day on which another tier was suggested
     * @property toldFreeze the last missed day that the person was told about
     * @property widgetOffered the offer of a widget was answered, whatever the answer
     * @property placementLater the person does not want the first measurement now
     */
    data class Values(
        val started: Boolean, val reminder: Int?, val checkLater: String?, val suggested: String?, val toldFreeze: String?, val placementLater: Boolean, internal val derived: String?, val lastOpened: String?, val widgetOffered: Boolean,
    )
    val values: Flow<Values> = store.data.map { p ->
        Values(p[STARTED] == true, p[REMINDER]?.takeIf { it >= 0 }, p[CHECK_LATER], p[SUGGESTED], p[TOLD_FREEZE], p[PLACEMENT_LATER] == true, p[DERIVED], p[LAST_OPENED], p[WIDGET_OFFERED] == true)
    }.distinctUntilChanged()
    suspend fun now() = values.first()

    suspend fun started() { store.edit { it[STARTED] = true } }
    suspend fun reminder(minutes: Int?) { store.edit { it[REMINDER] = minutes ?: -1 } }
    suspend fun checkLater(day: String) { store.edit { it[CHECK_LATER] = day } }
    suspend fun suggested(day: String) { store.edit { it[SUGGESTED] = day } }
    suspend fun toldFreeze(day: String) { store.edit { it[TOLD_FREEZE] = day } }
    suspend fun placementLater(later: Boolean) { store.edit { it[PLACEMENT_LATER] = later } }
    suspend fun opened(day: String) { if (now().lastOpened != day) store.edit { it[LAST_OPENED] = day } }
    suspend fun widgetOffered() { store.edit { it[WIDGET_OFFERED] = true } }
    internal suspend fun derived(mark: String) { store.edit { it[DERIVED] = mark } }
    /** Everything that follows from the log is worked out again at the next start, for example after a backup was read. */
    suspend fun forgetDerived() { store.edit { it.remove(DERIVED) } }

    private companion object {
        val STARTED = booleanPreferencesKey("started"); val REMINDER = intPreferencesKey("reminder"); val CHECK_LATER = stringPreferencesKey("check_later"); val SUGGESTED = stringPreferencesKey("suggested")
        val TOLD_FREEZE = stringPreferencesKey("told_freeze"); val PLACEMENT_LATER = booleanPreferencesKey("placement_later"); val DERIVED = stringPreferencesKey("derived"); val LAST_OPENED = stringPreferencesKey("last_opened")
        val WIDGET_OFFERED = booleanPreferencesKey("widget_offered")
    }
}
