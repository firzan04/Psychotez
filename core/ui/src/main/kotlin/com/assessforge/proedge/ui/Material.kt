package com.assessforge.proedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.question.Chip
import id.psychotez.code.CodeColour
import id.psychotez.code.CodeColours
import id.psychotez.content.model.Block
import kotlinx.coroutines.delay

/** Which page is open, when the screen wants to know. */
val LocalOpenTab = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun TabsView(block: Block.Tabs, style: TextStyle) {
    val own = rememberSaveable(block.pages.map { it.title }) { mutableIntStateOf(0) }; var open by LocalOpenTab.current ?: own
    val page = block.pages.getOrNull(open) ?: block.pages.first()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { block.pages.forEachIndexed { i, p -> Chip(p.title, chosen = p === page) { open = i } } }
        BlockView(page.blocks, style = style)
    }
}

/** Speaks a dialogue. The screen around the question decides how often. */
interface SpeechPlayer {
    val speaking: Boolean
    /** Null means as often as the user likes. */
    val playsLeft: Int?
    /** The words may be read, because the question has been answered. */
    val showWords: Boolean
    fun play(lines: List<Block.Line>, speed: Float)
    fun stop()
}
val LocalSpeech = staticCompositionLocalOf<SpeechPlayer?> { null }

@Composable
internal fun SpeechView(block: Block.Speech) {
    val player = LocalSpeech.current; val words = player == null || player.showWords
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (player != null) {
            val left = player.playsLeft
            StatusLine(R.drawable.ic_sound, tr(if (player.speaking) R.string.speech_running else if (left == 0) R.string.speech_over else if (left != null) R.string.speech_once else R.string.speech_ready), if (player.speaking) App.colors.accent else App.colors.inkSoft)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!player.speaking) { MainButton(tr(R.string.speech_play), enabled = left != 0) { player.play(block.lines, 1f) }; if (left == null) SideButton(tr(R.string.speech_slow)) { player.play(block.lines, 0.75f) } }
                else if (left == null) SideButton(tr(R.string.speech_stop), onClick = player::stop)
            }
        }
        if (words) for (line in block.lines) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(line.voice, fontWeight = FontWeight.Bold, color = if (line.voice == "A") App.colors.accent else App.colors.warn); Text(line.text, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** How long the question has been on the screen, in milliseconds. Null shows text to remember for good, as in the library. */
val LocalHoldAge = staticCompositionLocalOf<(() -> Long)?> { null }

/** Text to remember. After its time a plain panel takes its place, and nothing brings it back. */
@Composable
internal fun HoldView(block: Block.Hold, style: TextStyle) {
    val age = LocalHoldAge.current; val limit = block.seconds * 1000L; var over by remember(block) { mutableStateOf(age != null && age() >= limit) }
    if (age != null && !over) LaunchedEffect(block) { while (age() < limit) delay((limit - age()).coerceIn(20, 500)); over = true }
    Box(Modifier.fillMaxWidth().border(1.dp, App.colors.outline, RoundedCornerShape(8.dp)).padding(12.dp)) {
        if (!over) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Muted(tr(R.string.hold_read, block.seconds)); BlockView(block.blocks, style = style) }
        else Muted(tr(R.string.hold_over))
    }
}

@Composable
fun codeStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)

@Composable
fun codeColours(text: String, language: String): androidx.compose.ui.text.AnnotatedString {
    val c = App.colors
    return remember(text, language, c) { buildAnnotatedString {
        append(text)
        for (p in CodeColours.of(text, language)) addStyle(when (p.colour) { CodeColour.KEYWORD -> SpanStyle(color = c.accent, fontWeight = FontWeight.Bold); CodeColour.TEXT -> SpanStyle(color = c.good); CodeColour.COMMENT -> SpanStyle(color = c.inkSoft, fontStyle = FontStyle.Italic); CodeColour.NUMBER -> SpanStyle(color = c.warn) }, p.from, p.to)
    } }
}

/** A program with the number of each line. Long lines scroll sideways, because a broken line changes its meaning. */
@Composable
internal fun CodeView(block: Block.Code) {
    val text = remember(block) { block.text.replace("\t", "    ") }; val style = codeStyle()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(App.colors.background).border(1.dp, App.colors.outline, RoundedCornerShape(8.dp)).padding(vertical = 10.dp)) {
        Text(remember(text) { text.lines().indices.joinToString("\n") { "${it + 1}" } }, Modifier.padding(horizontal = 10.dp).defaultMinSize(minWidth = 18.dp), color = App.colors.inkSoft, style = style, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Text(codeColours(text, block.language), Modifier.horizontalScroll(rememberScrollState()).padding(end = 12.dp), style = style, softWrap = false)
    }
}
