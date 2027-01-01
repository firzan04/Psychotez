package com.assessforge.proedge.feature.games.style

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SoloResult
import com.assessforge.proedge.core.session.SoloRun
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.games.GameRecord
import id.psychotez.games.StyleGame
import id.psychotez.progress.EndState
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where the user is in a set of games. A game that is open when the app closes starts again. */
@Serializable data class GamesState(val at: Int = 0, val slow: Boolean = false)
/** What a saved row says about the game beside the record itself. */
@Serializable data class GameAbout(val game: String, val seed: Long, val slow: Boolean)

internal val GamesJson = Json { ignoreUnknownKeys = true }
internal fun gamesOf(screen: String?) = if (screen == "tasks") StyleGame.TASKS else StyleGame.CORE

@HiltViewModel
class GamesModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    val runId: String = checkNotNull(saved["run"])
    enum class Step { INTRO, PLAY, AFTER }
    /** @property again the game was left and starts from its beginning */
    data class Shown(val games: List<StyleGame> = emptyList(), val now: GamesState = GamesState(), val step: Step = Step.INTRO, val record: GameRecord? = null, val seed: Long = 0, val again: Boolean = false, val over: Boolean = false, val saved: Boolean = false) { val game get() = games.getOrNull(now.at) }
    private val mutableState = MutableStateFlow(Shown()); val state: StateFlow<Shown> = mutableState.asStateFlow()
    private var run: SoloRun? = null; private var openedAt = 0L; private var tries = 0

    init { viewModelScope.launch {
        val solo = store.solo(runId); if (solo == null) { mutableState.value = Shown(over = true, saved = true); return@launch }
        run = solo; show(solo.saved?.let { GamesJson.decodeFromString(GamesState.serializer(), it) } ?: GamesState(), gamesOf(solo.pack.screen))
    } }
    private fun show(now: GamesState, games: List<StyleGame>) { val solo = run ?: return; solo.save { GamesJson.encodeToString(GamesState.serializer(), now) }; mutableState.value = Shown(games, now, seed = solo.seed * 31 + now.at) }

    fun slow(on: Boolean) = mutableState.update { it.copy(now = it.now.copy(slow = on)) }
    fun play() { openedAt = run?.now ?: 0; mutableState.update { it.copy(step = Step.PLAY, again = false, seed = it.seed + tries++ * 7919L) } }
    fun done(record: GameRecord) {
        val solo = run ?: return; val s = state.value; val game = s.game ?: return; if (s.step != Step.PLAY) return
        mutableState.update { it.copy(step = Step.AFTER, record = record) }
        val row = solo.item(s.now.at, game.id, "game.${game.id}", GamesJson.encodeToString(GameAbout.serializer(), GameAbout(game.id, s.seed, s.now.slow)), GamesJson.encodeToString(GameRecord.serializer(), record), openedAt, solo.now)
        viewModelScope.launch { solo.saveItems(listOf(row)); solo.save { GamesJson.encodeToString(GamesState.serializer(), s.now.copy(at = s.now.at + 1)) } }
    }
    /** The next game, also when this one was skipped. */
    fun next() { val s = state.value; if (s.now.at + 1 >= s.games.size) finish(EndState.FINISHED) else { tries = 0; show(s.now.copy(at = s.now.at + 1), s.games) } }
    fun finish(how: EndState) { val solo = run ?: return; if (state.value.over) return; mutableState.update { it.copy(over = true) }; viewModelScope.launch { solo.finish(how); mutableState.update { it.copy(saved = true) } } }
    /** Nobody can play a timed game while the app is in the background, so it starts again. */
    fun left() { run?.log(LiveRun.AWAY, state.value.now.at); mutableState.update { if (it.step == Step.PLAY) it.copy(step = Step.INTRO, again = true) else it } }
    fun back() { run?.log(LiveRun.BACK, state.value.now.at) }
}

class GamesResult(val run: SoloResult) { val games: List<Triple<StyleGame, GameRecord, Boolean>> = run.items.mapNotNull { row -> val about = GamesJson.decodeFromString(GameAbout.serializer(), row.contentJson); row.answerJson?.let { Triple(StyleGame.of(about.game), GamesJson.decodeFromString(GameRecord.serializer(), it), about.slow) } } }

@HiltViewModel
class GamesResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val mutableResult = MutableStateFlow<GamesResult?>(null); val result = mutableResult.asStateFlow()
    /** This run and finished ones of the same games before it, the oldest first. */
    private val mutableRuns = MutableStateFlow<List<GamesResult>>(emptyList()); val runs = mutableRuns.asStateFlow()
    init { viewModelScope.launch(Dispatchers.Default) { val r = store.soloResult(runId)?.let(::GamesResult) ?: return@launch; mutableResult.value = r; mutableRuns.value = store.soloBefore(r.run, 11).map(::GamesResult).reversed() + r } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
}
