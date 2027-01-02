package com.assessforge.proedge.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import id.psychotez.ai.AiAsk
import id.psychotez.ai.AiResult

/**
 * Words from a model, beside what the app has worked out itself. A page only says what the words should be about.
 * Whether there is a model at all, and where it runs, is settled in `:feature:assistant`. A test never uses this.
 */
interface ModelHelp {
    /**
     * A button, then the work, then the text with the name of the model. Shows nothing when the user has given this kind of work no place.
     * @param below what the page itself adds to a finished text
     */
    @Composable fun About(ask: AiAsk, modifier: Modifier, below: @Composable (AiResult) -> Unit)
    /** Offers to write all these explanations while the phone is charging. */
    @Composable fun Prepare(asks: List<AiAsk>)
}

/** Null in the app's own tests of single parts, and wherever no model may speak. */
val LocalModelHelp = staticCompositionLocalOf<ModelHelp?> { null }

@Composable
fun AskModel(ask: AiAsk, modifier: Modifier = Modifier, below: @Composable (AiResult) -> Unit = {}) { LocalModelHelp.current?.About(ask, modifier, below) }
