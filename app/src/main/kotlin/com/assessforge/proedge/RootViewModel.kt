package com.assessforge.proedge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.engine.Reminders
import com.assessforge.proedge.ui.SkillName
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.imports.Catalogue
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RootViewModel @Inject constructor(settings: AppSettings, catalogue: Catalogue, reminders: Reminders) : ViewModel() {
    /** Whether the first steps are done, or null while nobody knows. */
    val started = settings.values.map<AppSettings.Values, Boolean?> { it.started }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val skills: Map<String, SkillName> = catalogue.skills.associate { it.id to SkillName(it.titleId, it.titleEn) }
    init { viewModelScope.launch { reminders.clear(); reminders.plan(fresh = false) } }
}
