package com.assessforge.proedge.feature.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.pack.Pack
import id.psychotez.pack.PackGroup
import id.psychotez.pack.PackJson
import id.psychotez.pack.Runner
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where this feature leads. The app knows the routes, a feature does not. */
interface PracticeNavigation {
    fun back()
    fun brief(packId: String)
    fun edit(packId: String)
    fun run(runner: Runner, runId: String)
    fun result(runner: Runner, runId: String)
    fun library()
    fun sounds()
    fun forms()
    fun personality()
    fun interviews()
}

data class OpenRun(val runId: String, val pack: Pack)

@HiltViewModel
class PackListModel @Inject constructor(private val content: PracticeContent, private val store: RunStore) : ViewModel() {
    data class State(val packs: List<Pack> = emptyList(), val own: List<Pack> = emptyList(), val open: OpenRun? = null, val few: Boolean = false)
    /** Null until everything is there, so that no card jumps away under the finger. */
    val state = combine(store.ownPacks, store.openRun, store.onlySamples) { own, run, few -> State(content.packs, own, run?.let { OpenRun(it.runId, PackJson.decodeFromString(Pack.serializer(), it.packJson)) }, few) }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun stop(runId: String) { viewModelScope.launch { store.interrupt(runId) } }
}

@Composable
fun PackListScreen(go: PracticeNavigation, language: @Composable RowScope.() -> Unit, snackbar: SnackbarHostState, model: PackListModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val lang = langOf()
    ScreenFrame(tr(R.string.packs_title), actions = language, snackbar = snackbar) { modifier ->
        val state = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        CardList(modifier) {
            state.open?.let { run -> item(key = "open") {
                InfoCard(border = App.colors.accent) {
                    CardTitle(tr(R.string.packs_open)); Words(run.pack.title.of(lang))
                    MainButton(tr(R.string.packs_continue), Modifier.fillMaxWidth()) { go.run(run.pack.runner, run.runId) }
                    SideButton(tr(R.string.packs_stop), Modifier.fillMaxWidth()) { model.stop(run.runId) }
                }
            } }
            if (state.few) item(key = "few") { InfoCard(border = App.colors.accent) { CardTitle(tr(R.string.packs_few)); Words(tr(R.string.packs_few_text)); MainButton(tr(R.string.packs_few_open), Modifier.fillMaxWidth(), onClick = go::library) } }
            // Each question file is a part of its own, under the name that it gives itself.
            for ((from, packs) in state.own.groupBy { it.from }.entries.sortedBy { it.key == null }) {
                item(key = "own ${from?.en}") { SectionTitle(from?.of(lang) ?: tr(R.string.packs_own)) }
                for (p in packs) item(key = p.id) { PackCard(p) { go.brief(p.id) } }
            }
            item(key = "interviews") { InfoCard(onClick = go::interviews) { Words(tr(R.string.packs_interviews), weight = FontWeight.SemiBold); Muted(tr(R.string.packs_interviews_text)) } }
            item(key = "personality") { InfoCard(onClick = go::personality) { Words(tr(R.string.packs_personality), weight = FontWeight.SemiBold); Muted(tr(R.string.packs_personality_text)) } }
            for ((group, name) in listOf(PackGroup.SHORT to R.string.packs_short, PackGroup.COMPANY to R.string.packs_company, PackGroup.GAMES to R.string.packs_games, PackGroup.WORK to R.string.packs_work, PackGroup.PAPER to R.string.packs_paper)) {
                item(key = group.name) { SectionTitle(tr(name)) }
                if (group == PackGroup.COMPANY) item(key = "company-note") { Muted(tr(R.string.packs_company_note)) }
                for (p in state.packs.filter { it.group == group }) item(key = p.id) { PackCard(p) { go.brief(p.id) } }
                if (group == PackGroup.WORK) item(key = "forms") { InfoCard(onClick = go::forms) { Words(tr(R.string.packs_forms), weight = FontWeight.SemiBold); Muted(tr(R.string.packs_forms_text)) } }
            }
        }
    }
}

@Composable
private fun PackCard(pack: Pack, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Words(pack.title.of(langOf()), weight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Muted(listOfNotNull(pack.formatOf?.let { tr(R.string.packs_format, it).toString() }, size(pack)).joinToString(" · ")) }
}

/** Such as "30 questions · 18:00". */
@Composable
internal fun size(pack: Pack): String? {
    val seconds = if (pack.sizes.size > 1) null else pack.totalSeconds
    return listOfNotNull(if (pack.screen == "skills") null else pack.questions?.let { tr(R.string.run_questions, it).toString() }, seconds?.let { clockText(it.toLong()) } ?: pack.sizes.takeIf { it.size > 1 }?.let { "${clockText(it.first().seconds.toLong())}–${clockText(it.last().seconds.toLong())}" }).joinToString(" · ").ifEmpty { null }
}
