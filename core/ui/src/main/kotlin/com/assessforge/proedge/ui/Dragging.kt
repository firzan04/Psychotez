package com.assessforge.proedge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Dragging by holding a thing down. Every place that uses it also works with two taps: the thing, then the place. */
@Stable
class Dragging {
    private val places = HashMap<Any, Rect>()
    internal var label by mutableStateOf<CharSequence?>(null); internal var at by mutableStateOf(Offset.Zero)
    /** The place under the finger. */
    val over: Any? get() = if (label == null) null else places.entries.find { (_, r) -> r.contains(at) }?.key
    /** Where the finger is on the screen, while something is being dragged. */
    val finger: Offset? get() = at.takeIf { label != null }
    internal fun put(place: Any, bounds: Rect?) { if (bounds == null) places -= place else places[place] = bounds }
}

/** Shows what is being dragged under the finger, above everything else. */
@Composable
fun DragLayer(drag: Dragging, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        content()
        drag.label?.let { text ->
            Surface(
                Modifier.offset { (drag.at - origin).let { IntOffset((it.x - 60.dp.toPx()).roundToInt(), (it.y - 56.dp.toPx()).roundToInt()) } }, shape = RoundedCornerShape(10.dp), color = App.colors.accent, contentColor = App.colors.onAccent, shadowElevation = 6.dp,
                border = BorderStroke(1.dp, App.colors.ink),
            ) { Words(text, Modifier.widthIn(max = 200.dp).padding(horizontal = 12.dp, vertical = 8.dp), maxLines = 2) }
        }
    }
}

fun Modifier.dropPlace(drag: Dragging, place: Any): Modifier = composed {
    DisposableEffect(drag, place) { onDispose { drag.put(place, null) } }
    onGloballyPositioned { drag.put(place, it.boundsInRoot()) }
}

fun Modifier.draggedTo(drag: Dragging, thing: Any, label: CharSequence, enabled: Boolean = true, onDrop: (Any) -> Unit): Modifier = if (!enabled) this else composed {
    val drop by rememberUpdatedState(onDrop); val name by rememberUpdatedState(label); val haptics = LocalHapticFeedback.current
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { place[0] = it }.pointerInput(thing) {
        detectDragGesturesAfterLongPress(
            onDragStart = { start -> haptics.performHapticFeedback(HapticFeedbackType.LongPress); drag.at = (place[0]?.positionInRoot() ?: Offset.Zero) + start; drag.label = name },
            onDragEnd = { val target = drag.over; drag.label = null; if (target != null) drop(target) },
            onDragCancel = { drag.label = null },
        ) { change, amount -> change.consume(); drag.at += amount }
    }
}
