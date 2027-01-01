package com.assessforge.proedge.feature.tapgrid

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.RunTimer
import com.assessforge.proedge.core.session.SoloRun
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.pack.RunMode
import id.psychotez.progress.ItemRow
import id.psychotez.tapgrid.Sheet
import id.psychotez.tapgrid.SheetResult
import id.psychotez.tapgrid.TILES
import id.psychotez.tapgrid.generateSheet
import id.psychotez.tapgrid.scoreSheet
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/** One sheet as it is saved, with every number on it, so that the score can always be worked out again. */
@Serializable
data class SheetState(val index: Int, val numbers: List<Int>, val selected: Set<Int> = emptySet(), val openedMs: Long = 0, val closedMs: Long? = null, val submitted: Boolean = false) {
    fun result(): SheetResult = scoreSheet(Sheet(index, 0, numbers), selected, openedMs, closedMs ?: openedMs, submitted)
}

/** @property checked training only: the sheet is closed and shows what was right */
@Serializable
data class GridState(val sheets: List<SheetState>, val of: Int, val timer: RunTimer, val begun: Boolean = false, val checked: Boolean = false, val paused: Boolean = false) { val sheet get() = sheets.last() }

@HiltViewModel
class TapGridModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    val runId: String = checkNotNull(saved["run"])
    data class Shown(val grid: GridState? = null, val training: Boolean = false, val over: Boolean = false, val saved: Boolean = false)
    private val mutableState = MutableStateFlow(Shown()); val state: StateFlow<Shown> = mutableState.asStateFlow()
    /** One observable value for each tile, so that a tap draws one tile and nothing else. */
    val tiles = mutableStateListOf<Boolean>().apply { repeat(TILES) { add(false) } }
    private var run: SoloRun? = null; private var next: SheetState? = null; private var changedAt = 0L

    init { viewModelScope.launch {
        val solo = store.solo(runId); if (solo == null) { mutableState.value = Shown(over = true, saved = true); return@launch }
        run = solo; val limit = solo.pack.seconds?.let { solo.scaled(it * 1000L) }
        val grid = solo.saved?.let { format.decodeFromString(GridState.serializer(), it) } ?: GridState(listOf(make(0)), solo.level(), RunTimer(limit).stop(0))
        show(grid, solo); tick(solo)
    } }

    private fun SoloRun.level() = session.level ?: pack.sizes.lastOrNull()?.n ?: id.psychotez.tapgrid.SHEETS
    private suspend fun make(index: Int) = withContext(Dispatchers.Default) { SheetState(index, generateSheet(index, checkNotNull(run).seed).numbers) }
    private fun show(grid: GridState, solo: SoloRun) {
        val before = mutableState.value.grid
        if (before?.sheet?.index != grid.sheet.index || before.checked != grid.checked) { changedAt = solo.now; for (i in 0 until TILES) tiles[i] = i in grid.sheet.selected }
        mutableState.value = Shown(grid, solo.mode == RunMode.TRAINING); solo.save { format.encodeToString(GridState.serializer(), grid) }
        if (next?.index != grid.sheets.size && grid.sheets.size < grid.of) viewModelScope.launch { next = make(grid.sheets.size) }
    }
    private fun change(f: (GridState, SoloRun) -> GridState) { val solo = run ?: return; val grid = mutableState.value.grid ?: return; if (!mutableState.value.over) show(f(grid, solo), solo) }

    private suspend fun tick(solo: SoloRun) { while (!mutableState.value.over) {
        val left = mutableState.value.grid?.timer?.remaining(solo.now)
        if (left != null && left <= 0) { close(submitted = false); return }
        delay(left?.coerceIn(10, 250) ?: 1_000)
    } }

    fun remaining(): Long? = run?.let { mutableState.value.grid?.timer?.remaining(it.now) }

    /** The clock starts when the first sheet is on the screen. A window that is too small does not start it. */
    fun begin() = change { g, solo -> if (g.begun) g else { val timer = g.timer.go(solo.now); solo.log("session_started"); g.copy(begun = true, timer = timer, sheets = g.sheets.dropLast(1) + g.sheet.copy(openedMs = timer.active(solo.now))) } }

    fun toggle(tile: Int, downMs: Long, upMs: Long) {
        val now = mutableState.value.grid ?: return; if (now.checked || now.paused || !now.begun || mutableState.value.over) return
        change { g, solo ->
            val on = tile !in g.sheet.selected; tiles[tile] = on
            solo.log("tile_toggled", g.sheet.index, """{"tile":$tile,"number":${g.sheet.numbers[tile]},"selected":$on,"downMs":${solo.at(downMs)},"upMs":${solo.at(upMs)}}""")
            g.copy(sheets = g.sheets.dropLast(1) + g.sheet.copy(selected = if (on) g.sheet.selected + tile else g.sheet.selected - tile))
        }
    }
    fun cancelled(tile: Int, downMs: Long) { run?.let { it.log("tap_cancelled", mutableState.value.grid?.sheet?.index ?: 0, """{"tile":$tile,"downMs":${it.at(downMs)}}""") } }

    /** Closes the sheet. A second press right after it does nothing, so nobody skips a sheet by accident. */
    fun next() { val solo = run ?: return; if (solo.now - changedAt >= GUARD_MS) viewModelScope.launch { close(submitted = true) } }

    private suspend fun close(submitted: Boolean) {
        val solo = run ?: return; var g = mutableState.value.grid ?: return; if (mutableState.value.over) return
        if (!g.checked) {
            val end = minOf(g.timer.active(solo.now), g.timer.limitMs ?: Long.MAX_VALUE); val sheet = g.sheet.copy(closedMs = end, submitted = submitted); val r = sheet.result()
            solo.log(if (submitted) "item_submitted" else "time_up", sheet.index, """{"hits":${r.hits},"misses":${r.misses},"falseTaps":${r.falseTaps},"activeMs":${r.activeMs}}""")
            g = g.copy(sheets = g.sheets.dropLast(1) + sheet); solo.saveItems(listOf(row(solo, sheet)))
            if (submitted && solo.mode == RunMode.TRAINING) { show(g.copy(checked = true, timer = g.timer.stop(solo.now)), solo); return }
        }
        if (!submitted || g.sheets.size >= g.of) { mutableState.value = mutableState.value.copy(over = true); solo.log("session_finished"); solo.finish(); mutableState.value = mutableState.value.copy(saved = true); return }
        val timer = g.timer.go(solo.now); val fresh = next?.takeIf { it.index == g.sheets.size } ?: make(g.sheets.size)
        show(g.copy(sheets = g.sheets + fresh.copy(openedMs = timer.active(solo.now)), checked = false, timer = timer), solo)
    }

    fun pause() = change { g, solo -> if (solo.mode != RunMode.TRAINING || g.paused) g else { solo.log("session_paused", g.sheet.index); g.copy(paused = true, timer = g.timer.stop(solo.now)) } }
    fun resume() = change { g, solo -> solo.log("session_resumed", g.sheet.index); g.copy(paused = false, timer = if (g.checked) g.timer else g.timer.go(solo.now)) }
    fun left() { run?.log(LiveRun.AWAY, mutableState.value.grid?.sheet?.index ?: 0); if (run?.mode == RunMode.TRAINING) pause() else change { g, _ -> g } }
    fun back() { run?.log(LiveRun.BACK, mutableState.value.grid?.sheet?.index ?: 0) }
    fun end() { viewModelScope.launch { val solo = run ?: return@launch; val g = mutableState.value.grid ?: return@launch; if (!g.checked && g.begun) solo.saveItems(listOf(row(solo, g.sheet.copy(closedMs = g.timer.active(solo.now))))); mutableState.value = mutableState.value.copy(over = true); solo.finish(id.psychotez.progress.EndState.INTERRUPTED); mutableState.value = mutableState.value.copy(saved = true) } }

    private fun row(solo: SoloRun, s: SheetState): ItemRow = solo.item(s.index, "sheet-${s.index + 1}", SKILL, format.encodeToString(JsonObject.serializer(), JsonObject(mapOf("numbers" to format.encodeToJsonElement(s.numbers)))), format.encodeToString(JsonObject.serializer(), JsonObject(mapOf("selected" to format.encodeToJsonElement(s.selected.sorted())))), s.openedMs, s.closedMs ?: s.openedMs, s.submitted, points = s.result().net.toDouble(), max = id.psychotez.tapgrid.TARGETS.toDouble())

    companion object {
        private const val GUARD_MS = 300L; const val SKILL = "spd.tap_grid"
        private val format = Json { ignoreUnknownKeys = true }
        /** The sheet of a saved row. */
        fun sheet(row: ItemRow): SheetState = SheetState(row.position, format.decodeFromJsonElement(format.parseToJsonElement(row.contentJson).let { (it as JsonObject).getValue("numbers") }), format.decodeFromJsonElement<List<Int>>((format.parseToJsonElement(row.answerJson ?: """{"selected":[]}""") as JsonObject).getValue("selected")).toSet(), row.openedMs, row.closedMs, row.submitted)
    }
}
