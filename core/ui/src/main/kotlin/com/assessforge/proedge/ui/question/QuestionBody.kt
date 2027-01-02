package com.assessforge.proedge.ui.question

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskModel
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.question.QuestionPane
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiResult
import id.psychotez.ai.Cause
import id.psychotez.ai.askEasy
import id.psychotez.ai.askRating
import id.psychotez.ai.askWhy
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isRight
import id.psychotez.pack.Question

/** A question that is worked out already: with its right answer and the explanation. */
@Composable
fun ExampleBody(q: Question, scroll: ScrollState) = QuestionBody(q, q.body.response.emptyAnswer(), true, scroll, example = true) {}

/**
 * A whole question: its material on top or on the left, the question and its answers below or on the right.
 * @param help a model may say the question again in easy words. Never in a test
 * @param onCause gets what a model thinks went wrong. @param above and [below] stand before the question and after the explanation
 */
@Composable
fun QuestionBody(q: Question, answer: Answer, checked: Boolean, scroll: ScrollState, example: Boolean = false, help: Boolean = false, onCause: ((Cause) -> Unit)? = null, above: @Composable () -> Unit = {}, below: @Composable () -> Unit = {}, onAnswer: (Answer) -> Unit) {
    val split = q.shared.isNotEmpty() && q.shared.none { it is Block.Speech }; val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenWidthDp >= 600 }
    @Composable fun ask(modifier: Modifier) = Column(modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        above()
        QuestionPane(if (split) emptyList() else q.shared, q.body, q.type, answer, mode = if (checked) RenderMode.REVIEW else RenderMode.ANSWER, key = q.key.takeIf { checked }, task = q.task, onAnswer = onAnswer)
        if (checked) { Why(q, answer, example, onCause); below() } else if (help) EasyWords(q)
    }
    if (!split) ask(Modifier.fillMaxSize())
    else if (wide) Row(Modifier.fillMaxSize()) { Material(q, Modifier.weight(1f).fillMaxHeight()); ask(Modifier.weight(1f).fillMaxHeight()) }
    else BoxWithConstraints(Modifier.fillMaxSize()) {
        val all = maxHeight; var part by rememberSaveable { mutableFloatStateOf(0.45f) }; val material = remember(q.shared) { ScrollState(0) }; val px = with(LocalDensity.current) { all.toPx() }
        Column(Modifier.fillMaxSize()) {
            Material(q, Modifier.heightIn(max = all * part).fillMaxWidth(), material)
            if (material.maxValue > 0 && material.maxValue != Int.MAX_VALUE) {
                val name = tr(R.string.material_handle).toString()
                Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 24.dp).draggable(rememberDraggableState { part = (part + it / px).coerceIn(0.25f, 0.70f) }, Orientation.Vertical).semantics { contentDescription = name }, contentAlignment = Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(App.colors.outline)) }
            }
            ask(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** The text, table or picture. Two fingers make it bigger. */
@Composable
private fun Material(q: Question, modifier: Modifier, scroll: ScrollState = remember(q.shared) { ScrollState(0) }) {
    var zoom by remember(q.shared) { mutableFloatStateOf(1f) }; val fingers = rememberTransformableState { _, by, _, _ -> zoom = (zoom * by).coerceIn(1f, 2.5f) }; val density = LocalDensity.current
    Box(modifier.background(App.colors.surface).transformable(fingers, canPan = { false }).verticalScroll(scroll).padding(16.dp)) { CompositionLocalProvider(LocalDensity provides Density(density.density * (1 + (zoom - 1) / 2), density.fontScale * (1 + (zoom - 1) / 2))) { BlockView(q.shared) } }
}

/** Whether the answer was right, and why. @param onCause gets what a model thinks went wrong */
@Composable
fun Why(q: Question, answer: Answer?, example: Boolean = false, onCause: ((Cause) -> Unit)? = null) {
    val part = q.fraction(answer); val key = q.key
    InfoCard {
        if (part == null || key == null) Muted(tr(R.string.answer_no_key)) else if (!example) {
            val good = isRight(part, key)
            StatusLine(if (good) R.drawable.ic_tick else R.drawable.ic_close, if (good) tr(R.string.answer_right) else if (part > 0) tr(R.string.answer_partly, (part * 100).toInt()) else tr(R.string.answer_wrong), if (good) App.colors.good else App.colors.bad)
        }
        if (q.why.isNotEmpty()) BlockView(q.why, style = MaterialTheme.typography.bodyLarge) else if (key != null) Words(tr(R.string.answer_no_why))
        q.hint?.let { Words(tr(R.string.answer_hint), weight = FontWeight.SemiBold); Words(it) }
        if (key != null && (q.type == ItemType.RATING || q.type == ItemType.FORCED_CHOICE)) Muted(tr(R.string.answer_workplace))
    }
    val lang = langOf(); if (!example) { remember(q, answer, lang) { q.askWhy(answer, lang) }?.let { AskModel(it) { r -> if (onCause != null) (r as? AiResult.Explanation)?.cause?.let { LaunchedEffect(r) { onCause(it) } } } }; remember(q, answer, lang) { q.askRating(answer, lang) }?.let { AskModel(it) } }
}

@Composable
private fun EasyWords(q: Question) { val lang = langOf(); remember(q, lang) { q.askEasy(lang) }?.let { AskModel(it) } }
