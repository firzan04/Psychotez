package com.assessforge.proedge.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

/** 75 seconds as 1:15. */
fun clockText(seconds: Long): String = if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

/** Changes once a second and is the only thing on the screen that does. In the last minute it turns bold, and TalkBack says it once. */
@Composable
fun ClockText(remaining: () -> Long?, modifier: Modifier = Modifier) {
    val left by rememberUpdatedState(remaining); fun read() = left()?.let { ((it + 999) / 1000).coerceAtLeast(0) }
    var seconds by remember { mutableStateOf(read()) }
    LaunchedEffect(Unit) { while (true) { seconds = read(); delay(left()?.let { (it % 1000).coerceIn(0, 999) + 10 } ?: 1000) } }
    val s = seconds ?: return; val late = s <= 60; val spoken = tr(R.string.clock_spoken, (s / 60).toInt(), (s % 60).toInt()).toString()
    Words(clockText(s), modifier.padding(horizontal = 8.dp).semantics { contentDescription = spoken }, color = if (late) App.colors.warn else App.colors.ink, weight = if (late) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.titleMedium.tabular())
    if (s in 56..60) { val last = tr(R.string.clock_last_minute).toString(); Spacer(Modifier.size(1.dp).semantics { contentDescription = last; liveRegion = LiveRegionMode.Assertive }) }
}

/** The bar above a running test. [progress] goes from 0 to 1. */
@Composable
fun RunBar(title: CharSequence, onClose: () -> Unit, progress: Float? = null, actions: @Composable RowScope.() -> Unit = {}, clock: (() -> Long?)? = null) = Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_close, tr(R.string.run_close), onClick = onClose)
        Words(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.tabular(), maxLines = 1)
        if (clock != null) ClockText(clock)
        actions()
    }
    if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
}

/** Keeps the content of a bar at the bottom out of the buttons of Android. The colour of the bar goes on below them. */
@Composable
fun Modifier.aboveAndroidsButtons() = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))

/** The bar below a running test. */
@Composable
fun RunButtons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Surface(color = App.colors.surface) {
    Row(modifier.fillMaxWidth().aboveAndroidsButtons().defaultMinSize(minHeight = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The screen stays on while a clock runs. */
@Composable
fun KeepAwake() { val view = LocalView.current; DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } } }

/** No screenshots while a question from a book is open. */
@Composable
fun NoScreenshots(on: Boolean) {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(window, on) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE); onDispose { if (on) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) } }
}

/** Tells when the app is left and when it comes back. */
@Composable
fun WhileAway(onLeft: () -> Unit, onBack: () -> Unit) {
    val left by rememberUpdatedState(onLeft); val back by rememberUpdatedState(onBack); val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var away = false
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { away = true; left() } else if (e == Lifecycle.Event.ON_START && away) { away = false; back() } }
        owner.lifecycle.addObserver(watch); onDispose { owner.lifecycle.removeObserver(watch) }
    }
}

/** Asks before a test is left. Both ways out keep everything that has been answered. */
@Composable
fun LeaveDialog(text: CharSequence, onStay: () -> Unit, onLater: (() -> Unit)?, title: CharSequence = tr(R.string.leave_title), onEnd: () -> Unit) = AlertDialog(
    onDismissRequest = onStay, title = { Words(title) }, text = { Words(text) },
    confirmButton = { Column(horizontalAlignment = Alignment.End) { TextButton(onStay) { Words(tr(R.string.leave_stay)) }; if (onLater != null) TextButton(onLater) { Words(tr(R.string.leave_later)) }; TextButton(onEnd) { Words(tr(R.string.leave_end)) } } },
)

/** What is shown instead of a question while the clock stands still, so that nobody studies it meanwhile. */
@Composable
fun PausedPanel(modifier: Modifier = Modifier, onResume: () -> Unit) = Box(modifier, contentAlignment = Alignment.Center) {
    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { CardTitle(tr(R.string.paused_title)); Muted(tr(R.string.paused_text)); MainButton(tr(R.string.paused_resume), onClick = onResume) }
}

/** A screen that is upright by nature stays so while the clock runs. */
@Composable
fun Upright() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(activity) { val before = activity.requestedOrientation; activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; onDispose { activity.requestedOrientation = before } }
}
