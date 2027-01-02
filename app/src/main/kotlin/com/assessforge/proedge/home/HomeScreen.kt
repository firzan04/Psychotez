package com.assessforge.proedge.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.assessforge.proedge.BuildConfig
import com.assessforge.proedge.R
import com.assessforge.proedge.Routes
import com.assessforge.proedge.core.nativeai.NativeRuntime
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SystemPages

@Composable
fun HomeScreen(state: HomeViewModel.State, onAction: (HomeViewModel.Action) -> Unit, open: (String) -> Unit, modifier: Modifier = Modifier) {
    LifecycleResumeEffect(Unit) {
        onAction(HomeViewModel.Action.Resumed)
        onPauseOrDispose { }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Muted(stringResource(R.string.home_intro))
        NotificationBanner(state.phone.canNotify)
        InfoCard {
            Text(stringResource(R.string.home_library), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_library_text))
            Button(onClick = { open(Routes.LIBRARY) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_library)) }
        }
        InfoCard {
            Text(stringResource(R.string.assets_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_assets_text))
            StatusLine(UiR.drawable.ic_check, stringResource(R.string.home_packs_ready, state.ready, state.total), if (state.ready > 0) App.colors.good else App.colors.inkSoft)
            if (state.working > 0) StatusLine(UiR.drawable.ic_download, pluralStringResource(R.plurals.home_packs_working, state.working, state.working), App.colors.accent)
            if (state.failed > 0) StatusLine(UiR.drawable.ic_warning, pluralStringResource(R.plurals.home_packs_failed, state.failed, state.failed), App.colors.warn)
            Button(onClick = { open(Routes.ASSETS) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_assets)) }
        }
        InfoCard {
            Text(stringResource(R.string.home_assistant), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_assistant_text))
            OutlinedButton(onClick = { open(Routes.ASSISTANT) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_assistant)) }
        }
        InfoCard {
            Text(stringResource(R.string.audio_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_audio_text))
            OutlinedButton(onClick = { open(Routes.AUDIO) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_audio)) }
        }
        InfoCard {
            Text(stringResource(R.string.home_access), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_access_text))
            OutlinedButton(onClick = { open(Routes.ACCESS) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_access)) }
        }
        InfoCard {
            Text(stringResource(R.string.home_training), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_training_text))
            OutlinedButton(onClick = { open(Routes.TRAINING) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_training)) }
        }
        InfoCard {
            Text(stringResource(R.string.home_data), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_data_text))
            for ((place, name) in listOf(Routes.BACKUP to R.string.home_open_backup, Routes.DATA to R.string.home_open_data, Routes.PRIVACY to R.string.home_open_privacy)) OutlinedButton(onClick = { open(place) }, Modifier.fillMaxWidth()) { Text(stringResource(name)) }
        }
        BatteryCard(state.phone.batteryFree)
        SectionTitle(stringResource(R.string.home_phone))
        state.ai?.let { AiCard(it) }
        OutlinedButton(onClick = { open(Routes.ABOUT) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_about)) }
        Muted(stringResource(R.string.home_version, BuildConfig.VERSION_NAME))
    }
}

@Composable
fun NotificationBanner(canNotify: Boolean) {
    if (canNotify) return
    val context = LocalContext.current
    InfoCard(border = App.colors.warn) {
        StatusLine(UiR.drawable.ic_warning, stringResource(R.string.notify_off_title), App.colors.warn)
        Muted(stringResource(R.string.notify_off_text))
        Button(onClick = { SystemPages.notifications(context) }) { Text(stringResource(R.string.notify_off_button)) }
    }
}

/** MIUI and HyperOS stop apps that they do not know. Two settings prevent that. */
@Composable
private fun BatteryCard(batteryFree: Boolean) {
    val context = LocalContext.current
    if (batteryFree && !SystemPages.isXiaomi) return
    InfoCard {
        Text(stringResource(R.string.battery_title), style = MaterialTheme.typography.titleMedium)
        Muted(stringResource(R.string.battery_text))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (batteryFree) StatusLine(UiR.drawable.ic_check, stringResource(R.string.battery_done), App.colors.good)
            else OutlinedButton(onClick = { SystemPages.battery(context) }) { Text(stringResource(R.string.battery_button)) }
            if (SystemPages.isXiaomi) OutlinedButton(onClick = { SystemPages.xiaomiPermissions(context) }) { Text(stringResource(R.string.battery_xiaomi)) }
        }
    }
}

@Composable
private fun AiCard(ai: HomeViewModel.AiState) = InfoCard {
    when (val status = ai.status) {
        is NativeRuntime.AiStatus.Ready -> StatusLine(UiR.drawable.ic_check, stringResource(R.string.ai_ready), App.colors.good)
        is NativeRuntime.AiStatus.Unavailable -> {
            StatusLine(UiR.drawable.ic_warning, stringResource(R.string.ai_missing), App.colors.warn)
            Muted(status.reason)
        }
    }
    val cpu = ai.cpu
    Muted(
        if (cpu.bigCores.isEmpty()) stringResource(R.string.cpu_equal, cpu.coreKhz.size)
        else stringResource(R.string.cpu_big, cpu.coreKhz.size, cpu.bigCores.size, cpu.coreKhz[cpu.bigCores.first()] / 1_000_000.0),
    )
    if (cpu.pinError != 0) Muted(stringResource(R.string.cpu_no_pin))
}
