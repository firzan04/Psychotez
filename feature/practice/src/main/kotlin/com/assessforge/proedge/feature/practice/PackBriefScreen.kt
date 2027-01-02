package com.assessforge.proedge.feature.practice

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.session.Feeder
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.Supply
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.LocalBoards
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.Pick
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.board.Made
import id.psychotez.board.Makers
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isRight
import id.psychotez.content.model.score
import id.psychotez.pack.Back
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackGroup
import id.psychotez.pack.PackOrigin
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import id.psychotez.pack.Size
import id.psychotez.pack.shortened
import id.psychotez.pack.sized
import id.psychotez.progress.EndState
import id.psychotez.progress.RunCard
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the user has set before the start. */
data class Setup(val mode: RunMode = RunMode.SIMULATION, val factor: Double? = 1.0, val level: Int = 2, val size: Size? = null, val withoutPenalty: Boolean = false, val parts: Set<Int> = emptySet())

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PackBriefModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore, private val feeder: Feeder, private val audio: UnifiedAudioEngine, views: Set<@JvmSuppressWildcards BoardView>) : ViewModel() {
    val packId: String = checkNotNull(saved["pack"]); val boards = views.associateBy { it.kind }
    /** The part of today's plan that this pack fills, and the kind of question that somebody came here for. */
    private val slot: String? = saved["slot"]; val skill: String? = saved["skill"]
    /** @property silent the pack needs an English voice and the phone has none */
    data class State(val pack: Pack? = null, val supply: List<Supply> = emptyList(), val history: List<RunCard> = emptyList(), val silent: Boolean = false, val starting: Boolean = false)
    private val mutableState = MutableStateFlow(State()); val state: StateFlow<State> = mutableState.asStateFlow()

    init { viewModelScope.launch { store.history(packId).collect { runs -> mutableState.update { it.copy(history = runs) } } } }

    fun load(lang: Lang) { viewModelScope.launch {
        val pack = withContext(Dispatchers.Default) { store.pack(packId) } ?: return@launch
        mutableState.update { it.copy(pack = pack) }
        val supply = feeder.supply(pack, lang); val silent = pack.sections.any { s -> s.source.any { it.list == "listening" } } && !audio.canSpeak("en-US")
        mutableState.update { it.copy(supply = supply, silent = silent) }
    } }

    fun start(pack: Pack, setup: Setup, lang: Lang, repeats: Boolean, onRun: (Runner, String) -> Unit) {
        if (state.value.starting) return
        mutableState.update { it.copy(starting = true) }
        viewModelScope.launch { try { val id = store.start(pack, setup.mode, setup.factor, lang, repeats, slotId = slot); onRun(pack.runner, id) } finally { mutableState.update { it.copy(starting = false) } } }
    }
    fun remove(runId: String) { viewModelScope.launch { store.delete(runId) } }
    fun removePack(onDone: () -> Unit) { viewModelScope.launch { store.deleteOwn(packId); onDone() } }
    /** Makes a copy that the user can change. */
    fun copy(pack: Pack, onCopy: (String) -> Unit) { viewModelScope.launch { val id = store.newId(); store.saveOwn(pack.copy(id = id, copyOf = pack.copyOf ?: pack.id, group = PackGroup.OWN, from = null)); onCopy(id) } }
}

/** The pack as it will run with these settings. */
internal fun Pack.with(setup: Setup): Pack {
    var p = this
    if (screen == "skills") p = p.copy(sections = sections.filterIndexed { i, _ -> i in setup.parts })
    if (levels) p = p.at(setup.level)
    if (sizes.size > 1) p = p.sized(setup.size ?: sizes.first())
    if (setup.withoutPenalty) p = p.copy(wrongPoints = 0)
    return p
}

@Composable
fun PackBriefScreen(go: PracticeNavigation, model: PackBriefModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val lang = langOf(); val pack = state.pack
    LaunchedEffect(lang) { model.load(lang) }
    var mode by rememberSaveable { mutableStateOf(if (model.skill == null) RunMode.SIMULATION else RunMode.TRAINING) }; val usual = App.access.moreTime; var factor by rememberSaveable { mutableStateOf<Double?>(usual) }; var level by rememberSaveable { mutableStateOf(2) }; var size by rememberSaveable { mutableStateOf(0) }; var plain by rememberSaveable { mutableStateOf(false) }
    var parts by rememberSaveable { mutableStateOf(listOf<Int>()) }; var short by remember { mutableStateOf(false) }
    LaunchedEffect(pack != null) { if (parts.isEmpty()) pack?.sections?.indexOfFirst { s -> s.source.any { model.skill in it.skills } }?.takeIf { model.skill != null && it >= 0 }?.let { parts = listOf(it) } }
    if (pack == null) { ScreenFrame("", go::back) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    val setup = Setup(mode, if (pack.clock == ClockKind.NONE) 1.0 else factor, level, pack.sizes.getOrNull(size), plain, parts.toSet()); val skills = pack.screen == "skills"
    val chosen = if (skills) state.supply.filter { it.part in parts } else state.supply; val missing = chosen.filter { it.short }; val nothing = chosen.isNotEmpty() && chosen.all { it.have == 0 }
    fun start(shorter: Boolean, repeats: Boolean) {
        val ready = pack.with(setup); val index = chosen.map { it.part }.withIndex().associate { (i, p) -> p to i }
        // A part without any question is left out either way, and the dialog has said so.
        val have = missing.filter { shorter || it.have == 0 }.associate { index.getValue(it.part) to (it.have ?: 0) }
        model.start(if (have.isEmpty()) ready else ready.shortened(have), setup, lang, repeats, go::run)
    }
    if (short) ShortDialog(pack, missing, lang, { short = false }, { short = false; start(shorter = true, repeats = false) }, { short = false; start(shorter = false, repeats = true) })
    ScreenFrame(pack.title.of(lang), go::back, actions = { if (pack.sections.isNotEmpty() && !skills) IconAction(UiR.drawable.ic_edit, tr(if (pack.group == PackGroup.OWN) R.string.brief_edit else R.string.brief_copy)) { if (pack.group == PackGroup.OWN) go.edit(pack.id) else model.copy(pack, go::edit) } }, bottom = {
        RunButtons {
            val ready = !state.silent && !state.starting && (state.supply.isNotEmpty() || pack.sections.isEmpty()) && !nothing && (!skills || parts.isNotEmpty())
            MainButton(tr(R.string.run_start), Modifier.weight(1f), enabled = ready) { if (missing.isEmpty()) start(shorter = false, repeats = false) else short = true }
        }
    }) { modifier ->
        val maker = remember(pack) { pack.sections.firstNotNullOfOrNull { s -> s.source.firstNotNullOfOrNull { it.generator } } }
        CompositionLocalProvider(LocalBoards provides model.boards) { CardList(modifier) {
            item(key = "what") { What(pack, lang) }
            if (nothing) item(key = "nothing") { InfoCard(border = App.colors.warn) { WarningLine(tr(R.string.brief_nothing)); SideButton(tr(R.string.brief_library), Modifier.fillMaxWidth(), onClick = go::library) } }
            if (state.silent) item(key = "silent") { InfoCard(border = App.colors.warn) { WarningLine(tr(R.string.brief_silent)); SideButton(tr(R.string.brief_sounds), Modifier.fillMaxWidth(), onClick = go::sounds) } }
            item(key = "parts") { Parts(pack, state.supply, lang, if (skills) parts else null) { i -> parts = if (i in parts) parts - i else if (parts.size < MOST_SKILLS) parts + i else parts } }
            item(key = "setup") {
                InfoCard {
                    if (pack.sizes.size > 1) { Words(tr(R.string.brief_size), weight = FontWeight.SemiBold); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { pack.sizes.forEachIndexed { i, s -> Chip(tr(unit(pack), s.n, clockText(s.seconds.toLong())), i == size) { size = i } } } }
                    if (pack.levels) { Words(tr(R.string.brief_level), weight = FontWeight.SemiBold); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (l in 1..5) Chip("$l", l == level) { level = l } } }
                    if (pack.runner == Runner.QUESTIONS || pack.runner == Runner.TAP_GRID || pack.runner == Runner.ETRAY) {
                        Words(tr(R.string.brief_mode), weight = FontWeight.SemiBold)
                        for ((m, name, text) in listOf(Triple(RunMode.SIMULATION, R.string.brief_simulation, R.string.brief_simulation_text), Triple(RunMode.TRAINING, R.string.brief_training, R.string.brief_training_text))) Pick(m == mode, Mark.of(m == mode, null), several = false, open = true, onClick = { mode = m }) { Column(Modifier.weight(1f)) { Words(tr(name), weight = FontWeight.SemiBold); Muted(tr(text)) } }
                    }
                    if (pack.clock != ClockKind.NONE) Factor(pack.runner == Runner.NUMBER_SHEET, factor) { factor = it }
                    if (pack.wrongPoints < 0) SwitchRow(tr(R.string.brief_penalty, -pack.wrongPoints), !plain, text = tr(R.string.brief_penalty_text)) { plain = !it }
                }
            }
            if (maker != null) item(key = "example") { Example(remember(maker, lang) { Makers.of(maker).example(lang) }) }
            if (state.history.isNotEmpty()) { item(key = "past") { SectionTitle(tr(R.string.brief_past)) }; for (run in state.history) item(key = run.runId) { Past(run, { go.result(pack.runner, run.runId) }) { model.remove(run.runId) } } }
            if (pack.group == PackGroup.OWN) item(key = "delete") { var ask by remember { mutableStateOf(false) }; SideButton(tr(R.string.brief_delete), Modifier.fillMaxWidth()) { ask = true }; if (ask) AskDialog(tr(R.string.brief_delete_ask), tr(R.string.brief_delete_text), tr(UiR.string.delete), onDismiss = { ask = false }) { model.removePack(go::back) } }
        } }
    }
}

private const val MOST_SKILLS = 5
private fun unit(pack: Pack) = when (pack.runner) { Runner.NUMBER_SHEET -> if (pack.screen == "pauli") R.string.brief_intervals else R.string.brief_columns; else -> R.string.brief_sheets }

@Composable
private fun What(pack: Pack, lang: Lang) = InfoCard {
    // The first thing that anybody reads about a format of a company.
    if (pack.formatOf != null) { Words(tr(R.string.brief_not_linked), weight = FontWeight.SemiBold); Muted(tr(R.string.brief_format, pack.formatOf!!) .toString() + " " + when (pack.origin) { PackOrigin.PUBLISHER -> tr(R.string.brief_from_publisher, pack.checkedOn ?: ""); PackOrigin.SECOND_HAND -> tr(R.string.brief_second_hand, pack.checkedOn ?: ""); PackOrigin.TEMPLATE -> tr(R.string.brief_template) }) }
    pack.about?.let { Words(it.of(lang)) }
    size(pack)?.let { Words(it, weight = FontWeight.SemiBold) }
    Words(tr(when (pack.runner) { Runner.TAP_GRID -> R.string.brief_grid; Runner.NUMBER_SHEET -> if (pack.screen == "pauli") R.string.brief_pauli else R.string.brief_sheet; Runner.ETRAY -> R.string.brief_etray; Runner.GAMES -> R.string.brief_games; Runner.QUESTIONS -> when (pack.clock) { ClockKind.TOTAL -> R.string.brief_clock_total; ClockKind.SECTION -> R.string.brief_clock_section; ClockKind.ITEM -> R.string.brief_clock_item; ClockKind.NONE -> R.string.brief_clock_none } }))
    if (pack.runner == Runner.QUESTIONS) {
        Muted(tr(when (pack.back) { Back.NO -> R.string.run_back_no; Back.YES -> R.string.run_back_yes; Back.SECTION -> R.string.run_back_part }))
        Muted(tr(if (pack.calculator) R.string.brief_calculator else R.string.brief_no_calculator))
    }
    pack.note?.let { Muted(it.of(lang)) }
}

@Composable
private fun Parts(pack: Pack, supply: List<Supply>, lang: Lang, picked: List<Int>?, onPick: (Int) -> Unit) { if (pack.sections.size > 1 || supply.any { it.short || it.seen > 0 }) InfoCard {
    if (picked != null) CardTitle(tr(R.string.brief_pick_skills, picked.size))
    pack.sections.forEachIndexed { i, s ->
        val there = supply.getOrNull(i); val line = listOfNotNull(s.count?.let { tr(R.string.run_questions, it).toString() }, s.seconds?.let { clockText(it.toLong()) }).joinToString(" · ")
        @Composable fun words() { Words(s.title.of(lang), weight = FontWeight.Medium); if (line.isNotEmpty()) Muted(line); if (there?.short == true) StatusLine(UiR.drawable.ic_warning, tr(R.string.brief_have, there.have ?: 0), App.colors.warn); if (there != null && there.seen > 0) Muted(tr(R.string.brief_seen, there.seen)) }
        if (picked == null) Column { words() } else Pick(i in picked, Mark.of(i in picked, null), several = true, open = true, onClick = { onPick(i) }) { Column(Modifier.weight(1f)) { words() } }
    }
} }

@Composable
private fun Factor(sheet: Boolean, factor: Double?, onFactor: (Double?) -> Unit) {
    val format = remember { NumberFormat.getNumberInstance() }; val reader = LocalContext.current.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    Words(tr(R.string.brief_time), weight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (f in listOf(1.0, 1.25, 1.5, 2.0) + listOfNotNull(null.takeIf { !sheet })) Chip("${format.format(f)}×", factor == f) { onFactor(f) }; if (!sheet) Chip(tr(UiR.string.no_time_limit), factor == null) { onFactor(null) } }
    if (factor != 1.0) Muted(tr(R.string.brief_time_note)); if (reader && !sheet) Muted(tr(R.string.brief_time_reader))
}

/** One easy question before the clock starts. It can be tried as often as the user likes. */
@Composable
private fun Example(made: Made) = InfoCard {
    var open by rememberSaveable { mutableStateOf(false) }; var answer by remember(made) { mutableStateOf(made.body.response.emptyAnswer()) }; var checked by remember(made) { mutableStateOf(false) }
    CardTitle(tr(R.string.brief_example)); Muted(tr(R.string.brief_example_text))
    SideButton(tr(if (open) R.string.brief_example_close else R.string.brief_example_open), Modifier.fillMaxWidth()) { open = !open }
    if (open) {
        QuestionPane(made.shared, made.body, made.type, answer, mode = if (checked) RenderMode.REVIEW else RenderMode.ANSWER, key = made.key.takeIf { checked }, task = made.task) { answer = it }
        if (checked) { val good = isRight(score(made.body, made.key, answer), made.key); StatusLine(if (good) UiR.drawable.ic_tick else UiR.drawable.ic_close, tr(if (good) UiR.string.answer_right else UiR.string.answer_wrong), if (good) App.colors.good else App.colors.bad); BlockView(made.why) }
        SideButton(tr(if (checked) R.string.brief_example_again else UiR.string.answer_check), Modifier.fillMaxWidth(), enabled = checked || made.body.response.isComplete(answer)) { if (checked) answer = made.body.response.emptyAnswer(); checked = !checked }
    }
}

@Composable
private fun Past(run: RunCard, onOpen: () -> Unit, onDelete: () -> Unit) = InfoCard(onClick = onOpen) {
    var ask by remember { mutableStateOf(false) }; val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Words(tr(R.string.brief_run, run.runNo, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(run.startedAt))), weight = FontWeight.Medium)
            Muted((if (run.points != null && run.max > 0) tr(R.string.brief_points, format.format(run.points), format.format(run.max)).toString() else tr(R.string.brief_no_points).toString()) + if (run.endState == EndState.INTERRUPTED) " · " + tr(R.string.brief_interrupted) else "")
        }
        IconAction(UiR.drawable.ic_clear, tr(R.string.brief_remove_run, run.runNo)) { ask = true }
    }
    if (ask) AskDialog(tr(R.string.brief_remove_ask), tr(R.string.brief_remove_text), tr(UiR.string.delete), onDismiss = { ask = false }, onYes = onDelete)
}

/** The bank is too small. The user decides, and nothing is filled up in silence. */
@Composable
private fun ShortDialog(pack: Pack, missing: List<Supply>, lang: Lang, onCancel: () -> Unit, onShorter: () -> Unit, onRepeats: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel, title = { Words(tr(R.string.short_title)) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (s in missing) Words("${pack.sections[s.part].title.of(lang)}: " + if (s.have == 0) tr(R.string.short_none) else if (s.want == null) tr(R.string.brief_have, s.have ?: 0) else tr(R.string.short_have, s.have ?: 0, s.want ?: 0)); Muted(tr(R.string.short_text)) } },
    confirmButton = { Column(horizontalAlignment = Alignment.End) { TextButton(onShorter) { Words(tr(R.string.short_shorter)) }; TextButton(onRepeats, enabled = missing.any { (it.have ?: 0) > 0 }) { Words(tr(R.string.short_repeat)) }; TextButton(onCancel) { Words(tr(UiR.string.cancel)) } } },
)
