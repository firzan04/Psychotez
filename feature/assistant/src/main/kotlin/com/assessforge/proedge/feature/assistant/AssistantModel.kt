package com.assessforge.proedge.feature.assistant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.ai.AiChoices
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.AiSettings
import com.assessforge.proedge.core.ai.AiTrouble
import com.assessforge.proedge.core.ai.JobNow
import com.assessforge.proedge.core.ai.KeySafe
import com.assessforge.proedge.core.ai.ModelJobs
import com.assessforge.proedge.core.ai.ModelList
import com.assessforge.proedge.core.ai.PhoneModel
import com.assessforge.proedge.core.ai.Readiness
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.database.AiUsageRow
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiModels
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiProviderInfo
import id.psychotez.ai.AiTask
import id.psychotez.ai.HomeAddress
import id.psychotez.ai.provider
import id.psychotez.content.model.Lang
import java.io.IOException
import java.security.GeneralSecurityException
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the page with all choices shows. */
data class AssistantState(val choices: AiChoices, val installed: List<ReadyPack>, val chosen: String?, val keys: Map<AiPlace, String>, val ready: Map<AiTask, Readiness>, val models: AiModels, val spent: List<AiUsageRow>, val kept: Int)

@HiltViewModel
class AssistantModel @Inject constructor(private val settings: AiSettings, private val desk: AiDesk, private val keys: KeySafe, private val phone: PhoneModel, private val list: ModelList, private val jobs: ModelJobs) : ViewModel() {
    private val ready: Flow<Map<AiTask, Readiness>> = combine(AiTask.entries.map { t -> desk.readiness(t).map { t to it } }) { it.toMap() }
    private class Money(val spent: List<AiUsageRow>, val kept: Int)
    val state: StateFlow<AssistantState?> = combine(settings.choices, phone.installed, keys.places, ready, combine(list.now, desk.spending(), desk.kept) { m, s, k -> m to Money(s, k) }) { c, packs, held, r, (models, money) ->
        AssistantState(c, packs, phone.chosen(c)?.pack?.id, held.associateWith { keys.ending(it).orEmpty() }, r, models, money.spent, money.kept)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val job: StateFlow<JobNow?> = jobs.now

    private fun change(act: (AiChoices) -> AiChoices) { viewModelScope.launch { settings.change(act) } }
    fun place(task: AiTask, place: AiPlace?) = change { c -> c.copy(places = if (place == null) c.places - task else c.places + (task to place)) }
    fun phoneModel(id: String) = change { it.copy(phoneModel = id) }
    fun usable(p: ReadyPack, c: AiChoices) = phone.usable(p, c)
    fun tryOut(id: String, lang: Lang) = jobs.tryOut(id, lang)
    fun checkRater(place: AiPlace) = jobs.checkRater(place)
    fun stop() = jobs.stop()
    fun limit(usd: Double) = change { it.copy(monthlyUsd = usd) }
    fun dropTexts() { viewModelScope.launch { desk.dropAll() } }
}

/** What came of trying a line. */
sealed interface Tried { data object Running : Tried; data class Failed(val why: AiFailure) : Tried; data class Fine(val names: List<String>, val seconds: Double? = null) : Tried }

/** The key for one provider. The key itself only passes through here on its way into the safe. */
@HiltViewModel
class KeyModel @Inject constructor(saved: SavedStateHandle, private val settings: AiSettings, private val desk: AiDesk, private val keys: KeySafe, private val list: ModelList) : ViewModel() {
    val place = AiPlace.valueOf(checkNotNull(saved["place"]))
    data class State(val choices: AiChoices, val ending: String?, val models: List<AiModel>, val live: List<AiModel>, val now: AiModel?, val liveNow: AiModel?)
    val state = combine(settings.choices, keys.places, list.now) { c, held, m -> State(c, if (place in held) keys.ending(place) else null, m.of(place), m.of(place, live = true), list.model(c, place), list.model(c, place, live = true)) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val mutableTried = MutableStateFlow<Tried?>(null); val tried = mutableTried.asStateFlow()
    private val mutableUnsaved = MutableStateFlow(false)
    /** The Keystore of the phone refused. */
    val unsaved = mutableUnsaved.asStateFlow()

    fun accept() { viewModelScope.launch { settings.change { it.copy(billingRead = true, privacyRead = it.privacyRead + place) } } }
    fun paid(on: Boolean) { viewModelScope.launch { settings.change { it.copy(geminiPaid = on, live = it.live && on) } } }
    fun live(on: Boolean) { viewModelScope.launch { settings.change { it.copy(live = on) } } }
    fun use(m: AiModel) { viewModelScope.launch { settings.change { if (m.live) it.copy(liveModel = m.id) else it.copy(models = it.models + (place to m.id)) } } }
    fun save(key: String) { viewModelScope.launch {
        mutableUnsaved.value = false
        try { keys.save(place, key); test() } catch (_: IOException) { mutableUnsaved.value = true } catch (_: GeneralSecurityException) { mutableUnsaved.value = true } catch (_: IllegalStateException) { mutableUnsaved.value = true }
    } }
    fun test() { viewModelScope.launch { mutableTried.value = Tried.Running; mutableTried.value = desk.names(place).tried() } }
    fun delete() { viewModelScope.launch { mutableTried.value = null; keys.delete(place) } }
}
private fun Result<List<String>>.tried(): Tried = fold({ Tried.Fine(it) }, { Tried.Failed((it as? AiTrouble)?.why ?: AiFailure.BROKEN) })

/** A computer in the same network. */
@HiltViewModel
class HomePcModel @Inject constructor(private val settings: AiSettings, private val desk: AiDesk, private val jobs: ModelJobs) : ViewModel() {
    val choices = settings.choices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null); val job = jobs.now
    private val mutableTried = MutableStateFlow<Tried?>(null); val tried = mutableTried.asStateFlow()
    fun find(address: String) { viewModelScope.launch {
        mutableTried.value = Tried.Running; val r = desk.homeNames(address).tried(); mutableTried.value = r
        if (r is Tried.Fine) settings.change { c -> val a = HomeAddress.read(address).toString(); c.copy(home = a, homeModel = c.homeModel?.takeIf { it in r.names } ?: r.names.singleOrNull()) }
    } }
    fun use(model: String, lang: Lang) { viewModelScope.launch {
        settings.change { it.copy(homeModel = model) }; val names = (mutableTried.value as? Tried.Fine)?.names.orEmpty(); val address = settings.now().home ?: return@launch; mutableTried.value = Tried.Running
        mutableTried.value = desk.tryHome(address, model, lang).fold({ Tried.Fine(names, it) }, { Tried.Failed((it as? AiTrouble)?.why ?: AiFailure.BROKEN) })
    } }
    fun checkRater() = jobs.checkRater(AiPlace.HOME)
    fun stop() = jobs.stop()
    /** Kinds of work that ran there go back to the phone. */
    fun forget() { viewModelScope.launch { mutableTried.value = null; settings.change { c -> c.copy(home = null, homeModel = null, places = c.places.filterValues { it != AiPlace.HOME }) } } }
}

/** The list of models, addresses and prices, which the user can correct without waiting for a new version of the app. */
@HiltViewModel
class ModelListModel @Inject constructor(private val list: ModelList, private val desk: AiDesk, private val keys: KeySafe) : ViewModel() {
    val now = list.now; private val mutableKnown = MutableStateFlow<Map<AiPlace, Tried>>(emptyMap()); val known = mutableKnown.asStateFlow(); val held = keys.places.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    private fun change(act: (AiModels) -> AiModels) { viewModelScope.launch { list.save(act(list.now.value)) } }
    fun save(old: String?, m: AiModel) = change { l -> l.copy(models = if (old == null) l.models.filter { it.id != m.id } + m else l.models.map { if (it.id == old) m else it }.distinctBy { it.id }) }
    fun remove(id: String) = change { l -> l.copy(models = l.models.filter { it.id != id }.ifEmpty { l.models }) }
    fun address(place: AiPlace, base: String) = change { l -> val p = place.provider!!; l.copy(providers = l.providers + (p to (l.providers[p] ?: AiProviderInfo("", "")).copy(base = base.trim().trimEnd('/')))) }
    fun reset() { viewModelScope.launch { list.reset() } }
    fun ask(place: AiPlace) { viewModelScope.launch { mutableKnown.update { it + (place to Tried.Running) }; val r = desk.names(place).tried(); mutableKnown.update { it + (place to r) } } }
}
