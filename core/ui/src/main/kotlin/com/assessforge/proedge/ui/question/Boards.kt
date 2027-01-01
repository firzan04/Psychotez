package com.assessforge.proedge.ui.question

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.tr
import id.psychotez.board.Board
import id.psychotez.content.model.Answer
import id.psychotez.content.model.Response
import kotlinx.serialization.json.JsonElement

/** Draws a task that has its own rules. Each feature adds its views, and the question screen finds them by name. */
interface BoardView {
    val kind: String
    /** @param review the answer can no longer be changed, and the right one may be shown */
    @Composable fun Content(task: JsonElement, state: JsonElement?, open: Boolean, review: Boolean, onState: (JsonElement) -> Unit)
    /** What still has to run before the answer is closed, such as hidden tests of a program. */
    suspend fun finish(task: JsonElement, state: JsonElement?): JsonElement? = state
}

/** A [BoardView] that works with the real types of its [Board]. */
abstract class BoardScreen<T : Any, S : Any>(protected val board: Board<T, S>) : BoardView {
    final override val kind get() = board.kind

    @Composable final override fun Content(task: JsonElement, state: JsonElement?, open: Boolean, review: Boolean, onState: (JsonElement) -> Unit) = key(task) {
        val t = remember(task) { board.readTask(task) }; val s = remember(task, state) { state?.let(board::read) ?: board.start(t) }
        Draw(t, s, open, review) { onState(board.write(it)) }
    }
    @Composable protected abstract fun Draw(task: T, state: S, open: Boolean, review: Boolean, onState: (S) -> Unit)
}

val LocalBoards = staticCompositionLocalOf<Map<String, @JvmSuppressWildcards BoardView>> { emptyMap() }

@Composable
internal fun PlayArea(r: Response.Play, answer: Answer.Play, open: Boolean, review: Boolean, onAnswer: (Answer) -> Unit) {
    val view = LocalBoards.current[r.kind]
    if (view == null) Muted(tr(R.string.board_missing)) else view.Content(r.task, answer.state, open, review) { onAnswer(Answer.Play(it)) }
}
