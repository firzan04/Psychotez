package com.assessforge.proedge.ui

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun InfoCard(modifier: Modifier = Modifier, border: Color = App.colors.outline.copy(alpha = 0.45f), onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier = modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = App.colors.surface, contentColor = App.colors.ink),
    border = BorderStroke(1.dp, border),
) {
    Column((if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun CardTitle(text: CharSequence, modifier: Modifier = Modifier) = Words(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
fun SectionTitle(text: CharSequence) =
    Words(text, Modifier.padding(top = 8.dp).semantics { heading() }, color = App.colors.ink, style = MaterialTheme.typography.titleMedium)

@Composable
fun Muted(text: CharSequence, modifier: Modifier = Modifier) =
    Words(text, modifier, color = App.colors.inkSoft, style = MaterialTheme.typography.bodyMedium)

/** A state is always an icon and a word. The colour only helps. */
@Composable
fun StatusLine(icon: Int, text: CharSequence, color: Color, modifier: Modifier = Modifier) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Words(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }

/** Something went wrong. Read aloud when it appears. */
@Composable
fun WarningLine(text: CharSequence) = StatusLine(R.drawable.ic_warning, text, App.colors.warn, Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
fun MainButton(text: CharSequence, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.defaultMinSize(minHeight = 48.dp), enabled = enabled) { Words(text, align = TextAlign.Center) }

@Composable
fun SideButton(text: CharSequence, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.defaultMinSize(minHeight = 48.dp), enabled = enabled) { Words(text, align = TextAlign.Center) }

@Composable
fun SwitchRow(title: CharSequence, checked: Boolean, modifier: Modifier = Modifier, text: CharSequence? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).toggleable(checked, enabled, Role.Switch, onValueChange = onChange),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Words(title, color = App.colors.ink)
        if (text != null) Muted(text)
    }
    Switch(checked, onCheckedChange = null, enabled = enabled)
}

/** A question before something that cannot be undone, or that would surprise. */
@Composable
fun AskDialog(title: CharSequence, text: CharSequence, yes: CharSequence, no: CharSequence = tr(R.string.not_now), onDismiss: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Words(title) }, text = { Words(text) },
    confirmButton = { TextButton({ onDismiss(); onYes() }) { Words(yes) } },
    dismissButton = { TextButton(onDismiss) { Words(no) } },
)

@Composable
fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)
