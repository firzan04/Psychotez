package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.personality.FactorScore
import id.psychotez.personality.Instrument
import id.psychotez.personality.JudgementScore
import id.psychotez.personality.Level
import id.psychotez.personality.Line
import id.psychotez.personality.MindFunction
import id.psychotez.personality.MotiveScore
import id.psychotez.personality.PairScore
import id.psychotez.personality.Score
import id.psychotez.personality.StrengthScore
import id.psychotez.personality.StyleScore
import id.psychotez.personality.TraitScore
import id.psychotez.personality.TypeScore
import id.psychotez.personality.WordScore
import id.psychotez.personality.WorkScore
import id.psychotez.personality.changes
import id.psychotez.personality.neighbours
import id.psychotez.personality.typeTheory
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ProfileModel @Inject constructor(saved: SavedStateHandle, private val store: PersonalityStore) : ViewModel() {
    private val id: String = checkNotNull(saved["attempt"])
    /** @property before the complete attempt that came before this one. @property items the situations of P7, for reading again. @property typeBook a book about types is in the library */
    data class State(val attempt: Attempt, val before: Attempt?, val items: List<InstrumentItem>, val typeBook: Boolean)
    private val items = MutableStateFlow<List<InstrumentItem>>(emptyList()); private val typeBook = MutableStateFlow(false)
    val state = combine(store.attempts, items, typeBook) { all, i, b -> all.find { it.row.attemptId == id && it.score != null }?.let { a -> State(a, all.filter { it.instrument == a.instrument && it.score != null && (it.row.finishedAt ?: 0) < (a.row.finishedAt ?: 0) }.maxByOrNull { it.row.finishedAt ?: 0 }, i, b) } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun load(i: Instrument, lang: Lang) { viewModelScope.launch { if (i == Instrument.P7) items.value = store.items(i, lang); if (i == Instrument.P6) typeBook.value = store.hasTypeBook() } }
    fun delete(then: () -> Unit) { viewModelScope.launch { store.delete(id); then() } }
}

/** What the answers to one questionnaire say, in the words of the result tables. */
@Composable
fun ProfileScreen(go: PersonalityNavigation, model: ProfileModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val lang = langOf(); var ask by rememberSaveable { mutableStateOf(false) }; var tab by rememberSaveable { mutableIntStateOf(0) }; var all by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(loaded?.attempt?.instrument?.label() ?: tr(R.string.per_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; val score = s.attempt.score!!; val i = s.attempt.instrument
        LaunchedEffect(i, lang) { model.load(i, lang) }
        CardList(modifier) {
            item(key = "norm") { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Words(date(s.attempt.row.finishedAt ?: 0), weight = FontWeight.SemiBold); Words(tr(if (i == Instrument.P7) R.string.per_no_norm_points else R.string.per_no_norm)) } }
            if (i == Instrument.P6) item(key = "tabs") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip(tr(R.string.per_tab_result), tab == 0) { tab = 0 }; Chip(tr(R.string.per_tab_theory), tab == 1) { tab = 1 } } }
            if (tab == 1 && score is TypeScore) { item(key = "theory") { Theory(score, s.typeBook, go::find) }; return@CardList }
            if (score.flags.isNotEmpty()) item(key = "flags") { InfoCard(border = App.colors.warn) { CardTitle(tr(R.string.per_quality_title)); for (f in score.flags) StatusLine(UiR.drawable.ic_warning, tr(f.label), App.colors.warn); Muted(tr(R.string.per_quality_text)) } }
            result(score, s, all) { all = !all }
            s.before?.let { b -> item(key = "compare") { Compare(b, s.attempt) } }
            item(key = "time") { Muted(tr(R.string.per_time_line, (s.attempt.millis.sum() / 1000 / (Instrument.ITEMS * s.attempt.sheets.size)).toInt())) }
            item(key = "again") { SideButton(tr(R.string.per_repeat), Modifier.fillMaxWidth()) { go.instrument(i) } }
            item(key = "delete") { SideButton(tr(R.string.per_delete_one), Modifier.fillMaxWidth()) { ask = true } }
            item(key = "about") { InfoCard { CardTitle(tr(R.string.per_about)); Muted(tr(R.string.per_not_diagnosis)); Muted(tr(R.string.per_not_official)) } }
        }
        if (ask) AskDialog(tr(R.string.per_delete_one_ask), tr(R.string.per_delete_all_text), tr(R.string.per_delete), onDismiss = { ask = false }) { ask = false; model.delete(go::back) }
    }
}

private fun LazyListScope.result(score: Score, s: ProfileModel.State, all: Boolean, onAll: () -> Unit) {
    val i = score.instrument
    when (score) {
        is PairScore -> {
            item(key = "top") { InfoCard { Words(tr(R.string.per_order_line, scaleName(i, score.order[0]), scaleName(i, score.order[1]), scaleName(i, score.order[2])), weight = FontWeight.Medium); Ties(i, score.lines.take(4)) } }
            for (g in data.groups.getValue("p1").keys) item(key = g) { InfoCard { CardTitle(data.group(i, g).shown()); for (l in score.lines.filter { data.scales.getValue("p1").getValue(it.code).group == g }) Scale(i, l) } }
        }
        is TraitScore -> item(key = "lines") { InfoCard { for (l in score.lines) Scale(i, l) } }
        is StyleScore -> item(key = "lines") { InfoCard {
            val own = score.order.map { f -> score.lines.first { it.code == f.toString() } }
            Words(tr(R.string.per_order_line, scaleName(i, own[0].code), scaleName(i, own[1].code), scaleName(i, own[2].code)), weight = FontWeight.Medium); Ties(i, own); for (l in own) Scale(i, l)
        } }
        is WordScore -> item(key = "lines") { InfoCard {
            Muted(tr(R.string.per_own_average)); score.gap?.let { (f, n) -> Words(tr(if (n > 0) R.string.per_p4_gap_plus else R.string.per_p4_gap_minus, scaleName(i, f)), weight = FontWeight.Medium) }
            score.lines.forEachIndexed { n, l -> Column { Words("${scaleName(i, l.code)}: ${tr(l.band!!.label)}"); Muted(tr(R.string.per_sheets_line, signed(l.value), signed(score.expected.net[n]))) } }
        } }
        is WorkScore -> {
            item(key = "lines") { InfoCard { CardTitle(tr(R.string.per_everyday)); for (l in score.lines) Scale(i, l); Muted(tr(R.string.per_steadiness, signed(score.steadiness))) } }
            item(key = "pressure") { InfoCard { CardTitle(tr(R.string.per_pressure)); for (c in score.watch) StatusLine(UiR.drawable.ic_hint, tr(R.string.per_p5_watch, scaleName(i, c)), App.colors.warn); if (score.watch.isEmpty()) Words(tr(R.string.per_pressure_none)); for (l in score.pressure) Muted(tr(R.string.per_plain_line, scaleName(i, l.code), l.value, l.max)) } }
        }
        is TypeScore -> item(key = "type") { InfoCard { Words(score.type, style = MaterialTheme.typography.displaySmall, weight = FontWeight.Bold); CardTitle(tr(R.string.per_type_pairs)); for (p in score.pairs) { Words(tr(R.string.per_pair_line, scaleName(i, p.won.toString()), p.count, p.items, tr(p.clarity.label))); Bar(p.count, p.items) } } }
        is JudgementScore -> {
            item(key = "total") { InfoCard { Words(tr(R.string.per_p7_total, score.total, tr(listOf(R.string.per_p7_band_1, R.string.per_p7_band_2, R.string.per_p7_band_3, R.string.per_p7_band_4)[score.level - 1])), style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold); Bar(score.total, 100); Muted(tr(R.string.per_p7_parts, score.best, score.worst)) } }
            item(key = "areas") { InfoCard { CardTitle(tr(R.string.per_p7_areas)); for (l in score.lines) { Words(tr(R.string.per_plain_line, scaleName(i, l.code), l.value, l.max)); if (l.max >= 8) Bar(l.value, l.max) } } }
            item(key = "orders") { InfoCard { CardTitle(tr(R.string.per_p7_orders)); SideButton(if (all) tr(R.string.per_show_less) else tr(R.string.per_show_all, Instrument.ITEMS), Modifier.fillMaxWidth(), enabled = s.items.size == Instrument.ITEMS, onClick = onAll) } }
            if (all) s.items.forEachIndexed { n, item -> item(key = "situation$n") { Situation(n, item, s.attempt.sheets[0][n]) } }
        }
        is MotiveScore -> item(key = "core") { InfoCard {
            CardTitle(tr(R.string.per_core)); Words(scaleName(i, score.core.toString()), style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold); Words(tr(R.string.per_wing, scaleName(i, score.wing.toString())))
            if (score.coreTied) Muted(tr(R.string.per_core_tied)) else score.close?.let { Words(tr(R.string.per_p8_close, scaleName(i, score.core.toString()), scaleName(i, it.toString())), weight = FontWeight.Medium) }
            for (l in score.lines) { Words(tr(R.string.per_chosen_line, scaleName(i, l.code), l.value, l.max)); Bar(l.value, l.max) }; Muted(tr(R.string.per_centres, score.centres[0], score.centres[1], score.centres[2]))
        } }
        is FactorScore -> {
            item(key = "globals") { InfoCard { CardTitle(tr(R.string.per_globals)); score.globals.entries.forEachIndexed { n, (g, v) -> Words(tr(R.string.per_global_line, data.group(i, g).shown(), tenths(v), tr(Level.valueOf(score.globalCode[n].toString()).label))); Bar(v, 100) } } }
            item(key = "lines") { InfoCard { for (l in score.lines.filter { it.code != "B" }) Scale(i, l) } }
            item(key = "short") { InfoCard { CardTitle(tr(R.string.per_short_check)); Words(tr(R.string.per_plain_line, scaleName(i, "B"), score.raw.getValue("B"), 3)); Muted(tr(R.string.per_p9_b)) } }
        }
        is StrengthScore -> {
            item(key = "top") { InfoCard {
                CardTitle(tr(R.string.per_top_five)); score.top.forEachIndexed { n, t -> Words("${n + 1}. ${scaleName(i, t)}", weight = FontWeight.Medium) }
                if (score.tied) Muted(tr(R.string.per_p10_tie, scaleName(i, score.order[4]), scaleName(i, score.order[5]))); for (t in score.mixed.filter { it in score.top }) Muted(tr(R.string.per_p10_mixed, scaleName(i, t)))
            } }
            item(key = "domains") { InfoCard { CardTitle(tr(R.string.per_domains)); score.domainOrder.forEachIndexed { n, d -> Words("${n + 1}. ${data.group(i, d).shown()}") } } }
            item(key = "all") { InfoCard { SideButton(if (all) tr(R.string.per_show_less) else tr(R.string.per_show_all, score.order.size), Modifier.fillMaxWidth(), onClick = onAll); if (all) score.order.forEachIndexed { n, t -> Words("${n + 1}. ${scaleName(i, t)}"); if (t in score.mixed) Muted(tr(R.string.per_p10_mixed, scaleName(i, t))) } } }
        }
    }
}

internal fun signed(n: Int) = if (n > 0) "+$n" else if (n < 0) "−${-n}" else "0"

@Composable
internal fun Scale(i: Instrument, l: Line) = Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) { Words(tr(R.string.per_scale_line, scaleName(i, l.code), l.value, l.max, tr(l.band!!.label))); Bar(l.value, l.max) }

/** Only repeats in length what the line above says in numbers. */
@Composable
internal fun Bar(value: Int, max: Int) = Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(App.colors.outline.copy(alpha = 0.25f))) { Box(Modifier.fillMaxHeight().fillMaxWidth((value.toFloat() / max).coerceIn(0f, 1f)).background(App.colors.accent)) }

/** Says so when neighbours among the first have the same score. */
@Composable
private fun Ties(i: Instrument, lines: List<Line>) { for ((a, b) in lines.zipWithNext().filter { (a, b) -> a.value == b.value }) Muted(tr(R.string.per_order_tie, scaleName(i, a.code), scaleName(i, b.code))) }

@Composable
private fun Situation(n: Int, item: InstrumentItem, cell: String) = InfoCard {
    val order = data.key(Instrument.P7)[n]; val points = (if (cell[0] == order.first()) 1 else 0) + (if (cell[1] == order.last()) 1 else 0)
    CardTitle(tr(R.string.per_p7_situation, n + 1, points)); BlockView(item.stem); Words(tr(R.string.per_p7_yours, cell[0].toString(), cell[1].toString()), weight = FontWeight.Medium); Muted(tr(R.string.per_p7_order))
    order.forEachIndexed { place, letter -> Words("${place + 1}. ($letter) ${item.options.find { it.id == letter.toString() }?.blocks.orEmpty().text()}") }
    if (item.why.isNotEmpty()) BlockView(item.why, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Theory(score: TypeScore, book: Boolean, onFind: (String) -> Unit) = InfoCard {
    CardTitle(tr(R.string.per_tab_theory)); Words(tr(R.string.per_theory_note), weight = FontWeight.Medium); Functions(score.type)
    for (t in score.neighbours()) { Words(tr(R.string.per_theory_close, t), weight = FontWeight.Medium); Functions(t) }
    Muted(tr(R.string.per_theory_rest)); if (book) SideButton(tr(R.string.per_theory_book, score.type), Modifier.fillMaxWidth()) { onFind(score.type) }
}
@Composable
private fun Functions(type: String) {
    val (lead, support) = typeTheory(type); Words(type, style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold)
    Words(tr(R.string.per_theory_lead, lead.name(), tr(if (lead.outward) R.string.per_outward else R.string.per_inward))); Words(tr(R.string.per_theory_support, support.name(), tr(if (support.outward) R.string.per_outward else R.string.per_inward)))
}
@Composable
private fun MindFunction.name() = tr(when (letter) { 'S' -> R.string.per_function_s; 'N' -> R.string.per_function_n; 'T' -> R.string.per_function_t; else -> R.string.per_function_f })

@Composable
private fun Compare(old: Attempt, new: Attempt) = InfoCard {
    val i = new.instrument; val a = old.score!!; val b = new.score!!; CardTitle(tr(R.string.per_compare, date(old.row.finishedAt ?: 0))); Muted(tr(R.string.per_compare_text))
    when (b) {
        is TypeScore -> Words(tr(R.string.per_compare_word, (a as TypeScore).type, b.type))
        is MotiveScore -> Words(tr(R.string.per_compare_word, scaleName(i, (a as MotiveScore).core.toString()), scaleName(i, b.core.toString())))
        is StrengthScore -> Words(tr(R.string.per_compare_word, (a as StrengthScore).top.map { scaleName(i, it) }.joinToString(), b.top.map { scaleName(i, it) }.joinToString()))
        else -> {
            if (b is JudgementScore) Words(tr(R.string.per_compare_word, (a as JudgementScore).total, b.total))
            val all = changes(a, b); for (c in all) Column(Modifier.semantics(mergeDescendants = true) {}) { Words(tr(R.string.per_compare_line, scaleName(i, c.code), c.old.value, c.new.value)); if (c.notable) StatusLine(UiR.drawable.ic_flag_on, tr(R.string.per_notable), App.colors.warn) }
            if (all.none { it.notable } && b !is JudgementScore) Muted(tr(R.string.per_compare_same))
        }
    }
}
