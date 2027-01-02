package com.assessforge.proedge.core.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import id.psychotez.access.Access
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Choices that are not results. The backup rules of the app name this file. */
class AppSettings private constructor(private val store: DataStore<Preferences>) {
    constructor(file: File) : this(PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { file })
    constructor(context: Context) : this(File(context.filesDir, "datastore/settings.preferences_pb"))

    /**
     * @property started whether the first steps are done
     * @property reminder minutes after midnight on the phone's own clock, or null for no reminder
     * @property checkLater the day on which the offer of a Check was put off
     * @property suggested the last day on which another tier was suggested
     * @property toldFreeze the last missed day that the person was told about
     * @property widgetOffered the offer of a widget was answered, whatever the answer
     * @property savedAt when the last backup file was written, or 0
     * @property saveLater the day on which the advice to write a backup file was put off
     * @property historyBack Android has put the answers of another phone here, and the person has not seen that yet
     * @property crashSeen the time of the last error that the person has heard about
     * @property placementLater the person does not want the first measurement now
     */
    data class Values(
        val started: Boolean, val reminder: Int?, val checkLater: String?, val suggested: String?, val toldFreeze: String?, val placementLater: Boolean, internal val derived: String?, val lastOpened: String?, val widgetOffered: Boolean,
        val access: Access = Access(), val savedAt: Long = 0, val saveLater: String? = null, val historyBack: Boolean = false, val crashSeen: Long = 0,
    )
    val values: Flow<Values> = store.data.map { p ->
        Values(p[STARTED] == true, p[REMINDER]?.takeIf { it >= 0 }, p[CHECK_LATER], p[SUGGESTED], p[TOLD_FREEZE], p[PLACEMENT_LATER] == true, p[DERIVED], p[LAST_OPENED], p[WIDGET_OFFERED] == true, access(p), p[SAVED_AT] ?: 0, p[SAVE_LATER], p[HISTORY_BACK] == true, p[CRASH_SEEN] ?: 0)
    }.distinctUntilChanged()
    suspend fun now() = values.first()

    suspend fun started() { store.edit { it[STARTED] = true } }
    suspend fun reminder(minutes: Int?) = choose { it[REMINDER] = minutes ?: -1 }
    suspend fun checkLater(day: String) { store.edit { it[CHECK_LATER] = day } }
    suspend fun suggested(day: String) { store.edit { it[SUGGESTED] = day } }
    suspend fun toldFreeze(day: String) { store.edit { it[TOLD_FREEZE] = day } }
    suspend fun placementLater(later: Boolean) = choose { it[PLACEMENT_LATER] = later }
    suspend fun opened(day: String) { if (now().lastOpened != day) store.edit { it[LAST_OPENED] = day } }
    suspend fun widgetOffered() { store.edit { it[WIDGET_OFFERED] = true } }
    suspend fun saved(at: Long) { store.edit { it[SAVED_AT] = at; it.remove(SAVE_LATER) } }
    suspend fun saveLater(day: String) { store.edit { it[SAVE_LATER] = day } }

    suspend fun crashSeen(at: Long) { store.edit { it[CRASH_SEEN] = at } }
    suspend fun historyBack(news: Boolean) { store.edit { it[HISTORY_BACK] = news } }

    val access: Flow<Access> = values.map { it.access }.distinctUntilChanged()
    suspend fun access(change: (Access) -> Access) = choose {
        val new = change(access(it))
        it[EASY] = new.easyReading; it[BLACK] = new.black; it[LEFT] = new.leftHanded; it[MORE_TIME] = new.moreTime; it[VIBRATION] = new.vibration; it[TONES] = new.tones
        new.calm.let { c -> if (c == null) it.remove(CALM) else it[CALM] = c }; new.focus.let { f -> if (f == null) it.remove(FOCUS) else it[FOCUS] = f }
    }
    private fun access(p: Preferences) = Access(p[EASY] == true, p[BLACK] != false, p[CALM], p[FOCUS], p[LEFT] == true, p[MORE_TIME]?.takeIf { it in Access.TIMES } ?: 1.0, p[VIBRATION] != false, p[TONES] != false)
    /** A choice of the person. Its time decides which one stays when a backup brings another. */
    private suspend fun choose(edit: (MutablePreferences) -> Unit) { store.edit { edit(it); it[CHANGED_AT] = System.currentTimeMillis() } }

    /** Choices that a backup file holds, as texts by name, and the time of the last one. What only makes sense on this phone is missing. */
    suspend fun forBackup(): Pair<Map<String, String>, Long> { val p = store.data.first(); return TRAVEL.mapNotNull { k -> p[k]?.let { k.name to it.toString() } }.toMap() to (p[CHANGED_AT] ?: 0) }
    /** Takes the choices of a backup file when they are newer than those here. Returns whether it did. */
    suspend fun fromBackup(values: Map<String, String>, changedAt: Long): Boolean {
        var taken = false
        store.edit { p ->
            if (changedAt <= (p[CHANGED_AT] ?: 0)) return@edit; taken = true; p[CHANGED_AT] = changedAt
            fun put(key: Preferences.Key<Boolean>) { val v = values[key.name]?.toBooleanStrictOrNull(); if (v == null) p.remove(key) else p[key] = v }
            for (key in listOf(PLACEMENT_LATER, EASY, BLACK, CALM, FOCUS, LEFT, VIBRATION, TONES)) put(key); values[REMINDER.name]?.toIntOrNull()?.takeIf { it in -1..1439 }?.let { p[REMINDER] = it }; values[MORE_TIME.name]?.toDoubleOrNull()?.takeIf { it in Access.TIMES }?.let { p[MORE_TIME] = it }
        }
        return taken
    }
    internal suspend fun derived(mark: String) { store.edit { it[DERIVED] = mark } }
    /** Everything that follows from the log is worked out again at the next start, for example after a backup was read. */
    suspend fun forgetDerived() { store.edit { it.remove(DERIVED) } }

    private companion object {
        val STARTED = booleanPreferencesKey("started"); val REMINDER = intPreferencesKey("reminder"); val CHECK_LATER = stringPreferencesKey("check_later"); val SUGGESTED = stringPreferencesKey("suggested")
        val TOLD_FREEZE = stringPreferencesKey("told_freeze"); val PLACEMENT_LATER = booleanPreferencesKey("placement_later"); val DERIVED = stringPreferencesKey("derived"); val LAST_OPENED = stringPreferencesKey("last_opened")
        val WIDGET_OFFERED = booleanPreferencesKey("widget_offered"); val CHANGED_AT = longPreferencesKey("changed_at"); val SAVED_AT = longPreferencesKey("saved_at"); val SAVE_LATER = stringPreferencesKey("save_later"); val HISTORY_BACK = booleanPreferencesKey("history_back"); val CRASH_SEEN = longPreferencesKey("crash_seen")
        val EASY = booleanPreferencesKey("easy_reading"); val BLACK = booleanPreferencesKey("black"); val CALM = booleanPreferencesKey("calm"); val FOCUS = booleanPreferencesKey("focus"); val LEFT = booleanPreferencesKey("left_handed")
        val MORE_TIME = doublePreferencesKey("more_time"); val VIBRATION = booleanPreferencesKey("vibration"); val TONES = booleanPreferencesKey("tones")
        val TRAVEL: List<Preferences.Key<*>> = listOf(REMINDER, PLACEMENT_LATER, EASY, BLACK, CALM, FOCUS, LEFT, MORE_TIME, VIBRATION, TONES)
    }
}
