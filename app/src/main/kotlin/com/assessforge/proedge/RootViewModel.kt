package com.assessforge.proedge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.feature.widget.WidgetTap
import com.assessforge.proedge.feature.widget.Widgets
import com.assessforge.proedge.ui.SkillName
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.imports.Catalogue
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RootViewModel @Inject constructor(settings: AppSettings, catalogue: Catalogue, reminders: Reminders, private val runs: RunStore, private val engine: EngineStore, private val widgets: Widgets) : ViewModel() {
    /** Whether the first steps are done, or null while nobody knows. */
    val started = settings.values.map<AppSettings.Values, Boolean?> { it.started }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** How this person wants the app to look and behave, or null while nobody knows. */
    val access = settings.access.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val skills: Map<String, SkillName> = catalogue.skills.associate { it.id to SkillName(it.titleId, it.titleEn) }
    init { viewModelScope.launch { reminders.clear(); reminders.plan(fresh = false) } }

    private val asked = MutableStateFlow<WidgetTap?>(null)
    /** A tap on a widget that nobody has looked at yet. */
    val tap: StateFlow<WidgetTap?> = asked
    private val found = MutableStateFlow<String?>(null)
    /** Where that tap leads. */
    val goal: StateFlow<String?> = found
    fun tapped(tap: WidgetTap?) { if (tap != null) asked.value = tap }
    /** @param busy somebody is in the middle of something, so nothing changes */
    fun answer(tap: WidgetTap, busy: Boolean) { asked.value = null; if (!busy) viewModelScope.launch { found.value = where(tap) } }
    fun arrived() { found.value = null }
    /** Where a tap leads. Open work comes first and stays as it is. Otherwise the tier changes by the rules of the engine, which never lose finished work. */
    private suspend fun where(tap: WidgetTap): String {
        if (tap == WidgetTap.TODAY) return Routes.TODAY
        runs.waiting()?.let { (runner, id) -> return Routes.run(runner, id) }
        val today = engine.today.first(); today.openCheck?.let { return Routes.check(null, placement = false, check = it.checkId) }
        tap.tier?.let { engine.chooseTier(it) }
        if (tap == WidgetTap.MORE) { if (today.plan.open.isNotEmpty()) return Routes.PACKS; engine.doMore() }
        return Routes.DAILY
    }
    fun sessionOver() = widgets.showSoon()
}
