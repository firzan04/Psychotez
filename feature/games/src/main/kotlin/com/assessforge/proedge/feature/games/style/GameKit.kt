package com.assessforge.proedge.feature.games.style

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.feature.games.R
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.onDown
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr
import id.psychotez.games.GameRecord

/** One game while it is played. It gets a seed for chance, and [slow] gives more time. At the end it hands over what happened. */
internal typealias Game = @Composable (seed: Long, slow: Boolean, onDone: (GameRecord) -> Unit) -> Unit

/** More time for the same game. Its results are kept apart. */
internal fun Int.slower(slow: Boolean): Long = if (slow) this * 8L / 5 else toLong()

/** Waits until what has just changed is being drawn, and gives that moment in the same clock that touches use. */
internal suspend fun drawn(): Long { withFrameNanos { }; return withFrameNanos { it / 1_000_000 } }

/** The frame of a game: how far it is, what to do, and the game itself. */
@Composable
internal fun GameFrame(round: Int, of: Int, hint: CharSequence, modifier: Modifier = Modifier, info: CharSequence? = null, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxSize()) {
    if (of > 0) LinearProgressIndicator({ round.toFloat() / of }, Modifier.fillMaxWidth())
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (of > 0) Words(tr(R.string.game_round, (round + 1).coerceAtMost(of), of), color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium.tabular())
        Words(hint, align = TextAlign.Center); if (info != null) Words(info, weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium.tabular(), align = TextAlign.Center)
        content()
    }
}

/** A large area that answers when the finger comes down. */
@Composable
internal fun TapArea(label: CharSequence, modifier: Modifier = Modifier, height: Dp = 180.dp, color: Color = App.colors.surface, ink: Color = App.colors.ink, enabled: Boolean = true, onTap: (Long) -> Unit, content: @Composable BoxScope.() -> Unit = { Words(label, style = MaterialTheme.typography.titleLarge, weight = FontWeight.Bold, align = TextAlign.Center) }) = Surface(
    modifier.defaultMinSize(minHeight = height).onDown(enabled, onDown = onTap).semantics(mergeDescendants = true) { role = Role.Button; contentDescription = label.toString(); if (enabled) onClick { onTap(android.os.SystemClock.uptimeMillis()); true } },
    RoundedCornerShape(16.dp), color = color, contentColor = ink, border = BorderStroke(1.dp, App.colors.outline),
) { Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center, content = content) }

/** What has just happened, for eyes and ears. */
@Composable
internal fun Happened(text: CharSequence?, good: Boolean? = null) = Words(text ?: " ", Modifier.defaultMinSize(minHeight = 28.dp).semantics { if (text != null) liveRegion = LiveRegionMode.Polite }, weight = FontWeight.SemiBold, align = TextAlign.Center, color = when (good) { true -> App.colors.good; false -> App.colors.bad; null -> App.colors.ink })
