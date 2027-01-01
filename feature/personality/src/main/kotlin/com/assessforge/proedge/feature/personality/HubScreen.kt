package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.personality.Career
import id.psychotez.personality.CareerState
import id.psychotez.personality.Instrument
import id.psychotez.progress.PracticeFormat
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HubModel @Inject constructor(private val store: PersonalityStore) : ViewModel() {
    data class State(val book: Map<Instrument, Book>, val open: Map<Instrument, Attempt>, val latest: Map<Instrument, Attempt>, val career: Career, val any: Boolean)
    val state = combine(store.book, store.attempts) { b, a -> State(b, a.filter { !it.finished }.associateBy { it.instrument }, store.latest(a), store.career(a), a.isNotEmpty()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun deleteAll() { viewModelScope.launch { store.deleteAll() } }
}

/** The ten questionnaires, what they say together, and two formats to practise. */
@Composable
fun PersonalityHubScreen(go: PersonalityNavigation, model: HubModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var ask by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(tr(R.string.per_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            val missing = s.book.values.all { it == Book.MISSING }; val other = !missing && s.book.values.any { it != Book.READY }
            if (missing || other) item(key = "book") { InfoCard(border = App.colors.accent) {
                CardTitle(tr(R.string.per_no_book)); Words(tr(if (missing) R.string.per_needs_book else R.string.per_other_book)); MainButton(tr(R.string.per_open_library), Modifier.fillMaxWidth(), onClick = go::library)
            } } else item(key = "pace") { Muted(tr(R.string.per_hub_pace)) }
            for (i in Instrument.entries) item(key = i.name) { Tile(i, s) { go.instrument(i) } }
            item(key = "career") { InfoCard {
                CardTitle(tr(R.string.per_career_title))
                if (s.career.state == CareerState.TOO_FEW) Words(tr(R.string.per_state_too_few, s.career.selfReports)) else MainButton(tr(R.string.per_career_open), Modifier.fillMaxWidth(), onClick = go::career)
            } }
            item(key = "formats") { SectionTitle(tr(R.string.per_formats_title)) }
            item(key = "formats-text") { Muted(tr(R.string.per_formats_text)) }
            for (f in PracticeFormat.entries) item(key = f.name) { InfoCard(onClick = { go.format(f) }) { Words(tr(f.label), weight = FontWeight.SemiBold); Muted(tr(R.string.per_format_style, f.style)) } }
            item(key = "private") { StatusLine(UiR.drawable.ic_check, tr(R.string.per_private_note), App.colors.inkSoft) }
            if (s.any) item(key = "delete") { SideButton(tr(R.string.per_delete_all), Modifier.fillMaxWidth()) { ask = true } }
        }
        if (ask) AskDialog(tr(R.string.per_delete_all_ask), tr(R.string.per_delete_all_text), tr(R.string.per_delete), onDismiss = { ask = false }) { ask = false; model.deleteAll() }
    }
}

internal val PracticeFormat.label get() = if (this == PracticeFormat.TALENTICS) R.string.per_format_talentics else R.string.per_format_sova
internal val PracticeFormat.style get() = if (this == PracticeFormat.TALENTICS) "Talentics" else "Sova"

@Composable
private fun Tile(i: Instrument, s: HubModel.State, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    val open = s.open[i]; val done = s.latest[i]; val doubtful = done?.score?.flags.orEmpty().isNotEmpty()
    Words(i.label(), weight = FontWeight.SemiBold); Muted(i.minutes())
    when {
        open != null -> StatusLine(UiR.drawable.ic_clock, tr(R.string.per_continue_state, open.answered, Instrument.ITEMS * open.sheets.size), App.colors.accent)
        done != null -> StatusLine(if (doubtful) UiR.drawable.ic_warning else UiR.drawable.ic_check, tr(if (doubtful) R.string.per_done_repeat else R.string.per_done, date(done.row.finishedAt ?: 0)), if (doubtful) App.colors.warn else App.colors.good)
        s.book[i] == Book.READY -> Muted(tr(R.string.per_new))
    }
}
internal val Attempt.answered get() = sheets.sumOf { it.answered }
