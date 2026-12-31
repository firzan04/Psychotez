package com.assessforge.proedge.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.AudioRoute
import com.assessforge.proedge.core.audio.FocusState
import com.assessforge.proedge.core.audio.SpeechResult
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.AudioHealthRow
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class AudioHealthViewModel @Inject constructor(
    private val engine: UnifiedAudioEngine,
    private val registry: AudioHealthRegistry,
) : ViewModel() {
    data class Output(val route: AudioRoute, val focus: FocusState, val sampleRate: Int, val preferSystem: Boolean)

    /** @property playing id of the line that is heard now */
    data class Test(val checking: Boolean = false, val playing: String? = null, val played: String? = null, val result: SpeechResult? = null, val error: String? = null)

    data class State(val output: Output? = null, val rows: List<AudioHealthRow> = emptyList(), val test: Test = Test())

    sealed interface Action {
        data object CheckAll : Action
        data class Play(val row: AudioHealthRow) : Action
        data object Stop : Action
        data class PreferSystemVoice(val on: Boolean) : Action
    }

    private val test = MutableStateFlow(Test())
    private var playJob: Job? = null

    private val output = combine(engine.route, engine.focusState, engine.preferSystemVoice) { route, focus, prefer -> Output(route, focus, engine.outputSampleRate, prefer) }

    val state: StateFlow<State> = combine(output, registry.rows, test) { output, rows, test -> State(output, rows, test) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    fun onAction(action: Action) {
        when (action) {
            Action.CheckAll -> checkAll()
            is Action.Play -> play(action.row)
            Action.Stop -> engine.stop()
            is Action.PreferSystemVoice -> engine.setPreferSystemVoice(action.on)
        }
    }

    private fun checkAll() {
        if (test.value.checking) return
        test.update { Test(checking = true) }
        viewModelScope.launch {
            try {
                registry.check(deep = true)
            } finally {
                test.update { it.copy(checking = false) }
            }
        }
    }

    private fun play(row: AudioHealthRow) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            test.update { it.copy(playing = row.voiceOrSfxId, played = null, result = null, error = null) }
            try {
                val result = registry.testPlay(row)
                test.update { it.copy(playing = null, played = row.voiceOrSfxId, result = result) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (error: Exception) {
                test.update { it.copy(playing = null, played = row.voiceOrSfxId, error = error.message ?: error::class.simpleName) }
            }
        }
    }

    override fun onCleared() = engine.stop()
}
