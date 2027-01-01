package com.assessforge.proedge.feature.assistant

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.ai.KeySafe
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.NoScreenshots
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiPlace
import id.psychotez.ai.Usage

/** First the two notices, then the key, then the model. Screenshots are off on this page. */
@Composable
fun KeyScreen(go: AssistantNavigation, model: KeyModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); val tried by model.tried.collectAsStateWithLifecycle(); val unsaved by model.unsaved.collectAsStateWithLifecycle(); val place = model.place; var delete by rememberSaveable { mutableStateOf(false) }; val context = LocalContext.current; NoScreenshots(true)
    ScreenFrame(tr(place.label), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        val accepted = s.choices.billingRead && place in s.choices.privacyRead
        CardList(modifier) {
            item(key = "notices") { InfoCard {
                CardTitle(tr(R.string.ai_notice_costs)); Words(tr(R.string.ai_notice_billing)); SideButton(tr(R.string.ai_open_console)) { context.startActivity(Intent(Intent.ACTION_VIEW, place.console.toUri())) }
                CardTitle(tr(R.string.ai_notice_sent)); Words(tr(R.string.ai_notice_privacy, tr(place.company))); if (s.now?.kept == true) Words(tr(R.string.ai_notice_kept, s.now.name)); if (place == AiPlace.GEMINI) Words(tr(R.string.ai_notice_unpaid))
                if (accepted) StatusLine(UiR.drawable.ic_check, tr(R.string.ai_notice_read), App.colors.good) else MainButton(tr(R.string.ai_notice_accept), Modifier.fillMaxWidth(), onClick = model::accept)
            } }
            if (!accepted) return@CardList
            item(key = "key") { InfoCard {
                CardTitle(tr(R.string.ai_key)); if (s.ending != null) { StatusLine(UiR.drawable.ic_check, tr(R.string.ai_key_saved, s.ending), App.colors.good); Buttons { SideButton(tr(R.string.ai_test), onClick = model::test); SideButton(tr(R.string.ai_key_delete)) { delete = true } } } else Entry(unsaved, model::save)
                when (val t = tried) { Tried.Running -> LinearProgressIndicator(Modifier.fillMaxWidth()); is Tried.Failed -> WarningLine(tr(t.why.text, tr(place.label))); is Tried.Fine -> { StatusLine(UiR.drawable.ic_tick, tr(R.string.ai_key_works), App.colors.good); if (s.now != null && s.now.id !in t.names) WarningLine(tr(R.string.ai_model_gone, s.now.name)) }; null -> Unit }
                Muted(tr(R.string.ai_key_safe))
            } }
            if (place == AiPlace.GEMINI) item(key = "paid") { InfoCard { SwitchRow(tr(R.string.ai_paid), s.choices.geminiPaid, text = tr(R.string.ai_paid_text), onChange = model::paid) } }
            item(key = "models") { InfoCard { CardTitle(tr(R.string.ai_model)); for (m in s.models) Model(m, m.id == s.now?.id) { model.use(m) }; Muted(tr(R.string.ai_model_guess)); SideButton(tr(R.string.ai_list_open), onClick = go::models) } }
            if (place == AiPlace.GEMINI && s.live.isNotEmpty()) item(key = "live") { InfoCard {
                SwitchRow(tr(R.string.ai_live), s.choices.live, text = tr(R.string.ai_live_text), enabled = s.choices.geminiPaid, onChange = model::live); if (!s.choices.geminiPaid) Muted(tr(R.string.ai_live_paid)); if (s.choices.live && s.live.size > 1) for (m in s.live) Model(m, m.id == s.liveNow?.id) { model.use(m) }
            } }
        }
    }
    if (delete) AskDialog(tr(R.string.ai_key_delete_ask), tr(R.string.ai_key_delete_text), tr(UiR.string.delete), onDismiss = { delete = false }, onYes = model::delete)
}
private val AiPlace.company get() = if (this == AiPlace.GEMINI) R.string.ai_company_google else R.string.ai_company_anthropic

/** What is typed here is never saved with the page, so it is gone when Android closes the app. */
@Composable
private fun Entry(unsaved: Boolean, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf(false) }
    OutlinedTextField(text, { text = it; wrong = false }, Modifier.fillMaxWidth().semantics { password() }, label = { Words(tr(R.string.ai_key_field)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
    if (wrong) WarningLine(tr(R.string.ai_key_wrong)); if (unsaved) WarningLine(tr(R.string.ai_key_unsaved))
    MainButton(tr(R.string.ai_key_save), Modifier.fillMaxWidth(), enabled = text.isNotBlank()) { if (KeySafe.looksRight(text)) { onSave(text); text = "" } else wrong = true }
}

@Composable
private fun Model(m: AiModel, chosen: Boolean, onUse: () -> Unit) = Row(Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onUse).defaultMinSize(minHeight = 56.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(chosen, null); Column(Modifier.weight(1f)) { Words(m.name, weight = FontWeight.SemiBold); Muted(if (m.live) tr(R.string.ai_price_live, usd(m.cost(300, 180))) else tr(R.string.ai_price, cents(m.cost(EXPLANATION)), cents(m.cost(RATING)))) }
}
// About what a request costs. The real tokens are counted afterwards.
private val EXPLANATION = Usage(700, 600); private val RATING = Usage(1_700, 1_500)
private fun cents(v: Double) = if (v < 0.001) "$%.4f".format(v) else "$%.3f".format(v)
