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
import com.assessforge.proedge.Palette
import com.assessforge.proedge.R
import com.assessforge.proedge.Screen
import com.assessforge.proedge.core.nativeai.NativeRuntime
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SystemPages

@Composable
fun HomeScreen(state: HomeViewModel.State, onAction: (HomeViewModel.Action) -> Unit, open: (Screen) -> Unit, modifier: Modifier = Modifier) {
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
            Text(stringResource(R.string.assets_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_assets_text))
            StatusLine(R.drawable.ic_check, stringResource(R.string.home_packs_ready, state.ready, state.total), if (state.ready > 0) Palette.MintSuccess else Palette.SlateMuted)
            if (state.working > 0) StatusLine(R.drawable.ic_download, pluralStringResource(R.plurals.home_packs_working, state.working, state.working), Palette.ElectricCyan)
            if (state.failed > 0) StatusLine(R.drawable.ic_warning, pluralStringResource(R.plurals.home_packs_failed, state.failed, state.failed), Palette.SolarAmber)
            Button(onClick = { open(Screen.ASSETS) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_assets)) }
        }
        InfoCard {
            Text(stringResource(R.string.audio_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.home_audio_text))
            OutlinedButton(onClick = { open(Screen.AUDIO) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_audio)) }
        }
        BatteryCard(state.phone.batteryFree)
        SectionTitle(stringResource(R.string.home_phone))
        state.ai?.let { AiCard(it) }
        Muted(stringResource(R.string.home_next))
        Muted(stringResource(R.string.home_version, BuildConfig.VERSION_NAME))
    }
}

@Composable
fun NotificationBanner(canNotify: Boolean) {
    if (canNotify) return
    val context = LocalContext.current
    InfoCard(border = Palette.SolarAmber) {
        StatusLine(R.drawable.ic_warning, stringResource(R.string.notify_off_title), Palette.SolarAmber)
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
            if (batteryFree) StatusLine(R.drawable.ic_check, stringResource(R.string.battery_done), Palette.MintSuccess)
            else OutlinedButton(onClick = { SystemPages.battery(context) }) { Text(stringResource(R.string.battery_button)) }
            if (SystemPages.isXiaomi) OutlinedButton(onClick = { SystemPages.xiaomiPermissions(context) }) { Text(stringResource(R.string.battery_xiaomi)) }
        }
    }
}

@Composable
private fun AiCard(ai: HomeViewModel.AiState) = InfoCard {
    when (val status = ai.status) {
        is NativeRuntime.AiStatus.Ready -> StatusLine(R.drawable.ic_check, stringResource(R.string.ai_ready), Palette.MintSuccess)
        is NativeRuntime.AiStatus.Unavailable -> {
            StatusLine(R.drawable.ic_warning, stringResource(R.string.ai_missing), Palette.SolarAmber)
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
