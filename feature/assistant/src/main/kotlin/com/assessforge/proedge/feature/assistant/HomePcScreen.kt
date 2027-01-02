package com.assessforge.proedge.feature.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.ai.JobKind
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiPlace

/** A server such as Ollama or LM Studio in the same Wi-Fi. */
@Composable
fun HomePcScreen(go: AssistantNavigation, model: HomePcModel = hiltViewModel()) {
    val loaded by model.choices.collectAsStateWithLifecycle(); val tried by model.tried.collectAsStateWithLifecycle(); val job by model.job.collectAsStateWithLifecycle(); val lang = langOf()
    ScreenFrame(tr(R.string.ai_place_home), go::back) { modifier ->
        val c = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; var address by rememberSaveable(c.home) { mutableStateOf(c.home.orEmpty()) }; val t = tried
        CardList(modifier) {
            item(key = "about") { Words(tr(R.string.ai_home_about)); Muted(tr(R.string.ai_home_open)) }
            item(key = "address") { InfoCard {
                OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.ai_home_address)) }, placeholder = { Words("192.168.1.20:11434") }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
                MainButton(tr(R.string.ai_home_find), Modifier.fillMaxWidth(), enabled = address.isNotBlank() && t != Tried.Running) { model.find(address) }
                when (t) { Tried.Running -> LinearProgressIndicator(Modifier.fillMaxWidth()); is Tried.Failed -> WarningLine(tr(t.why.text, tr(R.string.ai_place_home))); is Tried.Fine -> if (t.names.isEmpty() && t.seconds == null) WarningLine(tr(R.string.ai_home_no_models)) else t.seconds?.let { StatusLine(UiR.drawable.ic_tick, tr(R.string.ai_home_works, "%.1f".format(it)), App.colors.good) }; null -> Unit }
            } }
            val names = ((t as? Tried.Fine)?.names.orEmpty() + listOfNotNull(c.homeModel)).distinct()
            if (names.isNotEmpty()) item(key = "models") { InfoCard {
                CardTitle(tr(R.string.ai_model)); if (c.homeModel == null) Muted(tr(R.string.ai_home_pick))
                for (n in names) Row(Modifier.fillMaxWidth().selectable(n == c.homeModel, enabled = t != Tried.Running, role = Role.RadioButton) { model.use(n, lang) }.defaultMinSize(minHeight = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(n == c.homeModel, null); Words(n, Modifier.weight(1f)) }
            } }
            if (c.home != null && c.homeModel != null) item(key = "rater") { InfoCard { Rater(c.raters[AiDesk.raterId(AiPlace.HOME, c.homeModel!!)], job?.takeIf { it.kind == JobKind.RATER_CHECK && it.id == AiPlace.HOME.name }, job == null, tr(R.string.ai_rater_home), model::checkRater, model::stop) } }
            if (c.home != null) item(key = "forget") { SideButton(tr(R.string.ai_home_forget), Modifier.fillMaxWidth(), onClick = model::forget) }
        }
    }
}
