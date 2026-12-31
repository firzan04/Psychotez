package com.assessforge.proedge.ui.question

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Response

private val BLANK = Regex("_{3,}")

/** Numbers the blanks of a text and shows what has been chosen for each. */
fun List<Block>.withBlanks(chosen: List<String?>): List<Block> {
    var at = 0
    return map { block ->
        if (block !is Block.Text) block
        else Block.Text(block.runs.map { run -> run.copy(t = BLANK.replace(run.t) { val i = at++; Regex.escapeReplacement("(${i + 1}) " + (chosen.getOrNull(i) ?: "____")) }) })
    }
}

/** A question with its material on top and the place for the answer below. [task] says what to do in all questions of this kind. */
@Composable
fun QuestionPane(shared: List<Block>, body: ItemBody, type: ItemType, answer: Answer, modifier: Modifier = Modifier, mode: RenderMode = RenderMode.ANSWER, key: AnswerKey? = null, task: String? = null, onAnswer: (Answer) -> Unit = {}) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (task != null) Muted(task)
        if (shared.isNotEmpty()) InfoCard { BlockView(shared) }
        val response = body.response
        val stem = if (response !is Response.Cloze) body.stem else remember(body, answer) {
            body.stem.withBlanks(response.blanks.mapIndexed { i, choices -> (answer as? Answer.Cloze)?.ids?.get(i)?.let { id -> choices.find { it.id == id }?.text } })
        }
        BlockView(stem)
        AnswerArea(body, type, answer, mode = mode, key = key, onAnswer = onAnswer)
    }
