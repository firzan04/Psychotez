package com.assessforge.proedge.ui.question

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.R
import com.assessforge.proedge.ui.tabular
import com.assessforge.proedge.ui.tr

/**
 * Answers when the finger comes down, not when it goes up. [onDown] gets the time of the touch itself in milliseconds
 * since the phone was started, so a busy moment does not make somebody slower than they were.
 */
fun Modifier.onDown(enabled: Boolean = true, key: Any? = Unit, onDown: (Long) -> Unit): Modifier = if (!enabled) this else this.then(androidx.compose.ui.Modifier.pointerInput(key) {
    awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press) for (c in e.changes) if (c.changedToDown()) { c.consume(); onDown(c.uptimeMillis) } } }
})

/** Ten or nine digits in two rows. Each key answers at once, and two fingers can type at the same time. [onDelete] adds a key that takes the last one back. */
@Composable
fun DigitPad(digits: IntRange, modifier: Modifier = Modifier, height: Dp = 64.dp, enabled: (Int) -> Boolean = { true }, onDelete: (() -> Unit)? = null, onDigit: (digit: Int, atMs: Long) -> Unit) {
    val press by rememberUpdatedState(onDigit); val delete by rememberUpdatedState(onDelete)
    val keys = (if (digits.first == 0) (1..9).toList() + 0 else digits.toList()).map<Int, Int?> { it } + listOfNotNull(if (onDelete != null) -1 else null)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val left = App.access.leftHanded
        for (row in keys.chunked((keys.size + 1) / 2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (key in if (left && -1 in row) listOf(-1) + (row - -1) else row) {
                val works = key == -1 || enabled(key!!)
                val name = if (key == -1) tr(R.string.key_delete).toString() else "$key"
                val act = { at: Long -> if (key == -1) delete?.invoke() else press(key!!, at); Unit }
                Surface(
                    shape = RoundedCornerShape(10.dp), color = if (works) App.colors.surface else App.colors.background, contentColor = if (works) App.colors.ink else App.colors.outline, border = BorderStroke(1.dp, App.colors.outline),
                    modifier = Modifier.weight(1f).height(height).onDown(works, key) { act(it) }.semantics(mergeDescendants = true) { role = Role.Button; contentDescription = name; if (works) onClick { act(android.os.SystemClock.uptimeMillis()); true } else disabled() },
                ) { Box(contentAlignment = Alignment.Center) { if (key == -1) Icon(painterResource(R.drawable.ic_backspace), null) else Text(name, style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.SemiBold) } }
            }
        }
    }
}
