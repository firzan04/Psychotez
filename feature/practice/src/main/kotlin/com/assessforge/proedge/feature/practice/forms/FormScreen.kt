package com.assessforge.proedge.feature.practice.forms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Fact
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.RunButtons
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.forms.FieldError
import id.psychotez.forms.FieldType
import id.psychotez.forms.FormField
import id.psychotez.forms.FormPage
import id.psychotez.forms.FormSystem
import id.psychotez.forms.PageKind
import id.psychotez.forms.errors
import id.psychotez.forms.outcome
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is typed lives only in the state of this screen. It is gone when the screen closes, unless the user saves it. */
@HiltViewModel
class FormModel @Inject constructor(private val saved: SavedStateHandle, content: PracticeContent, private val drafts: FormDrafts) : ViewModel() {
    data class State(val system: FormSystem, val values: Map<String, String> = emptyMap(), val page: Int = 0, val errors: Map<String, FieldError> = emptyMap(), val sent: Boolean = false, val kept: Boolean = false) {
        fun value(f: FormField) = values[f.id] ?: f.fill
        val now: FormPage get() = system.pages[page]
    }
    private val id: String = checkNotNull(saved["form"]); private val mutableState = MutableStateFlow<State?>(null); val state = mutableState.asStateFlow()
    init { viewModelScope.launch {
        val system = withContext(Dispatchers.IO) { content.forms.first { it.id == id } }; val typed: Map<String, String>? = saved[VALUES] ?: if (saved.get<Boolean>("kept") == true) drafts.read(id) else null
        mutableState.value = State(system, typed.orEmpty(), (saved[PAGE] ?: 0).coerceIn(system.pages.indices), sent = saved[SENT] ?: false)
    } }
    private fun set(f: (State) -> State) { val next = mutableState.value?.let(f) ?: return; mutableState.value = next; saved[VALUES] = HashMap(next.values); saved[PAGE] = next.page; saved[SENT] = next.sent }

    fun type(f: FormField, value: String) = set { it.copy(values = it.values + (f.id to value), errors = it.errors - f.id, kept = false) }
    fun next() = set { s -> val wrong = s.now.errors(s.values); if (wrong.isNotEmpty()) s.copy(errors = wrong) else if (s.page == s.system.pages.lastIndex) s.copy(sent = true) else s.copy(page = s.page + 1, errors = emptyMap()) }
    fun go(page: Int) = set { it.copy(page = page, errors = emptyMap()) }
    fun again() = set { State(it.system) }
    fun change() = set { it.copy(sent = false) }
    fun keep() { viewModelScope.launch { val s = mutableState.value ?: return@launch; drafts.keep(id, s.values); set { it.copy(kept = true) } } }
    private companion object { const val VALUES = "values"; const val PAGE = "page"; const val SENT = "sent" }
}

/** @param onCv opens the check of a CV with the advert of this form */
@Composable
fun FormScreen(onBack: () -> Unit, onCv: (String) -> Unit, model: FormModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val s = state; val lang = langOf(); var leave by rememberSaveable { mutableStateOf(false) }
    if (s == null) { ScreenFrame("", onBack) { CircularProgressIndicator(it.padding(32.dp)) }; return }
    val back: () -> Unit = { if (s.sent) { if (s.kept || s.values.isEmpty()) onBack() else leave = true } else if (s.page > 0) model.go(s.page - 1) else if (s.values.isEmpty()) onBack() else leave = true }
    BackHandler(onBack = back)
    if (leave) AskDialog(tr(R.string.form_leave_title), tr(R.string.form_leave_text), tr(R.string.form_leave), onDismiss = { leave = false }, onYes = onBack)
    if (s.sent) { ScreenFrame(tr(R.string.form_other_side), back, bottom = { RunButtons { SideButton(tr(R.string.form_again), Modifier.weight(1f)) { model.again() }; MainButton(tr(if (s.kept) R.string.form_kept else R.string.form_keep), Modifier.weight(1f), enabled = !s.kept) { model.keep() } } }) { OutcomeView(s, lang, it, model::change) { onCv(s.system.id) } }; return }
    val last = s.page == s.system.pages.lastIndex
    ScreenFrame(s.now.title.of(lang), back, bottom = { RunButtons { if (s.page > 0) SideButton(tr(UiR.string.back), Modifier.weight(1f)) { model.go(s.page - 1) }; MainButton(tr(if (last) R.string.form_send else R.string.form_next), Modifier.weight(1f)) { model.next() } } }) { modifier ->
        Column(modifier) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { LinearProgressIndicator({ (s.page + 1f) / s.system.pages.size }, Modifier.fillMaxWidth()); Muted(tr(R.string.form_step, s.page + 1, s.system.pages.size, s.system.job.company)) }
            PageView(s, lang, model)
        }
    }
}

@Composable
private fun PageView(s: FormModel.State, lang: Lang, model: FormModel) {
    val list = rememberLazyListState(); val page = s.now; val calm = App.calm; LaunchedEffect(s.page) { list.scrollToItem(0) }
    // The first field with a mistake comes into view.
    LaunchedEffect(s.errors.keys.isNotEmpty()) { page.fields.indexOfFirst { it.id in s.errors }.takeIf { it >= 0 }?.let { if (calm) list.scrollToItem(it + 1) else list.animateScrollToItem(it + 1) } }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(key = "top") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            page.text?.let { Words(it.of(lang)) }; if (s.page == 0) Advert(s.system, lang); if (page.kind == PageKind.SCORECARD) for (f in s.system.pages.take(s.page).flatMap { it.fields }.filter { it.type == FieldType.LONG_TEXT }) InfoCard { Muted(f.label.of(lang)); Words(s.value(f)) }
            if (page.fields.any { it.truth != null }) CvCard(s.system, lang, open = true)
            if (s.errors.isNotEmpty()) WarningLine(tr(R.string.form_errors, s.errors.size))
        } }
        itemsIndexed(page.fields, key = { _, f -> f.id }) { _, f -> FieldView(f, s.value(f), s.errors[f.id], lang, s.system) { model.type(f, it) } }
        if (page.kind == PageKind.REVIEW) s.system.pages.dropLast(1).forEachIndexed { i, p -> if (p.fields.isNotEmpty()) item(key = "page$i") { InfoCard {
            CardTitle(p.title.of(lang)); for (f in p.fields) Fact(f.label.of(lang), f.shown(s.value(f), lang)); SideButton(tr(R.string.form_change), Modifier.fillMaxWidth()) { model.go(i) }
        } } }
    }
}

@Composable
private fun Advert(system: FormSystem, lang: Lang) { var open by rememberSaveable { mutableStateOf(true) }; InfoCard { CardTitle(system.job.title.of(lang)); Muted(system.job.company); if (open) Words(system.job.advert.of(lang)); SideButton(tr(if (open) R.string.form_hide_advert else R.string.form_show_advert), Modifier.fillMaxWidth()) { open = !open } } }

@Composable
private fun CvCard(system: FormSystem, lang: Lang, open: Boolean = false) { var shown by rememberSaveable { mutableStateOf(open) }; if (shown) InfoCard { CardTitle(tr(R.string.form_cv_of_person)); Words(system.cv.of(lang)) }; SideButton(tr(if (shown) R.string.form_hide_cv else R.string.form_show_cv), Modifier.fillMaxWidth()) { shown = !shown } }

@Composable
private fun FormField.shown(value: String, lang: Lang): CharSequence = when (type) {
    FieldType.CHOICE -> value.toIntOrNull()?.let(options::getOrNull)?.of(lang); FieldType.YES_NO -> when (value) { "0" -> tr(R.string.form_yes); "1" -> tr(R.string.form_no); else -> null }
    FieldType.CONSENT -> if (value == "true") tr(R.string.form_yes) else null; FieldType.FILE -> value.ifEmpty { null }; else -> value.ifEmpty { null }
} ?: tr(R.string.form_empty)

@Composable
private fun FieldView(f: FormField, value: String, error: FieldError?, lang: Lang, system: FormSystem, onValue: (String) -> Unit) {
    val label = f.label.of(lang) + if (f.required) " *" else ""
    val below: @Composable () -> Unit = { when (error) {
        FieldError.MISSING -> Words(tr(R.string.form_missing), color = App.colors.bad); FieldError.TOO_LONG -> Words(tr(R.string.form_too_long, f.max ?: 0, value.length), color = App.colors.bad); FieldError.DATE -> Words(tr(R.string.form_date), color = App.colors.bad)
        null -> f.hint?.let { Muted(it.of(lang)) } ?: if (f.type == FieldType.LONG_TEXT && f.max != null) Muted("${value.length}/${f.max}") else Unit
    } }
    val under = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (f.type) {
        // A long question does not fit into the line of a text field.
        FieldType.TEXT, FieldType.LONG_TEXT -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { val long = f.type == FieldType.LONG_TEXT || label.length > 30; if (long) Words(label, weight = FontWeight.SemiBold)
            OutlinedTextField(value, onValue, Modifier.fillMaxWidth().then(if (f.type == FieldType.LONG_TEXT) Modifier.heightIn(min = 120.dp) else Modifier), label = if (long) null else { { Words(label) } }, singleLine = f.type == FieldType.TEXT, isError = error != null, keyboardOptions = KeyboardOptions(if (f.id == "mail") KeyboardCapitalization.None else KeyboardCapitalization.Sentences, keyboardType = when (f.id) { "mail" -> KeyboardType.Email; "phone" -> KeyboardType.Phone; else -> KeyboardType.Text }))
            Column(under) { below() } }
        FieldType.DATE -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { OutlinedTextField(value.filter(Char::isDigit), { t -> onValue(dated(t.filter(Char::isDigit).take(8))) }, Modifier.fillMaxWidth(), label = { Words(label) }, placeholder = { Words(tr(R.string.form_date_shape)) }, singleLine = true, isError = error != null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), visualTransformation = DateShape); Column(under) { below() } }
        FieldType.CHOICE, FieldType.YES_NO -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Words(label, weight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { val names: List<CharSequence> = if (f.type == FieldType.YES_NO) listOf(tr(R.string.form_yes), tr(R.string.form_no)) else f.options.map { it.of(lang) }; names.forEachIndexed { i, n -> Chip(n, value == "$i") { onValue("$i") } } }; Column(under) { below() } }
        FieldType.CONSENT -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { SwitchRow(label, value == "true") { onValue(if (it) "true" else "") }; Column(under) { below() } }
        FieldType.FILE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Words(label, weight = FontWeight.SemiBold)
            if (value.isEmpty()) SideButton(tr(R.string.form_attach), Modifier.fillMaxWidth()) { onValue("CV-" + system.cv.of(lang).lineSequence().first().substringBefore(' ') + ".pdf") }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { StatusLine(UiR.drawable.ic_tick, value, App.colors.good, Modifier.weight(1f)); SideButton(tr(R.string.form_detach)) { onValue("") } }
            CvCard(system, lang); Column(under) { below() } }
    }
}

private fun dated(digits: String) = buildString { digits.forEachIndexed { i, c -> if (i == 2 || i == 4) append('/'); append(c) } }
/** Puts the signs into a date, so that nobody has to look for them on the number keys. */
private val DateShape = VisualTransformation { t -> TransformedText(AnnotatedString(dated(t.text)), object : OffsetMapping {
    override fun originalToTransformed(offset: Int) = (offset + (if (offset > 2) 1 else 0) + if (offset > 4) 1 else 0)
    override fun transformedToOriginal(offset: Int) = (offset - (if (offset > 2) 1 else 0) - if (offset > 5) 1 else 0).coerceIn(0, t.text.length)
}) }

/** The same application, seen from the side of the company. */
@Composable
private fun OutcomeView(s: FormModel.State, lang: Lang, modifier: Modifier, onChange: () -> Unit, onCv: () -> Unit) {
    val o = remember(s.values) { s.system.outcome(s.values) }; val fields = remember(s.system) { s.system.pages.flatMap { it.fields } }; val screened = fields.any { it.stops.isNotEmpty() || it.points.isNotEmpty() }; val person = s.system.cv.of(lang).lineSequence().first()
    CardList(modifier) {
        item(key = "head") { InfoCard {
            CardTitle(person); Muted("${s.system.job.title.of(lang)}, ${s.system.job.company}")
            if (!screened) StatusLine(UiR.drawable.ic_tick, tr(R.string.form_no_screen), App.colors.good) else if (o.passed) StatusLine(UiR.drawable.ic_tick, tr(R.string.form_passed), App.colors.good) else StatusLine(UiR.drawable.ic_close, tr(R.string.form_stopped), App.colors.bad)
            for (f in o.stoppedBy) { Fact(f.label.of(lang), f.shown(s.value(f), lang)) }; if (o.stoppedBy.isNotEmpty()) Muted(tr(R.string.form_stop_why))
        } }
        if (o.points != null && o.need != null) item(key = "points") { InfoCard {
            CardTitle(tr(R.string.form_points, o.points!!, o.need!!)); for (f in fields.filter { it.points.isNotEmpty() }) Fact(f.label.of(lang), f.shown(s.value(f), lang), tr(R.string.form_of_points, s.value(f).toIntOrNull()?.let(f.points::getOrNull) ?: 0, f.points.max()))
        } }
        if (fields.any { it.truth != null }) item(key = "wrong") { InfoCard {
            CardTitle(tr(R.string.form_data)); if (o.wrong.isEmpty()) StatusLine(UiR.drawable.ic_tick, tr(R.string.form_data_right), App.colors.good) else for (f in o.wrong) Fact(f.label.of(lang), f.shown(s.value(f), lang), tr(R.string.form_in_cv, f.truth.orEmpty()))
        } }
        item(key = "check") { InfoCard(border = App.colors.accent) { CardTitle(tr(R.string.form_check)); Words(s.system.check.of(lang)) } }
        item(key = "more") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.form_change_answers), Modifier.fillMaxWidth(), onClick = onChange); SideButton(tr(R.string.form_cv_check), Modifier.fillMaxWidth(), onClick = onCv) } }
        item(key = "note") { Muted(tr(if (s.kept) R.string.form_kept_note else R.string.form_gone_note)) }
    }
}
