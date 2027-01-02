package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.AnswerArea
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Answer
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Label
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.personality.Instrument
import id.psychotez.personality.Sheet
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Leads through the items. Every tap is saved, so closing the app never loses an answer. */
@HiltViewModel
class AnswerModel @Inject constructor(saved: SavedStateHandle, private val store: PersonalityStore) : ViewModel() {
    val instrument = Instrument.of(checkNotNull(saved["instrument"]))
    /**
     * @property at the item, counted over both sheets of P4. At the end it is one more than the last
     * @property turn the page between the two sheets
     */
    data class State(val items: List<InstrumentItem>, val sheets: List<Sheet>, val at: Int, val turn: Boolean = false, val finished: String? = null) {
        val total get() = sheets.size * Instrument.ITEMS; val sheet get() = at / Instrument.ITEMS; val item get() = at % Instrument.ITEMS; val over get() = at >= total
        val cell get() = sheets[sheet][item]; val ready get() = sheets[sheet].done(item)
    }
    private val mutableState = MutableStateFlow<State?>(null); val state = mutableState.asStateFlow()
    private lateinit var attempt: Attempt; private lateinit var millis: LongArray; private var since: Long? = null; private var moving: Job? = null; private var closed = false
    private val board = instrument == Instrument.P10

    fun load(lang: Lang) {
        if (moving != null || mutableState.value != null) return
        moving = viewModelScope.launch {
            attempt = store.begin(instrument, lang); millis = attempt.millis.toLongArray(); val items = store.items(instrument, lang); if (items.size != Instrument.ITEMS) return@launch
            val first = attempt.sheets.indexOfFirst { it.next != null }; val at = if (board) 0 else if (first < 0) attempt.sheets.size * Instrument.ITEMS else first * Instrument.ITEMS + attempt.sheets[first].next!!
            since = store.elapsed(); mutableState.value = State(items, attempt.sheets, at, turn = at == Instrument.ITEMS && attempt.sheets.size == 2)
        }
    }

    /** Adds the time since the last look at the clock to the item on the screen. */
    private fun clock(go: Boolean = true) { val s = mutableState.value; val now = store.elapsed(); since?.let { from -> if (s != null && !s.over && !s.turn) millis[if (board) 0 else s.at] += now - from }; since = if (go) now else null }
    fun left() { if (closed) return; clock(go = false); mutableState.value?.let { store.keep(attempt, it.sheets, millis.toList()) } }
    fun back() { since = store.elapsed() }

    fun cell(c: String) {
        val s = mutableState.value ?: return; if (s.over || s.turn) return; clock()
        val new = s.copy(sheets = s.sheets.toMutableList().also { it[s.sheet] = it[s.sheet].with(s.item, c) }); mutableState.value = new; store.keep(attempt, new.sheets, millis.toList())
        moving?.cancel(); if (instrument in MOVES_ON && new.ready) moving = viewModelScope.launch { delay(LOOK); next() }
    }
    fun cards(sheet: Sheet) { val s = mutableState.value ?: return; clock(); mutableState.value = s.copy(sheets = listOf(sheet)); store.keep(attempt, listOf(sheet), millis.toList()) }

    fun next() {
        val s = mutableState.value ?: return; moving?.cancel(); if (s.turn) { since = store.elapsed(); mutableState.value = s.copy(turn = false); return }; if (s.over) return
        // A row without a tick is an answer too, once the person has seen it and gone on.
        val seen = if (instrument == Instrument.P4 && !s.ready) { cell("0"); mutableState.value!! } else s; if (!seen.ready) return; clock(); val at = s.at + 1
        mutableState.value = seen.copy(at = at, turn = at == Instrument.ITEMS && s.sheets.size == 2)
    }
    fun previous() { val s = mutableState.value ?: return; moving?.cancel(); clock(); if (s.turn || s.at > 0) mutableState.value = s.copy(at = s.at - 1, turn = false) }
    fun finish() { val s = mutableState.value ?: return; if (closed || s.sheets.any { !it.complete }) return; clock(go = false); closed = true; viewModelScope.launch { store.finish(attempt, s.sheets, millis.toList()); mutableState.value = s.copy(finished = attempt.row.attemptId) } }

    private companion object { val MOVES_ON = setOf(Instrument.P2, Instrument.P5, Instrument.P6); const val LOOK = 260L }
}

@Composable
fun AnswerScreen(go: PersonalityNavigation, model: AnswerModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val lang = langOf(); val i = model.instrument; var larger by rememberSaveable { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) { model.load(lang) }; LaunchedEffect(loaded?.finished) { loaded?.finished?.let { go.profile(it, true) } }; WhileAway(model::left, model::back); NoScreenshots(true)
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        val s = loaded; val board = i == Instrument.P10; val placed = s?.sheets?.first()?.answered ?: 0
        val title = if (s == null || s.turn || s.over && !board) i.label() else tr(R.string.per_item_of, if (board) placed else s.at + 1, s.total)
        RunBar(title, { model.left(); go.back() }, s?.let { (if (board) placed else it.at).toFloat() / it.total }, actions = { if (i == Instrument.P8 && s?.over == false) { val name = tr(R.string.per_bigger).toString(); TextButton({ larger = if (larger >= 1.6f) 1f else larger + 0.3f }, Modifier.semantics { contentDescription = name }) { Words("A+", Modifier.clearAndSetSemantics { }) } } })
        if (s == null) { Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Column }
        key(s.at, s.turn) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                s.turn -> InfoCard { CardTitle(tr(R.string.per_sheet_done)); Words(tr(R.string.per_p4_sheet2)); Muted(tr(R.string.per_sheet_done_text)) }
                s.over -> InfoCard { CardTitle(tr(R.string.per_end_title)); Words(tr(R.string.per_end_text)) }
                board -> Cards(s.items, s.sheets[0], model::cards)
                else -> CompositionLocalProvider(LocalDensity provides LocalDensity.current.let { Density(it.density, it.fontScale * if (i == Instrument.P8) larger else 1f) }) { Item(i, s, model::cell) }
            }
        } }
        RunButtons {
            if (s.at > 0 || s.turn) SideButton(tr(UiR.string.back), Modifier.weight(1f), onClick = model::previous)
            when {
                s.over || board -> MainButton(tr(R.string.per_end_see), Modifier.weight(1f), enabled = s.sheets.all { it.complete }, onClick = model::finish)
                else -> MainButton(tr(R.string.per_next), Modifier.weight(1f), enabled = s.turn || s.ready || i == Instrument.P4, onClick = model::next)
            }
        }
    }
}

@Composable
private fun Item(i: Instrument, s: AnswerModel.State, onCell: (String) -> Unit) {
    val item = s.items[s.item]
    Muted(tr(if (i == Instrument.P4 && s.sheet == 1) R.string.per_p4_sheet2 else i.how), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (i == Instrument.P9 && data.key(i)[s.item].startsWith("B ")) StatusLine(UiR.drawable.ic_hint, tr(R.string.per_puzzle), App.colors.inkSoft)
    if (item.stem.isNotEmpty() && i != Instrument.P8) InfoCard { BlockView(item.stem) }
    when (i) {
        Instrument.P1 -> PairCards(item.options, s.cell, R.string.per_most, R.string.per_least, onCell)
        Instrument.P7 -> PairCards(item.options, s.cell, R.string.per_best, R.string.per_worst, onCell)
        Instrument.P2 -> OneOf(AGREE.mapIndexed { n, t -> "${n + 1}" to t }, s.cell, onCell)
        Instrument.P5 -> OneOf(listOf("T" to R.string.per_yes_true, "F" to R.string.per_no_false), s.cell, onCell)
        Instrument.P3 -> RankCards(item.options, s.cell, onCell)
        Instrument.P4 -> TickCards(item.options, s.cell, onCell)
        else -> OptionCards(item.options, s.cell, letters = i == Instrument.P9 || i == Instrument.P6, onCell)
    }
}
private val AGREE = listOf(R.string.per_agree_1, R.string.per_agree_2, R.string.per_agree_3, R.string.per_agree_4, R.string.per_agree_5)

/** The board from the practice packs. Cards that are only in a pile yet are saved as n, o and y, so that they are still there after a restart. */
@Composable
private fun Cards(items: List<InstrumentItem>, sheet: Sheet, onSheet: (Sheet) -> Unit) {
    val body = ItemBody(stem = emptyList(), response = Response.QSort(items.mapIndexed { n, it -> Label("${n + 1}", it.options.firstOrNull()?.blocks.orEmpty().text()) }, Sheet.COLUMNS.withIndex().associate { (c, room) -> c - 3 to room }))
    val answer = Answer.Board(sheet.cells.withIndex().filter { it.value[0] in '1'..'7' }.associate { (n, c) -> "${n + 1}" to (c[0] - '4') }, sheet.cells.withIndex().filter { it.value[0] in PILES }.associate { (n, c) -> "${n + 1}" to PILES.indexOf(c[0]) - 1 })
    Muted(tr(R.string.per_p10_how))
    AnswerArea(body, ItemType.Q_SORT, answer) { new -> if (new is Answer.Board) onSheet(Sheet(Instrument.P10, List(Instrument.ITEMS) { n -> val id = "${n + 1}"; new.columns[id]?.let { "${it + 4}" } ?: new.piles[id]?.let { PILES[it + 1].toString() } ?: "${Sheet.NONE}" })) }
}
private const val PILES = "noy"
