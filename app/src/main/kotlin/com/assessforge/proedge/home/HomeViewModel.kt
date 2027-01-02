package com.assessforge.proedge.home

import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.PackNotifications
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.nativeai.CpuInfo
import com.assessforge.proedge.core.nativeai.NativeRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class HomeViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val packs: AssetPackRepository,
    private val notifications: PackNotifications,
) : ViewModel() {
    data class ReadyPackName(val id: String, val name: String)
    data class PhoneState(val canNotify: Boolean = true, val batteryFree: Boolean = true)
    data class AiState(val status: NativeRuntime.AiStatus, val cpu: CpuInfo)

    data class State(
        val ready: Int = 0,
        val total: Int = 0,
        val working: Int = 0,
        val failed: Int = 0,
        val justReady: List<ReadyPackName> = emptyList(),
        val phone: PhoneState = PhoneState(),
        val ai: AiState? = null,
    )

    sealed interface Action {
        data class ReadyPackSeen(val id: String) : Action

        /** The user may come back from the system settings. */
        data object Resumed : Action
    }

    private val phone = MutableStateFlow(PhoneState())

    /** Loading the libraries takes a moment, so it does not happen on the main thread. */
    private val ai = flow {
        emit(null)
        emit(AiState(NativeRuntime.ai, NativeRuntime.cpu))
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<State> = combine(packs.packs, phone, ai) { all, phone, ai ->
        State(
            ready = all.count { it.row.state == PackState.COMPLETED },
            total = all.size,
            working = all.count { it.row.state.isWorking },
            failed = all.count { it.row.state.isFailed },
            justReady = all.filter { it.row.state == PackState.COMPLETED && !it.row.completionSeen }.map { ReadyPackName(it.pack.id, it.pack.name) },
            phone = phone, ai = ai,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    fun onAction(action: Action) {
        when (action) {
            is Action.ReadyPackSeen -> viewModelScope.launch { packs.markCompletionSeen(action.id) }
            Action.Resumed -> viewModelScope.launch { phone.value = withContext(Dispatchers.IO) { readPhone() } }
        }
    }

    private fun readPhone(): PhoneState {
        notifications.createChannels()
        return PhoneState(
            canNotify = notifications.canTellWhenDone(),
            batteryFree = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        )
    }
}
