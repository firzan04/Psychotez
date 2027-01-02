package com.assessforge.proedge.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.backup.Held
import com.assessforge.proedge.core.backup.Holding
import com.assessforge.proedge.core.backup.Holdings
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.label
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class DataModel @Inject constructor(private val holdings: Holdings) : ViewModel() {
    private val mutable = MutableStateFlow<List<Holding>?>(null); val state = mutable.asStateFlow()
    private val mutableBusy = MutableStateFlow<Held?>(null); val busy = mutableBusy.asStateFlow()
    private val mutableGone = MutableStateFlow<Held?>(null); val gone = mutableGone.asStateFlow()
    fun look() { viewModelScope.launch { mutable.value = holdings.look() } }
    fun delete(what: Held) {
        if (mutableBusy.value != null) return; mutableBusy.value = what; mutableGone.value = null
        viewModelScope.launch { withContext(NonCancellable) { try { holdings.delete(what); mutableGone.value = what } finally { mutable.value = holdings.look(); mutableBusy.value = null } } }
    }
}

/** Everything that the app keeps, with its size, and a button for each to get rid of it. */
@Composable
fun DataScreen(go: SettingsNavigation, model: DataModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val busy by model.busy.collectAsStateWithLifecycle(); val gone by model.gone.collectAsStateWithLifecycle(); var ask by rememberSaveable { mutableStateOf<Held?>(null) }
    LifecycleResumeEffect(Unit) { model.look(); onPauseOrDispose { } }
    ScreenFrame(tr(R.string.data_title), go::back) { modifier ->
        val all = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "text") { Muted(tr(R.string.data_text)) }
            for (h in all) item(key = h.what.name) { InfoCard {
                CardTitle(tr(h.what.label)); Muted(tr(h.what.text))
                Words(listOfNotNull(if (h.count == 0) tr(R.string.data_none) else trCount(h.what.counted, h.count, number(h.count)), h.bytes?.takeIf { h.count > 0 && it > 0 }?.let { fileSize(it) }).joinToString(" · "))
                if (gone == h.what) StatusLine(UiR.drawable.ic_tick, tr(R.string.data_deleted), App.colors.good, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (busy == h.what) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (ask == h.what) Ask(tr(h.what.ask), go::backup.takeIf { h.what == Held.PRACTICE }, { ask = null }) { ask = null; model.delete(h.what) }
                else if (h.count > 0) tr(R.string.data_delete, tr(h.what.label)).toString().let { name -> SideButton(tr(UiR.string.delete), Modifier.fillMaxWidth().semantics { contentDescription = name }, enabled = busy == null) { ask = h.what } }
            } }
            item(key = "all") { InfoCard(border = App.colors.warn) {
                CardTitle(tr(Held.EVERYTHING.label)); Muted(tr(Held.EVERYTHING.text))
                if (ask == Held.EVERYTHING) Ask(tr(Held.EVERYTHING.ask), go::backup, { ask = null }) { ask = null; model.delete(Held.EVERYTHING) } else SideButton(tr(R.string.data_all_button), Modifier.fillMaxWidth(), enabled = busy == null) { ask = Held.EVERYTHING }
            } }
            item(key = "google") { InfoCard { CardTitle(tr(R.string.data_google)); Muted(tr(R.string.data_google_text)) } }
        }
    }
}

/** The question stands in the card, so that what it is about stays in sight. */
@Composable
private fun Ask(question: CharSequence, onBackup: (() -> Unit)?, onNo: () -> Unit, onYes: () -> Unit) = Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    StatusLine(UiR.drawable.ic_warning, question, App.colors.warn)
    if (onBackup != null) MainButton(tr(R.string.data_backup_first), Modifier.fillMaxWidth(), onClick = onBackup)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.data_yes), onClick = onYes); SideButton(tr(UiR.string.not_now), onClick = onNo) }
}

private val Held.label get() = when (this) { Held.PRACTICE -> R.string.data_practice; Held.PERSONALITY -> R.string.data_personality; Held.VIDEOS -> R.string.data_videos; Held.TRANSCRIPTS -> R.string.data_transcripts; Held.FORMS -> R.string.data_forms; Held.BOOKS -> R.string.data_books; Held.PACKS -> R.string.data_packs; Held.KEYS -> R.string.data_keys; Held.EVERYTHING -> R.string.data_all }
private val Held.text get() = when (this) { Held.PRACTICE -> R.string.data_practice_text; Held.PERSONALITY -> R.string.data_personality_text; Held.VIDEOS -> R.string.data_videos_text; Held.TRANSCRIPTS -> R.string.data_transcripts_text; Held.FORMS -> R.string.data_forms_text; Held.BOOKS -> R.string.data_books_text; Held.PACKS -> R.string.data_packs_text; Held.KEYS -> R.string.data_keys_text; Held.EVERYTHING -> R.string.data_all_text }
private val Held.ask get() = when (this) { Held.PRACTICE -> R.string.data_practice_ask; Held.BOOKS -> R.string.data_books_ask; Held.PACKS -> R.string.data_packs_ask; Held.EVERYTHING -> R.string.data_all_ask; else -> R.string.data_ask }
private val Held.counted get() = when (this) { Held.PRACTICE -> R.plurals.data_answers; Held.PERSONALITY -> R.plurals.data_questionnaires; Held.VIDEOS -> R.plurals.data_recordings; Held.TRANSCRIPTS -> R.plurals.data_texts; Held.FORMS -> R.plurals.data_forms_count; Held.BOOKS -> R.plurals.data_books_count; Held.PACKS -> R.plurals.data_packs_count; else -> R.plurals.data_keys_count }
