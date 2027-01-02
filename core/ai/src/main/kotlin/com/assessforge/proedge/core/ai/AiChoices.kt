package com.assessforge.proedge.core.ai

import android.content.Context
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiModels
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * How fast a model file works on this phone, and whether its texts passed the two tries.
 * @property good how many of the two tries passed the checks. Null: not tried yet
 */
@Serializable data class PhoneFacts(val loadMs: Long = 0, val readPerSecond: Double = 0.0, val writePerSecond: Double = 0.0, val good: Int? = null)
/** @property sorted how many of the five pairs came out the right way round */
@Serializable data class RaterFacts(val sorted: Int, val of: Int, val at: Long) { val passed get() = sorted == of }

/**
 * What the user has chosen about models. Keys are not part of it.
 *
 * @property places where a task runs, when it is not the phone
 * @property models the chosen text model of each provider
 * @property live the spoken interview with Gemini, which Google still calls a preview
 * @property billingRead the notice about costs was read. Before that no key can be saved
 * @property privacyRead the notice about what is sent was read for these places
 * @property geminiPaid the user says that the key belongs to a project with billing. The app cannot check it
 */
@Serializable data class AiChoices(
    val places: Map<AiTask, AiPlace> = emptyMap(), val phoneModel: String? = null, val home: String? = null, val homeModel: String? = null, val models: Map<AiPlace, String> = emptyMap(), val live: Boolean = false, val liveModel: String? = null,
    val billingRead: Boolean = false, val privacyRead: Set<AiPlace> = emptySet(), val geminiPaid: Boolean = false, val monthlyUsd: Double = 2.0, val phone: Map<String, PhoneFacts> = emptyMap(), val raters: Map<String, RaterFacts> = emptyMap(),
) {
    /** The phone does what it can. The other two tasks have no place until the user gives them one. */
    fun place(task: AiTask): AiPlace? = places[task]?.takeIf { it in task.places } ?: AiPlace.PHONE.takeIf { task.onPhone }
}

/** Lies outside every backup, because the address at home and the speed belong to this phone. */
class AiSettings(private val file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "ai.preferences_pb"))
    private val store = PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { file }
    val choices: Flow<AiChoices> = store.data.map { read(it[ALL]) }.distinctUntilChanged()
    suspend fun now() = choices.first()
    suspend fun change(act: (AiChoices) -> AiChoices) { store.edit { it[ALL] = json.encodeToString(AiChoices.serializer(), act(read(it[ALL]))) } }

    private fun read(text: String?): AiChoices = try { text?.let { json.decodeFromString(AiChoices.serializer(), it) } ?: AiChoices() } catch (_: SerializationException) { AiChoices() } catch (_: IllegalArgumentException) { AiChoices() }
    private companion object { val ALL = stringPreferencesKey("choices"); val json = Json { ignoreUnknownKeys = true; coerceInputValues = true } }
}

/** The user's copy of `ai_models.json`, with addresses, names and prices. */
class ModelList(private val file: File) {
    private val mutableNow = MutableStateFlow(AiModels.shipped); val now: StateFlow<AiModels> = mutableNow.asStateFlow()

    /** Puts the file there on the first start, and reads it afterwards. A file that cannot be read gives way to the one that came with the app. */
    suspend fun load() = withContext(Dispatchers.IO) {
        val own = try { if (file.isFile) AiModels.read(file.readText()) else null } catch (_: IOException) { null }
        // A newer app knows newer models. Changes of the user are kept, as long as they made any.
        if (own != null && (own.checkedOn >= AiModels.shipped.checkedOn || own.edited)) mutableNow.value = own else write(AiModels.shipped)
    }
    suspend fun save(list: AiModels) = withContext(Dispatchers.IO) { write(list.copy(edited = true)) }
    suspend fun reset() = withContext(Dispatchers.IO) { write(AiModels.shipped) }
    private fun write(list: AiModels) {
        mutableNow.value = list
        try { file.parentFile?.mkdirs(); file.writeText(list.write()) } catch (error: IOException) { Log.w("ModelList", "not saved: ${error::class.simpleName}") }
    }
    fun model(c: AiChoices, place: AiPlace, live: Boolean = false): AiModel? = (if (live) c.liveModel else c.models[place])?.let { id -> now.value.of(place, live).find { it.id == id } } ?: now.value.default(place, live)
}
