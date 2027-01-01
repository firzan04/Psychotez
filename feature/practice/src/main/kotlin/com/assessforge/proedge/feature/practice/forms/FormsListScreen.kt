package com.assessforge.proedge.feature.practice.forms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.feature.practice.langOf
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.forms.FormSystem
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class FormsListModel @Inject constructor(private val content: PracticeContent, private val drafts: FormDrafts) : ViewModel() {
    data class State(val systems: List<FormSystem> = emptyList(), val saved: Set<String> = emptySet())
    private val mutableState = MutableStateFlow(State()); val state = mutableState.asStateFlow()
    fun refresh() { viewModelScope.launch { mutableState.value = State(withContext(Dispatchers.IO) { content.forms }, drafts.saved()) } }
    fun forget(id: String) { viewModelScope.launch { drafts.forget(id); refresh() } }
}

/** @param onOpen the second value says whether to begin with what was saved */
@Composable
fun FormsListScreen(onBack: () -> Unit, onOpen: (String, Boolean) -> Unit, onCv: () -> Unit, model: FormsListModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val lang = langOf(); var forget by remember { mutableStateOf<String?>(null) }; LaunchedEffect(Unit) { model.refresh() }
    forget?.let { id -> AskDialog(tr(R.string.forms_forget_title), tr(R.string.forms_forget_text), tr(R.string.forms_forget), onDismiss = { forget = null }) { model.forget(id); forget = null } }
    ScreenFrame(tr(R.string.packs_forms), onBack) { modifier -> CardList(modifier) {
        item(key = "note") { Muted(tr(R.string.forms_note)) }
        item(key = "cv") { InfoCard(onClick = onCv) { CardTitle(tr(R.string.cv_title)); Muted(tr(R.string.cv_text)) } }
        for (s in state.systems) item(key = s.id) { InfoCard {
            CardTitle(tr(R.string.forms_style, s.style)); Words("${s.job.title.of(lang)}, ${s.job.company}", weight = FontWeight.SemiBold); Words(s.teaches.of(lang)); Muted(tr(R.string.forms_pages, s.pages.size))
            MainButton(tr(R.string.forms_start), Modifier.fillMaxWidth()) { onOpen(s.id, false) }
            if (s.id in state.saved) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.forms_open_saved), Modifier.weight(1f)) { onOpen(s.id, true) }; SideButton(tr(R.string.forms_forget), Modifier.weight(1f)) { forget = s.id } }
        } }
    } }
}
