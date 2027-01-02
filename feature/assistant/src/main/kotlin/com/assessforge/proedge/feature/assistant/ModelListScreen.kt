package com.assessforge.proedge.feature.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiPlace
import id.psychotez.ai.provider

/** Names and prices change faster than an app. So each of them can be corrected here. */
@Composable
fun ModelListScreen(onBack: () -> Unit, model: ModelListModel = hiltViewModel()) {
    val list by model.now.collectAsStateWithLifecycle(); val known by model.known.collectAsStateWithLifecycle(); val held by model.held.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf<String?>(null) }; var reset by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(tr(R.string.ai_list), onBack) { modifier ->
        CardList(modifier) {
            item(key = "about") { Words(tr(R.string.ai_list_about)); Muted(tr(if (list.edited) R.string.ai_list_yours else R.string.ai_list_checked, list.checkedOn)) }
            for (p in listOf(AiPlace.CLAUDE, AiPlace.GEMINI)) {
                item(key = p.name) { InfoCard {
                    CardTitle(tr(p.label)); Address(list.info(p)?.base.orEmpty()) { model.address(p, it) }
                    for (m in list.models.filter { it.provider == p.provider }) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Words(m.name, Modifier.weight(1f), weight = FontWeight.SemiBold); IconAction(UiR.drawable.ic_edit, tr(R.string.ai_list_edit, m.name)) { open = if (open == m.id) null else m.id } }
                        if (open == m.id) Form(m, { model.remove(m.id); open = null }) { model.save(m.id, it); open = null } else Muted(if (m.live) tr(R.string.ai_list_minute, usd(m.usdPerMinuteIn), usd(m.usdPerMinuteOut)) else tr(R.string.ai_list_price, usd(m.usdIn), usd(m.usdOut)))
                    }
                    val fresh = "+${p.name}"; if (open == fresh) Form(AiModel("", p.provider!!, name = ""), null) { model.save(null, it); open = null } else Buttons { SideButton(tr(R.string.ai_list_add)) { open = fresh }; if (p in held) SideButton(tr(R.string.ai_list_ask)) { model.ask(p) } }
                    when (val k = known[p]) { Tried.Running -> LinearProgressIndicator(Modifier.fillMaxWidth()); is Tried.Failed -> WarningLine(tr(k.why.text, tr(p.label)))
                        is Tried.Fine -> { val others = k.names.filter { list.find(it) == null }; Muted(tr(if (others.isEmpty()) R.string.ai_list_nothing_new else R.string.ai_list_new)); Buttons { for (n in others.take(40)) SideButton(n) { model.save(null, AiModel(n, p.provider!!, live = "live" in n)); open = n } } }; null -> Unit }
                } }
            }
            if (list.edited) item(key = "reset") { SideButton(tr(R.string.ai_list_reset), Modifier.fillMaxWidth()) { reset = true } }
        }
    }
    if (reset) AskDialog(tr(R.string.ai_list_reset), tr(R.string.ai_list_reset_text), tr(R.string.ai_list_reset_yes), onDismiss = { reset = false }, onYes = model::reset)
}

@Composable
private fun Address(base: String, onSave: (String) -> Unit) {
    var text by rememberSaveable(base) { mutableStateOf(base) }; val good = text.trim().matches(Regex("https://[A-Za-z0-9.-]+(:\\d{1,5})?(/[A-Za-z0-9._/-]*)?"))
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.ai_list_address)) }, singleLine = true, isError = !good, keyboardOptions = PLAIN)
    if (!good) WarningLine(tr(R.string.ai_list_https)) else if (text.trim().trimEnd('/') != base) MainButton(tr(R.string.ai_save)) { onSave(text) }
}

@Composable
private fun Form(m: AiModel, onRemove: (() -> Unit)?, onSave: (AiModel) -> Unit) {
    var id by rememberSaveable { mutableStateOf(m.id) }; var name by rememberSaveable { mutableStateOf(m.name) }; var live by rememberSaveable { mutableStateOf(m.live) }
    var into by rememberSaveable { mutableStateOf(number(if (m.live) m.usdPerMinuteIn else m.usdIn)) }; var out by rememberSaveable { mutableStateOf(number(if (m.live) m.usdPerMinuteOut else m.usdOut)) }; val a = price(into); val b = price(out); val good = id.trim().matches(Regex("[A-Za-z0-9._:/-]{1,100}"))
    OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.ai_list_id)) }, singleLine = true, isError = !good, keyboardOptions = PLAIN); OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.ai_list_name)) }, singleLine = true)
    if (m.provider == AiPlace.GEMINI.provider) SwitchRow(tr(R.string.ai_list_live), live) { live = it }
    Words(tr(if (live) R.string.ai_list_per_minute else R.string.ai_list_per_million))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(into, { into = it }, Modifier.weight(1f), label = { Words(tr(R.string.ai_list_in)) }, singleLine = true, isError = a == null, keyboardOptions = NUMBER); OutlinedTextField(out, { out = it }, Modifier.weight(1f), label = { Words(tr(R.string.ai_list_out)) }, singleLine = true, isError = b == null, keyboardOptions = NUMBER) }
    Buttons {
        MainButton(tr(R.string.ai_save), enabled = good && a != null && b != null) { val x = m.copy(id = id.trim(), name = name.trim().ifEmpty { id.trim() }, live = live); onSave(if (live) x.copy(usdPerMinuteIn = a!!, usdPerMinuteOut = b!!, usdIn = 0.0, usdOut = 0.0) else x.copy(usdIn = a!!, usdOut = b!!, usdPerMinuteIn = 0.0, usdPerMinuteOut = 0.0)) }
        if (onRemove != null) SideButton(tr(UiR.string.delete), onClick = onRemove)
    }
}
private fun number(v: Double) = if (v == 0.0) "0" else v.toBigDecimal().stripTrailingZeros().toPlainString()
private fun price(text: String) = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..10_000.0 }
private val PLAIN = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri); private val NUMBER = KeyboardOptions(keyboardType = KeyboardType.Decimal)
