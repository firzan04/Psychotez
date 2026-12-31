package com.assessforge.proedge.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.R
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.audio.AudioHealthViewModel.Action
import com.assessforge.proedge.core.audio.AudioRoute
import com.assessforge.proedge.core.audio.FocusState
import com.assessforge.proedge.core.audio.SpeechResult
import com.assessforge.proedge.core.audio.VoiceLayer
import com.assessforge.proedge.core.database.AudioHealth
import com.assessforge.proedge.core.database.AudioHealthRow
import com.assessforge.proedge.core.database.AudioKind
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SystemPages

@Composable
fun AudioHealthScreen(modifier: Modifier = Modifier, viewModel: AudioHealthViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { state.output?.let { OutputCard(it, viewModel::onAction) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.onAction(Action.CheckAll) }, Modifier.fillMaxWidth(), enabled = !state.test.checking) {
                    Text(stringResource(if (state.test.checking) R.string.audio_checking else R.string.audio_check_all))
                }
                if (state.test.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        for (kind in AudioKind.entries) {
            val group = state.rows.filter { it.kind == kind }
            if (group.isEmpty()) continue
            item(key = kind.name) { SectionTitle(stringResource(kindName(kind))) }
            items(group, key = { it.voiceOrSfxId }) { row -> HealthCard(row, state.test, viewModel::onAction) }
        }
    }
}

@Composable
private fun OutputCard(output: AudioHealthViewModel.Output, onAction: (Action) -> Unit) = InfoCard {
    val context = LocalContext.current
    Text(stringResource(R.string.audio_output), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(routeName(output.route)))
    Muted(stringResource(R.string.audio_rate, output.sampleRate / 1000.0))
    Muted(stringResource(focusName(output.focus)))
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).toggleable(output.preferSystem, role = Role.Switch) { onAction(Action.PreferSystemVoice(it)) },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.audio_prefer_system), Modifier.weight(1f))
        Switch(checked = output.preferSystem, onCheckedChange = null)
    }
    TextButton(onClick = { SystemPages.speechEngines(context) }) { Text(stringResource(R.string.audio_system_settings)) }
}

@Composable
private fun HealthCard(row: AudioHealthRow, test: AudioHealthViewModel.Test, onAction: (Action) -> Unit) = InfoCard {
    val name = row.voiceOrSfxId.substringAfter(':').substringBefore(':')
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listOfNotNull(name.lowercase().replace('_', ' ').takeIf { row.kind == AudioKind.SYNTH_SFX } ?: name, row.locale?.takeIf { it != name }).joinToString(" · "))
            when (row.status) {
                AudioHealth.OK -> StatusLine(UiR.drawable.ic_check, stringResource(R.string.health_ok), App.colors.good)
                AudioHealth.FALLBACK -> StatusLine(R.drawable.ic_swap, stringResource(R.string.health_fallback), App.colors.accent)
                AudioHealth.MISSING -> StatusLine(UiR.drawable.ic_download, stringResource(if (row.kind == AudioKind.SYSTEM_TTS) R.string.health_system_missing else R.string.health_missing), App.colors.warn)
                AudioHealth.CORRUPT -> StatusLine(UiR.drawable.ic_warning, stringResource(R.string.health_corrupt), App.colors.bad)
            }
            row.lastErrorMsg?.let { Muted(it) }
        }
        val playing = test.playing == row.voiceOrSfxId
        val label = stringResource(if (playing) R.string.audio_stop else R.string.audio_test)
        val description = "$label $name"
        OutlinedButton(onClick = { onAction(if (playing) Action.Stop else Action.Play(row)) }, Modifier.semantics { contentDescription = description }) { Text(label) }
    }
    if (test.played == row.voiceOrSfxId) TestResult(test)
}

@Composable
private fun TestResult(test: AudioHealthViewModel.Test) {
    val result = test.result
    when {
        test.error != null -> StatusLine(UiR.drawable.ic_warning, test.error, App.colors.warn)
        result is SpeechResult.Interrupted -> Muted(stringResource(R.string.played_interrupted))
        result is SpeechResult.Spoken -> {
            Muted(
                when (result.choice.layer) {
                    VoiceLayer.NEURAL -> stringResource(R.string.played_neural, result.choice.voiceId.orEmpty())
                    VoiceLayer.SYSTEM -> stringResource(R.string.played_system, result.choice.locale.orEmpty())
                    VoiceLayer.TONE -> stringResource(R.string.played_tone)
                },
            )
            result.problems.forEach { Muted(it) }
        }
    }
}

private fun kindName(kind: AudioKind) = when (kind) {
    AudioKind.NEURAL_TTS -> R.string.kind_neural
    AudioKind.SYSTEM_TTS -> R.string.kind_system
    AudioKind.AUDIO_CLIP -> R.string.kind_clip
    AudioKind.SYNTH_SFX -> R.string.kind_effects
}

private fun routeName(route: AudioRoute) = when (route) {
    AudioRoute.WIRED -> R.string.route_wired
    AudioRoute.USB -> R.string.route_usb
    AudioRoute.BLUETOOTH -> R.string.route_bluetooth
    AudioRoute.SPEAKER -> R.string.route_speaker
    AudioRoute.OTHER -> R.string.route_other
}

private fun focusName(focus: FocusState) = when (focus) {
    FocusState.NONE -> R.string.focus_none
    FocusState.HELD -> R.string.focus_held
    FocusState.DUCKED -> R.string.focus_ducked
    FocusState.PAUSED -> R.string.focus_paused
    FocusState.LOST -> R.string.focus_lost
}
