package com.assessforge.proedge.feature.code

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskModel
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.codeColours
import com.assessforge.proedge.ui.codeStyle
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.BoardScreen
import com.assessforge.proedge.ui.question.BoardView
import com.assessforge.proedge.ui.tr
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import id.psychotez.ai.AiAsk
import id.psychotez.ai.Program as AiProgram
import id.psychotez.board.CodeBoard
import id.psychotez.board.CodeDraft
import id.psychotez.board.CodeRef
import id.psychotez.board.CodeRun
import id.psychotez.code.CodeColours
import id.psychotez.code.CodeKind
import id.psychotez.code.CodeTask
import id.psychotez.code.CodeTest
import id.psychotez.code.SqlRefusal
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

@Module
@InstallIn(SingletonComponent::class)
internal interface CodeModule { @Binds @IntoSet fun code(view: CodeView): BoardView }

/** Writing a query or a function, and running it on the phone. */
class CodeView @Inject constructor(private val content: PracticeContent, private val js: JsRunner) : BoardScreen<CodeRef, CodeDraft>(CodeBoard) {
    private fun task(ref: CodeRef) = content.codeTasks.find { it.id == ref.id }

    /** The hidden tests run when the answer is handed in, so that nobody has to press Run first. */
    override suspend fun finish(task: JsonElement, state: JsonElement?): JsonElement? {
        val t = task(board.readTask(task)) ?: return state; val draft = state?.let(board::read) ?: return state; if (draft.text.isBlank()) return state
        return board.write(draft.copy(run = judge(t, draft.text)))
    }
    private suspend fun judge(t: CodeTask, text: String): CodeRun = if (t.kind == CodeKind.SQL) { val (right, first) = SqlRunner.check(t, text); CodeRun(text.hashCode(), right, 2, error = (first as? SqlResult.Failed)?.message) }
    else if (!js.supported) CodeRun(text.hashCode(), if (reads(t, text)) 1 else 0, 1)
    else { val tests = js.test(t, text, onlyVisible = false); val passed = tests.count { it.ok }; CodeRun(text.hashCode(), passed, tests.size, if (passed == tests.size) js.fast(t, text) else null, tests.firstNotNullOfOrNull { (it.result as? JsResult.Failed)?.message }) }

    @Composable override fun Draw(task: CodeRef, state: CodeDraft, open: Boolean, review: Boolean, onState: (CodeDraft) -> Unit) {
        val t = remember(task) { task(task) }; if (t == null) { Muted(tr(R.string.code_missing)); return }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (t.kind == CodeKind.JS && !js.supported) Reading(t, state, open, review, onState)
            else if (review) Reviewed(t, state) else Workshop(t, state, open, onState)
        }
    }

    @Composable private fun Workshop(t: CodeTask, state: CodeDraft, open: Boolean, onState: (CodeDraft) -> Unit) {
        val language = if (t.kind == CodeKind.SQL) "sql" else "javascript"; var draft by remember(t) { mutableStateOf(state.text.ifEmpty { t.starter.orEmpty() }) }; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }
        var rows by remember(t) { mutableStateOf<SqlResult?>(null) }; var tests by remember(t) { mutableStateOf<List<JsRunner.Test>?>(null) }
        if (t.kind == CodeKind.SQL) Tables(t) else VisibleTests(t, tests)
        Editor(draft, language, open) { draft = it; onState(CodeDraft(it)) }
        SideButton(tr(if (t.kind == CodeKind.SQL) R.string.code_run_sql else R.string.code_run_tests), Modifier.fillMaxWidth(), enabled = open && !busy && draft.isNotBlank()) { busy = true; scope.launch { try { if (t.kind == CodeKind.SQL) rows = SqlRunner.run(t.setup, draft) else tests = js.test(t, draft, onlyVisible = true) } finally { busy = false } } }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()); rows?.let { SqlOutcome(it) }; Muted(tr(if (t.kind == CodeKind.SQL) R.string.code_sql_note else R.string.code_js_note))
    }

    @Composable private fun Reviewed(t: CodeTask, state: CodeDraft) {
        val language = if (t.kind == CodeKind.SQL) "sql" else "javascript"
        if (state.text.isNotBlank()) { Words(tr(R.string.code_yours), weight = FontWeight.SemiBold); Program(state.text, language) }
        state.run?.let { r ->
            StatusLine(if (r.passed == r.all) UiR.drawable.ic_tick else UiR.drawable.ic_close, tr(if (t.kind == CodeKind.SQL) R.string.code_sets_passed else R.string.code_tests_passed, r.passed, r.all), if (r.passed == r.all) App.colors.good else App.colors.bad)
            r.fast?.let { StatusLine(if (it) UiR.drawable.ic_tick else UiR.drawable.ic_warning, tr(if (it) R.string.code_fast else R.string.code_slow, t.speedTest?.ms ?: 0), if (it) App.colors.good else App.colors.warn) }; r.error?.let { Muted(it) }
        }
        (t.reference ?: t.solution)?.let { Words(tr(R.string.code_one_way), weight = FontWeight.SemiBold); Program(it, language) }
        if (state.text.isNotBlank()) { val lang = langOf(); AskModel(remember(t, state, lang) { AiAsk.Review("code:${t.id}", AiProgram(t.prompt.of(lang), language, state.text, state.run.told()), lang) }) }
    }

    /** A phone without the engine: the user reads a finished program and says what it gives back. */
    @Composable private fun Reading(t: CodeTask, state: CodeDraft, open: Boolean, review: Boolean, onState: (CodeDraft) -> Unit) {
        val test = t.reading(); Muted(tr(R.string.code_no_engine)); Program(t.solution.orEmpty(), "javascript"); Words(tr(R.string.code_what_gives, t.call(test)), weight = FontWeight.SemiBold)
        var typed by remember(t) { mutableStateOf(state.text) }; OutlinedTextField(typed, { typed = it; onState(CodeDraft(it, CodeRun(it.hashCode(), if (reads(t, it)) 1 else 0, 1))) }, Modifier.fillMaxWidth(), enabled = open, textStyle = codeStyle(), singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false))
        if (review) Words(tr(R.string.code_gives, test.out.toString()))
    }
}

/** What the tests of the app said, in one line each, for a model that cannot run anything. */
private fun CodeRun?.told(): List<String> = if (this == null) emptyList() else listOfNotNull("$passed of $all tests passed", fast?.let { if (it) "fast enough with a large input" else "too slow with a large input" }, error?.let { "error: ${it.take(300)}" })
private fun CodeTask.reading(): CodeTest = tests.filter { !it.hidden }.maxBy { it.`in`.toString().length }
private fun CodeTask.call(test: CodeTest) = "$entry(${test.`in`.joinToString(", ")})"
private fun reads(t: CodeTask, typed: String) = runCatching { Json.parseToJsonElement(typed.trim()) == t.reading().out }.getOrDefault(false)

@Composable
private fun Program(text: String, language: String) = Surface(shape = RoundedCornerShape(8.dp), color = App.colors.background, border = BorderStroke(1.dp, App.colors.outline)) { Text(codeColours(text, language), Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(10.dp), style = codeStyle(), softWrap = false) }

@Composable
private fun Tables(t: CodeTask) { val tables by produceState(emptyList<Pair<String, SqlResult.Rows>>(), t) { value = SqlRunner.tables(t.setup) }; var open by rememberSaveable(t.id) { mutableStateOf(true) }
    SideButton(tr(if (open) R.string.code_hide_tables else R.string.code_show_tables), Modifier.fillMaxWidth()) { open = !open }
    if (open) for ((name, rows) in tables) { Words(name, weight = FontWeight.Bold, style = codeStyle()); Grid(rows) }
}

@Composable
private fun Grid(r: SqlResult.Rows) { val line = App.colors.outline; Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { for ((c, name) in r.columns.withIndex()) Column(Modifier.width(IntrinsicSize.Max)) {
    Surface(Modifier.fillMaxWidth(), color = App.colors.background, border = BorderStroke(0.5.dp, line)) { Text(name, Modifier.defaultMinSize(minWidth = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp), style = codeStyle(), fontWeight = FontWeight.Bold, maxLines = 1) }
    for (row in r.rows.take(SHOWN)) Surface(Modifier.fillMaxWidth(), color = App.colors.surface, border = BorderStroke(0.5.dp, line)) { val v = row.getOrNull(c); Text(v?.toString()?.take(60) ?: "NULL", Modifier.defaultMinSize(minWidth = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp), color = if (v == null) App.colors.inkSoft else App.colors.ink, style = codeStyle(), maxLines = 1) }
} } }
private const val SHOWN = 30

@Composable
private fun SqlOutcome(r: SqlResult) = Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) { when (r) {
    is SqlResult.Rows -> { Words(tr(R.string.code_rows, r.rows.size), weight = FontWeight.SemiBold); if (r.rows.isNotEmpty()) Grid(r); if (r.cut) Muted(tr(R.string.code_cut, SqlRunner.MOST_ROWS)) else if (r.rows.size > SHOWN) Muted(tr(R.string.code_first_rows, SHOWN)) }
    is SqlResult.Failed -> StatusLine(UiR.drawable.ic_close, tr(R.string.code_error, r.message), App.colors.bad)
    SqlResult.TooSlow -> StatusLine(UiR.drawable.ic_warning, tr(R.string.code_sql_slow), App.colors.warn)
    is SqlResult.Refused -> StatusLine(UiR.drawable.ic_warning, tr(when (r.why) { SqlRefusal.EMPTY -> R.string.code_sql_empty; SqlRefusal.TWO_STATEMENTS -> R.string.code_sql_two; SqlRefusal.START -> R.string.code_sql_start; SqlRefusal.FORBIDDEN -> R.string.code_sql_forbidden }), App.colors.warn)
} }

@Composable
private fun VisibleTests(t: CodeTask, done: List<JsRunner.Test>?) = InfoCard {
    Words(tr(R.string.code_examples), weight = FontWeight.SemiBold)
    t.tests.filter { !it.hidden }.forEachIndexed { i, test ->
        Text("${t.call(test)} → ${test.out}", Modifier.horizontalScroll(rememberScrollState()), style = codeStyle(), softWrap = false); val r = done?.getOrNull(i) ?: return@forEachIndexed
        StatusLine(if (r.ok) UiR.drawable.ic_tick else UiR.drawable.ic_close, if (r.ok) tr(R.string.code_test_ok) else when (val x = r.result) { is JsResult.Ok -> tr(R.string.code_test_got, r.got ?: "undefined"); is JsResult.Failed -> tr(R.string.code_error, x.message); JsResult.TooSlow -> tr(R.string.code_js_slow); JsResult.Missing -> tr(R.string.code_js_missing) }, if (r.ok) App.colors.good else App.colors.bad)
    }
    Muted(tr(R.string.code_hidden, t.tests.count { it.hidden }))
}

private val KEYS = listOf("(", ")", "{", "}", "[", "]", ";", "=", "<", ">", "\"", "'", "_")

/** Plain text with colours and line numbers. Nothing is corrected or capitalised on its own. */
@Composable
internal fun Editor(text: String, language: String, open: Boolean, onText: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.indexOf("\n  \n").let { if (it < 0) text.length else it + 3 }))) }; val before = remember { ArrayDeque<TextFieldValue>() }; var canUndo by remember { mutableStateOf(false) }
    fun put(next: TextFieldValue) { if (next.text != value.text) { before.addLast(value); if (before.size > MOST_UNDO) before.removeFirst(); canUndo = true; value = next; onText(next.text) } else value = next }
    fun insert(s: String) { val sel = value.selection; put(TextFieldValue(value.text.replaceRange(sel.min, sel.max, s), TextRange(sel.min + s.length))) }
    val style = codeStyle().copy(color = App.colors.ink); val coloured = codeColours(value.text, language); val name = tr(R.string.code_editor).toString()
    Surface(shape = RoundedCornerShape(8.dp), color = App.colors.surface, border = BorderStroke(1.dp, App.colors.outline)) { Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 340.dp).verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            Text(value.text.lines().indices.joinToString("\n") { "${it + 1}" }, Modifier.padding(horizontal = 8.dp).defaultMinSize(minWidth = 20.dp), color = App.colors.inkSoft, style = style, textAlign = TextAlign.End)
            BasicTextField(
                value, { next ->
                    // A new line starts below the one before it, one step further in after an opening bracket.
                    val typed = next.selection.min; val fresh = next.text.length == value.text.length + 1 && typed > 0 && next.text[typed - 1] == '\n'; val space = if (fresh) CodeColours.indent(next.text.substring(0, typed - 1)) else ""
                    put(if (space.isEmpty()) next else TextFieldValue(next.text.replaceRange(typed, typed, space), TextRange(typed + space.length)))
                }, Modifier.weight(1f).horizontalScroll(rememberScrollState()).defaultMinSize(minWidth = 240.dp, minHeight = 130.dp).padding(end = 12.dp).semantics { contentDescription = name }, enabled = open, textStyle = style, cursorBrush = SolidColor(App.colors.accent),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.None), visualTransformation = { TransformedText(coloured.takeIf { c -> c.text == it.text } ?: it, OffsetMapping.Identity) },
            )
        }
        Row(Modifier.fillMaxWidth().background(App.colors.background).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            IconAction(UiR.drawable.ic_undo, tr(UiR.string.undo), open && canUndo) { before.removeLastOrNull()?.let { value = it; onText(it.text) }; canUndo = before.isNotEmpty() }
            for (k in listOf("Tab") + KEYS) Box(Modifier.defaultMinSize(44.dp, 48.dp).clickable(open, role = Role.Button) { insert(if (k == "Tab") "  " else k) }, contentAlignment = Alignment.Center) { Text(k, style = style, fontWeight = FontWeight.Bold) }
        }
    } }
}
private const val MOST_UNDO = 200
