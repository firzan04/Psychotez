package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Response
import id.psychotez.content.model.score
import id.psychotez.content.model.short
import java.text.DecimalFormatSymbols

private const val LONGEST_NUMBER = 12

/** Digits, one minus in front and one decimal mark. Numbers are saved with a dot, and shown as the language writes them. */
@Composable
fun Keypad(value: String, modifier: Modifier = Modifier, decimals: Boolean = true, onNext: (() -> Unit)? = null, onValue: (String) -> Unit) {
    val mark = decimalMark(); val left = App.access.leftHanded
    fun press(key: String) = when (key) {
        DELETE -> onValue(value.dropLast(1))
        MINUS -> onValue(if (value.startsWith("-")) value.drop(1) else "-$value")
        "." -> if ('.' !in value && value.length < LONGEST_NUMBER) onValue(if (value.isEmpty() || value == "-") value + "0." else "$value.") else Unit
        else -> if (value.length < LONGEST_NUMBER) onValue(if (value == "0") key else value + key) else Unit
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in listOf(listOf("1", "2", "3", DELETE), listOf("4", "5", "6", MINUS), listOf("7", "8", "9", if (decimals) "." else ""), listOf("0", if (onNext != null) NEXT else ""))) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // The keys that are no digits stand at the side of the thumb.
                for (key in if (left) listOf(row.last()) + row.dropLast(1) else row) {
                    if (key.isEmpty()) { if (row.size == 4) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)); continue }
                    val name = when (key) { DELETE -> tr(R.string.key_delete); MINUS -> tr(R.string.key_minus); "." -> tr(R.string.key_decimal); NEXT -> tr(R.string.key_next); else -> key }.toString()
                    Surface(
                        shape = RoundedCornerShape(10.dp), color = App.colors.surface, contentColor = App.colors.ink, border = BorderStroke(1.dp, App.colors.outline),
                        modifier = Modifier.weight(1f).height(52.dp).clickable(role = Role.Button) { if (key == NEXT) onNext?.invoke() else press(key) }.semantics { contentDescription = name },
                    ) {
                        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            when (key) {
                                NEXT -> Words(name, weight = FontWeight.SemiBold)
                                DELETE -> Icon(painterResource(R.drawable.ic_backspace), null)
                                else -> Words(if (key == ".") mark.toString() else if (key == MINUS) "±" else key, style = MaterialTheme.typography.titleLarge.tabular())
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val DELETE = "<"; private const val MINUS = "-"; private const val NEXT = ">"

@Composable
private fun decimalMark(): Char { val locale = LocalConfiguration.current.locales[0]; return remember(locale) { DecimalFormatSymbols.getInstance(locale).decimalSeparator } }

@Composable
internal fun shownNumber(value: String): String = value.replace('.', decimalMark()).replace('-', '\u2212')

@Composable
private fun NumberBox(label: CharSequence, value: String, active: Boolean, mark: Mark, open: Boolean, modifier: Modifier = Modifier, unit: Boolean = false, onClick: () -> Unit) {
    val shown = shownNumber(value); val spoken = "$label: ${shown.ifEmpty { tr(R.string.field_empty).toString() }}"
    val line = if (mark != Mark.NONE) mark.color() else if (active && open) App.colors.accent else App.colors.outline
    Surface(
        shape = RoundedCornerShape(10.dp), color = mark.ground(), contentColor = App.colors.ink, border = BorderStroke(if (mark != Mark.NONE || (active && open)) 2.dp else 1.dp, line),
        modifier = modifier.clickable(open, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = spoken; selected = active && open },
    ) {
        Row(Modifier.defaultMinSize(minWidth = 96.dp, minHeight = 52.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (label.isNotEmpty() && !unit) Words(label, color = App.colors.inkSoft)
            Words(shown.ifEmpty { "…" }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge.tabular(), align = TextAlign.End, color = if (shown.isEmpty()) App.colors.inkSoft else App.colors.ink)
            if (label.isNotEmpty() && unit) Words(label, color = App.colors.inkSoft)
            SignBadge(mark)
        }
    }
}

@Composable
internal fun FieldsArea(r: Response.Fields, answer: Answer.Fields, open: Boolean, key: AnswerKey?, body: ItemBody, onAnswer: (Answer) -> Unit) {
    val numbers = r.fields.filter { it.kind == FieldKind.INTEGER || it.kind == FieldKind.DECIMAL }
    var active by rememberSaveable(r) { mutableStateOf(numbers.firstOrNull { answer.values[it.id].isNullOrEmpty() }?.id ?: numbers.firstOrNull()?.id) }
    fun set(id: String, text: String) = onAnswer(Answer.Fields(answer.values + (id to text)))
    // An equation puzzle is right or wrong as a whole. Named fields are marked one by one.
    fun markOf(field: Field): Mark = when (key) {
        is AnswerKey.Fields -> Mark.of(true, score(body, AnswerKey.Fields(mapOf(field.id to key.values[field.id].orEmpty()), key.tolerance), answer) == 1.0)
        is AnswerKey.Equations -> Mark.of(true, score(body, key, answer) == 1.0)
        else -> Mark.NONE
    }
    if (numbers.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (field in numbers) NumberBox(field.label, answer.values[field.id].orEmpty(), field.id == active, markOf(field), open, unit = numbers.size == 1) { active = field.id }
        }
        val now = numbers.find { it.id == active }
        if (open && now != null) Keypad(
            answer.values[now.id].orEmpty(), decimals = now.kind == FieldKind.DECIMAL,
            onNext = if (numbers.size > 1) ({ active = numbers[(numbers.indexOf(now) + 1) % numbers.size].id }) else null,
        ) { set(now.id, it) }
    }
    for (field in r.fields) when (field.kind) {
        FieldKind.WORDS -> OutlinedTextField(
            answer.values[field.id].orEmpty(), { set(field.id, it) }, Modifier.fillMaxWidth(), readOnly = !open, singleLine = true,
            label = { Words(field.label.ifBlank { tr(R.string.field_answer) }) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            trailingIcon = markOf(field).takeIf { key != null }?.let { m -> { val word = m.word?.let { tr(it).toString() }; SignBadge(m, Modifier.semantics { if (word != null) contentDescription = word }) } },
        )
        FieldKind.CHOICE -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Words(field.label, weight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in field.choices) {
                    val chosen = answer.values[field.id] == choice
                    Chip(field.shownAs(choice), chosen, Mark.of(chosen, (key as? AnswerKey.Fields)?.let { choice in it.values[field.id].orEmpty() }), open) { set(field.id, choice) }
                }
            }
        }
        else -> Unit
    }
    if (key != null && score(body, key, answer) < 1.0) RightAnswer(shownNumber(key.short(body)))
}

@Composable
internal fun RightAnswer(text: CharSequence) {
    val said = tr(R.string.right_answer, text).toString()
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { SignBadge(Mark.MISSED); Words(text, weight = FontWeight.SemiBold) }
}

@Composable
internal fun SolutionsArea(r: Response.Solutions, answer: Answer.Solutions, open: Boolean, key: AnswerKey.Equations?, onAnswer: (Answer) -> Unit) {
    var activeRow by rememberSaveable(r) { mutableStateOf(answer.rows.lastIndex.coerceAtLeast(0)) }
    var activeName by rememberSaveable(r) { mutableStateOf(r.names.first()) }
    val rows = answer.rows.ifEmpty { listOf(emptyMap()) }
    fun full(row: Map<String, String>) = r.names.all { row[it]?.toIntOrNull() != null }
    val body = remember(r) { ItemBody(stem = emptyList(), response = Response.Solutions(r.names, 1)) }
    rows.forEachIndexed { i, row ->
        val again = full(row) && rows.take(i).any { it == row }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Muted(tr(R.string.solution_number, i + 1, r.need))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val mark = if (key == null || !full(row)) Mark.NONE else Mark.of(true, !again && score(body, key, Answer.Solutions(listOf(row))) == 1.0)
                for (name in r.names) NumberBox(name, row[name].orEmpty(), open && i == activeRow && name == activeName, mark, open, Modifier.weight(1f)) { activeRow = i; activeName = name }
            }
            if (again) StatusLine(R.drawable.ic_warning, tr(R.string.solution_again), App.colors.warn)
        }
    }
    if (open) {
        val row = rows.getOrElse(activeRow) { emptyMap() }
        fun change(all: List<Map<String, String>>) = onAnswer(Answer.Solutions(all))
        Keypad(row[activeName].orEmpty(), decimals = false, onNext = {
            val next = r.names.indexOf(activeName) + 1
            if (next < r.names.size) activeName = r.names[next]
            else if (activeRow < rows.lastIndex) { activeRow++; activeName = r.names[0] }
            else if (rows.size < r.need && full(row)) { change(rows + emptyMap()); activeRow = rows.size; activeName = r.names[0] }
        }) { text -> change(rows.mapIndexed { i, old -> if (i == activeRow) old + (activeName to text) else old }) }
        if (rows.size < r.need) SideButton(tr(R.string.solution_add), enabled = rows.all(::full)) { change(rows + emptyMap()); activeRow = rows.size; activeName = r.names[0] }
    } else if (key != null && score(body, key, answer) < 1.0) RightAnswer(key.printed.joinToString("; ") { p -> p.entries.joinToString(", ") { "${it.key} = ${it.value}" } })
}

@Composable
internal fun FreeArea(answer: Answer.Free, open: Boolean, onAnswer: (Answer) -> Unit) {
    val words = remember(answer.text) { Regex("\\S+").findAll(answer.text).count() }
    OutlinedTextField(answer.text, { onAnswer(answer.copy(text = it, done = it.isNotBlank())) }, Modifier.fillMaxWidth(), readOnly = !open, minLines = 6, label = { Words(tr(R.string.field_answer)) }, supportingText = { Words(trCount(R.plurals.words, words)) })
}

@Composable
internal fun ClozeArea(r: Response.Cloze, answer: Answer.Cloze, open: Boolean, key: AnswerKey.Cloze?, onAnswer: (Answer) -> Unit) = r.blanks.forEachIndexed { i, choices ->
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CardTitle(tr(R.string.blank_number, i + 1))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in choices) {
                val chosen = answer.ids[i] == choice.id
                Chip(choice.text, chosen, Mark.of(chosen, key?.let { it.ids.getOrNull(i) == choice.id }), open) { onAnswer(Answer.Cloze(answer.ids + (i to choice.id))) }
            }
        }
    }
}
