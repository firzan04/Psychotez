package com.assessforge.proedge.assets

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.HealReport
import com.assessforge.proedge.core.assets.ImportStatus
import com.assessforge.proedge.core.assets.PackCategory
import com.assessforge.proedge.core.assets.PackNotifications
import com.assessforge.proedge.core.assets.PackStatus
import com.assessforge.proedge.core.assets.StorageRoot
import com.assessforge.proedge.core.assets.StorageRootProvider
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.database.StorageTier
import com.assessforge.proedge.core.nativeai.LlamaEvaluator
import com.assessforge.proedge.core.nativeai.SamplingOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class AssetStudioViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val packs: AssetPackRepository,
    private val storage: StorageRootProvider,
    private val notifications: PackNotifications,
) : ViewModel() {
    /** A short question to an installed language model, to see that it runs and how fast. */
    data class ModelTest(val packId: String, val answer: String = "", val tokensPerSecond: Double? = null, val error: String? = null, val running: Boolean = true)

    data class State(
        val packs: List<PackStatus> = emptyList(),
        val roots: List<StorageRoot> = emptyList(),
        val settings: StorageRootProvider.Settings = StorageRootProvider.Settings(StorageTier.INTERNAL, true),
        val import: ImportStatus? = null,
        val healing: Boolean = false,
        val healed: HealReport? = null,
        val modelTest: ModelTest? = null,
        val canNotify: Boolean = true,
        val memoryGb: Double = 8.0,
    ) {
        val recommended get() = packs.filter { it.pack.recommended && it.row.state != PackState.COMPLETED }
        val missing get() = packs.filter { it.row.state != PackState.COMPLETED }
    }

    sealed interface Action {
        data class Download(val packId: String, val clean: Boolean = false) : Action
        data class DownloadAll(val packIds: List<String>) : Action
        data class Cancel(val packId: String) : Action
        data class Delete(val packId: String) : Action
        data class Import(val uri: Uri) : Action
        data class SelectStorage(val tier: StorageTier) : Action
        data class SetWifiOnly(val on: Boolean) : Action
        data class TestModel(val packId: String) : Action
        data object SelfHeal : Action
        data object DismissMessages : Action
        data object Resumed : Action
    }

    private data class Extras(val healing: Boolean = false, val healed: HealReport? = null, val modelTest: ModelTest? = null, val canNotify: Boolean = true, val refresh: Int = 0)

    private val extras = MutableStateFlow(Extras(canNotify = notifications.canTellWhenDone()))

    /** Free space only changes in a way that matters when a pack comes, goes, or when the user comes back. */
    private val roots = combine(packs.packs.map { all -> all.map { it.row.state } }.distinctUntilChanged(), extras.map { it.refresh }.distinctUntilChanged()) { _, _ -> storage.roots() }
        .flowOn(Dispatchers.IO)

    private val memoryGb = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem / 1e9

    val state: StateFlow<State> = combine(packs.packs, roots, storage.settings, packs.importStatus, extras) { all, roots, settings, import, extras ->
        State(all, roots, settings, import, extras.healing, extras.healed, extras.modelTest, extras.canNotify, memoryGb)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    fun onAction(action: Action) {
        viewModelScope.launch {
            when (action) {
                is Action.Download -> packs.download(action.packId, action.clean)
                is Action.DownloadAll -> packs.downloadAll(action.packIds)
                is Action.Cancel -> packs.cancel(action.packId)
                is Action.Delete -> packs.delete(action.packId)
                is Action.Import -> packs.importFile(action.uri)
                is Action.SelectStorage -> storage.select(action.tier)
                is Action.SetWifiOnly -> packs.setWifiOnly(action.on)
                is Action.TestModel -> testModel(action.packId)
                Action.SelfHeal -> heal()
                Action.DismissMessages -> { extras.update { it.copy(healed = null, modelTest = null) }; packs.clearImportStatus() }
                Action.Resumed -> extras.update { it.copy(canNotify = notifications.canTellWhenDone(), refresh = it.refresh + 1) }
            }
        }
    }

    private suspend fun heal() {
        if (extras.value.healing) return
        extras.update { it.copy(healing = true, healed = null) }
        val report = packs.selfHeal(deep = true)
        extras.update { it.copy(healing = false, healed = report, refresh = it.refresh + 1) }
    }

    private suspend fun testModel(packId: String) {
        if (extras.value.modelTest?.running == true) return
        val status = state.value.packs.find { it.pack.id == packId && it.pack.category == PackCategory.LLM } ?: return
        val file = File(status.row.localDirPath ?: return, status.pack.fileName)
        fun show(test: ModelTest) = extras.update { it.copy(modelTest = test) }
        show(ModelTest(packId))
        withContext(Dispatchers.Default) {
            try {
                LlamaEvaluator.open(file, File(context.applicationInfo.nativeLibraryDir), contextSize = 1024).use { model ->
                    var answer = ""
                    model.generate(TEST_SYSTEM, TEST_QUESTION, options = SamplingOptions(maxTokens = 60)) { piece ->
                        answer += piece
                        show(ModelTest(packId, answer))
                        true
                    }
                    show(ModelTest(packId, answer.trim(), tokensPerSecond = model.stats.tokensPerSecond, running = false))
                }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (error: Exception) {
                show(ModelTest(packId, error = error.message ?: error::class.simpleName, running = false))
            }
        }
    }

    private companion object {
        const val TEST_SYSTEM = "Jawab dalam bahasa Indonesia, satu kalimat pendek."
        const val TEST_QUESTION = "Sebutkan satu tips agar tenang saat tes psikologi."
    }
}
