package com.assessforge.proedge.feature.personality

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LeaveDialog
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunBar
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.Letter
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.Pick
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Run
import id.psychotez.personality.listFacts
import id.psychotez.personality.soundsHeavy
import id.psychotez.personality.tornPairs
import id.psychotez.progress.FormatRow
import id.psychotez.progress.PracticeFormat
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Trains the feeling of two long questionnaires. Nothing here can score a person, because the statements belong to no trait. */
@HiltViewModel
class FormatModel @Inject constructor(saved: SavedStateHandle, private val store: PersonalityStore) : ViewModel() {
    val format = PracticeFormat.valueOf(checkNotNull(saved["format"]))
    enum class Part { INTRO, RUN, OVER }
    data class State(val list: Statements, val part: Part, val row: FormatRow?, val at: Int = 0, val timeUp: Boolean = false) {
        val cells: List<String> = row?.answers?.split(' ').orEmpty(); val options get() = if (row?.inputMode == FIVE) 5 else 6; val ranks get() = row?.inputMode == RANK
        fun done(n: Int) = '-' !in cells[n]; val answered get() = cells.indices.count(::done)
    }
    private val mutableState = MutableStateFlow<State?>(null); val state = mutableState.asStateFlow()
    private var since: Long? = null; private var moving: Job? = null; private var timer: Job? = null

    fun load(lang: Lang) { if (mutableState.value == null) viewModelScope.launch {
        val list = store.statements(format, lang); val row = store.openFormat(format)?.takeIf { it.own == list.own }
        mutableState.value = State(list, Part.INTRO, row); if (row != null && (left() ?: 1) <= 0) finish(timeUp = true)
    } }
    /** What is left of the clock. It is counted from the start, so leaving does not stop it. */
    fun left(): Long? = mutableState.value?.row?.let { r -> r.limitMs?.let { it - ((r.finishedAt ?: store.now()) - r.startedAt) } }

    fun start(mode: String, clock: Boolean) { val s = mutableState.value ?: return; val row = store.newFormat(format, mode, if (clock) LIMIT else null, s.list.own); store.keep(row); run(s.copy(row = row)) }
    fun go() { mutableState.value?.let(::run) }
    private fun run(s: State) {
        since = store.elapsed(); mutableState.value = s.copy(part = Part.RUN, at = s.cells.indices.firstOrNull { !s.done(it) } ?: s.cells.lastIndex, timeUp = false)
        timer?.cancel(); if (s.row?.limitMs != null) timer = viewModelScope.launch { while (true) { val ms = left() ?: break; if (ms <= 0) { finish(timeUp = true); break }; delay(minOf(ms, 1_000)) } }
    }
    private fun timed(row: FormatRow, go: Boolean = true): FormatRow { val now = store.elapsed(); val new = since?.let { row.copy(activeMs = row.activeMs + now - it) } ?: row; since = if (go) now else null; return new }
    fun leave() { val s = mutableState.value ?: return; if (s.part != Part.RUN) return; val row = timed(s.row!!, go = false); store.keep(row); mutableState.value = s.copy(row = row) }
    fun back() { if (mutableState.value?.part == Part.RUN) since = store.elapsed() }

    fun cell(c: String) {
        val s = mutableState.value ?: return; if (s.part != Part.RUN) return; val row = timed(s.row!!).copy(answers = s.cells.toMutableList().also { it[s.at] = c }.joinToString(" ")); store.keep(row); mutableState.value = s.copy(row = row)
        moving?.cancel(); if (format == PracticeFormat.TALENTICS && s.at < s.cells.lastIndex) moving = viewModelScope.launch { delay(LOOK); move(1) }
    }
    fun move(by: Int) { moving?.cancel(); val s = mutableState.value ?: return; if (s.part == Part.RUN) mutableState.value = s.copy(at = (s.at + by).coerceIn(s.cells.indices)) }
    fun finish(timeUp: Boolean = false) {
        val s = mutableState.value ?: return; if (s.part == Part.OVER) return; timer?.cancel(); moving?.cancel(); val timed = timed(s.row ?: return, go = false)
        // When the clock ran out while nobody was here, the run ended with the clock and not now.
        val row = timed.copy(finishedAt = if (timeUp) timed.startedAt + timed.limitMs!! else store.now()); store.keep(row); mutableState.value = s.copy(part = Part.OVER, row = row, timeUp = timeUp)
    }
    fun again() { mutableState.value?.let { mutableState.value = State(it.list, Part.INTRO, null) } }

    companion object { const val FIVE = "FIVE"; const val SIX = "SIX"; const val RANK = "RANK"; const val RATE = "RATE"; const val LIMIT = 35 * 60_000L; private const val LOOK = 260L }
}

@Composable
fun FormatScreen(go: PersonalityNavigation, model: FormatModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val lang = langOf(); LaunchedEffect(Unit) { model.load(lang) }; WhileAway(model::leave, model::back); NoScreenshots(loaded?.list?.own == false)
    val s = loaded
    when (s?.part) { FormatModel.Part.RUN -> Running(model, s, go::back); FormatModel.Part.OVER -> Over(model, s, go::back); else -> Intro(model, s, go::back) }
}

@Composable
private fun Intro(model: FormatModel, s: FormatModel.State?, onBack: () -> Unit) = ScreenFrame(tr(model.format.label), onBack) { modifier ->
    if (s == null) return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    val long = model.format == PracticeFormat.TALENTICS; var mode by rememberSaveable { mutableStateOf(if (long) FormatModel.SIX else FormatModel.RANK) }; var clock by rememberSaveable { mutableStateOf(true) }
    CardList(modifier) {
        item(key = "about") { InfoCard {
            Muted(tr(R.string.per_format_style, model.format.style)); Words(tr(R.string.per_format_honest), weight = FontWeight.Medium); Muted(tr(if (s.list.own) R.string.per_own_statements else R.string.per_book_statements)); if (!long) Muted(tr(R.string.per_sova_pace))
            if (s.row != null) MainButton(tr(R.string.per_continue_state, s.answered, s.cells.size), Modifier.fillMaxWidth(), onClick = model::go)
        } }
        item(key = "choice") { InfoCard {
            CardTitle(tr(R.string.per_options_title))
            for ((id, name) in if (long) listOf(FormatModel.SIX to R.string.per_options_six, FormatModel.FIVE to R.string.per_options_five) else listOf(FormatModel.RANK to R.string.per_mode_rank, FormatModel.RATE to R.string.per_mode_rate))
                Pick(mode == id, Mark.of(mode == id, null), several = false, open = true, modifier = Modifier.fillMaxWidth(), onClick = { mode = id }) { Words(tr(name), Modifier.weight(1f)) }
            if (long) SwitchRow(tr(R.string.per_with_clock, 35), clock, text = tr(R.string.per_with_clock_text)) { clock = it }
            if (s.row == null) MainButton(tr(R.string.per_start), Modifier.fillMaxWidth()) { model.start(mode, long && clock) } else SideButton(tr(R.string.per_start_new), Modifier.fillMaxWidth()) { model.start(mode, long && clock) }
        } }
    }
}

@Composable
private fun Running(model: FormatModel, s: FormatModel.State, onBack: () -> Unit) {
    var leaving by rememberSaveable { mutableStateOf(false) }; BackHandler { leaving = true }; val long = model.format == PracticeFormat.TALENTICS; val cell = s.cells[s.at]; val last = s.at == s.cells.lastIndex
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        RunBar(tr(if (long) R.string.per_item_of else R.string.per_block_of, s.at + 1, s.cells.size), { leaving = true }, s.at.toFloat() / s.cells.size, clock = if (s.row?.limitMs != null) model::left else null)
        key(s.at) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val texts = s.list.blocks[s.at]
            Muted(tr(if (long) R.string.per_tal_how else if (s.ranks) R.string.per_sova_rank_how else R.string.per_sova_rate_how), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (long) { InfoCard { Words(texts.first(), style = MaterialTheme.typography.titleMedium) }; Steps(s.options, cell, model::cell) }
            else if (s.ranks) RankCards(texts.mapIndexed { n, t -> InstrumentItem.Option("${n + 1}", listOf(Block.Text(listOf(Run(t))))) }, cell, model::cell)
            else texts.forEachIndexed { n, t -> Rate(t, cell[n]) { model.cell(cell.replaceRange(n, n + 1, it)) } }
        } }
        RunButtons {
            if (s.at > 0) SideButton(tr(UiR.string.back), Modifier.weight(1f)) { model.move(-1) }
            if (last) MainButton(tr(R.string.per_format_end), Modifier.weight(1f), enabled = s.done(s.at)) { model.finish() } else MainButton(tr(R.string.per_next), Modifier.weight(1f), enabled = s.done(s.at)) { model.move(1) }
        }
    }
    if (leaving) LeaveDialog(tr(R.string.per_stop_text), { leaving = false }, { leaving = false; model.leave(); onBack() }) { leaving = false; model.finish() }
}

/** Five steps have names. Of six, only the ends do, as on the publisher's page. */
@Composable
private fun Steps(options: Int, cell: String, onCell: (String) -> Unit) {
    val names = if (options == 5) listOf(R.string.per_fit_end_1, R.string.per_fit_2, R.string.per_fit_3, R.string.per_fit_4, R.string.per_fit_end_5) else listOf(R.string.per_fit_end_1, null, null, null, null, R.string.per_fit_end_5)
    names.forEachIndexed { n, name -> val id = "${n + 1}"; val on = cell == id; val said = tr(R.string.per_rate_step, n + 1, options).toString()
        Pick(on, Mark.of(on, null), several = false, open = true, modifier = Modifier.fillMaxWidth().semantics { if (name == null) contentDescription = said }, onClick = { onCell(id) }) { Letter(id, Mark.of(on, null)); Words(name?.let { tr(it) } ?: "", Modifier.weight(1f)) }
    }
}

@Composable
private fun Rate(text: String, cell: Char, onCell: (String) -> Unit) = InfoCard {
    Words(text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (n in 1..5) { val said = tr(R.string.per_rate_step, n, 5).toString(); Chip("$n", cell == '0' + n, modifier = Modifier.semantics { contentDescription = said }) { onCell("$n") } } }
    Muted("1: " + tr(R.string.per_like_low) + "   5: " + tr(R.string.per_like_high))
}

/** Facts about the way of answering. None of them is good or bad. */
@Composable
private fun Over(model: FormatModel, s: FormatModel.State, onBack: () -> Unit) = ScreenFrame(tr(R.string.per_format_over), onBack) { modifier ->
    val row = s.row!!; val long = model.format == PracticeFormat.TALENTICS
    CardList(modifier) {
        item(key = "facts") { InfoCard {
            if (s.timeUp) StatusLine(UiR.drawable.ic_clock, tr(R.string.per_time_up), App.colors.warn)
            Fact(tr(R.string.per_fact_answered), tr(R.string.per_count_of, s.answered, s.cells.size))
            if (long) {
                val f = listFacts(s.cells, s.options); Fact(tr(R.string.per_fact_ends), tr(R.string.per_percent, f.ends)); f.middle?.let { Fact(tr(R.string.per_fact_middle), tr(R.string.per_percent, it)) }; Fact(tr(R.string.per_fact_run), "${f.run}")
                model.left()?.let { Fact(tr(R.string.per_fact_left), clockText(it.coerceAtLeast(0) / 1000)) }
            } else if (s.answered > 0) Fact(tr(R.string.per_fact_pace), tr(R.string.per_seconds, (row.activeMs / 1000 / s.answered).toInt()), tr(R.string.per_sova_pace))
            Muted(tr(R.string.per_format_honest))
        } }
        if (long && !row.own && soundsHeavy(s.cells, s.options)) item(key = "support") { InfoCard(border = App.colors.accent) { Words(tr(R.string.per_support)) } }
        if (!long) {
            val torn = if (s.ranks) tornPairs(s.cells) else emptyList()
            if (torn.isEmpty()) item(key = "torn") { InfoCard { CardTitle(tr(R.string.per_torn_title)); Words(tr(if (s.ranks) R.string.per_torn_none else R.string.per_torn_rate)) } }
            for (p in torn) item(key = "torn${p.first}") { InfoCard { CardTitle(p.meaning.shown()); for (at in listOf(p.first, p.second)) Words("“${s.list.blocks[at[0] - 1][at[1] - 1]}” (" + tr(R.string.per_block_of, at[0], s.cells.size) + ", " + tr(R.string.per_rank, s.cells[at[0] - 1][at[1] - 1].digitToInt()) + ")"); Muted(tr(R.string.per_torn_text)) } }
        }
        item(key = "again") { SideButton(tr(R.string.per_again), Modifier.fillMaxWidth(), onClick = model::again) }
    }
}
