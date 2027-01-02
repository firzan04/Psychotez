package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.personality.Instrument
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class InstrumentModel @Inject constructor(saved: SavedStateHandle, store: PersonalityStore) : ViewModel() {
    val instrument = Instrument.of(checkNotNull(saved["instrument"]))
    data class State(val book: Book, val open: Attempt?, val done: List<Attempt>)
    val state = combine(store.book, store.attempts) { b, all -> val own = all.filter { it.instrument == instrument }; State(b.getValue(instrument), own.lastOrNull { !it.finished }, own.filter { it.score != null }.sortedByDescending { it.row.finishedAt }) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** What a questionnaire asks, and how to answer it. No target and no key is shown here. */
@Composable
fun InstrumentScreen(go: PersonalityNavigation, model: InstrumentModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val i = model.instrument
    ScreenFrame(i.label(), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            item(key = "how") { InfoCard {
                Words(tr(i.how)); if (i == Instrument.P4) Words(tr(R.string.per_p4_sheet2))
                if (i.selfReport) Words(tr(R.string.per_honest), weight = FontWeight.Medium)
                Muted(i.minutes()); Muted(tr(R.string.per_no_clock)); if (langOf() != Lang.EN) Muted(tr(R.string.per_english_items))
                when {
                    s.book == Book.READY -> MainButton(if (s.open != null) tr(R.string.per_continue_state, s.open.answered, Instrument.ITEMS * s.open.sheets.size) else tr(if (s.done.isEmpty()) R.string.per_start else R.string.per_repeat), Modifier.fillMaxWidth()) { go.answer(i) }
                    else -> { StatusLine(UiR.drawable.ic_warning, tr(if (s.book == Book.MISSING) R.string.per_needs_book else R.string.per_other_book), App.colors.warn); MainButton(tr(R.string.per_open_library), Modifier.fillMaxWidth(), onClick = go::library) }
                }
            } }
            if (s.done.isNotEmpty()) item(key = "earlier") { SectionTitle(tr(R.string.per_earlier)) }
            for (a in s.done) item(key = a.row.attemptId) { InfoCard(onClick = { go.profile(a.row.attemptId, false) }) { Words(date(a.row.finishedAt ?: 0), weight = FontWeight.SemiBold); if (a.score?.flags.orEmpty().isNotEmpty()) StatusLine(UiR.drawable.ic_warning, tr(a.score!!.flags.first().label), App.colors.warn) } }
            item(key = "about") { InfoCard { CardTitle(tr(R.string.per_about)); Muted(tr(R.string.per_not_diagnosis)); Muted(tr(R.string.per_not_official)) } }
        }
    }
}
