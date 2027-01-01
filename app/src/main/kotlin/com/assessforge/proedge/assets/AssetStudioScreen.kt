package com.assessforge.proedge.assets

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.R
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.assets.AssetStudioViewModel.Action
import com.assessforge.proedge.core.assets.AssetPackDownloadWorker
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.HealReport
import com.assessforge.proedge.core.assets.ImportStatus
import com.assessforge.proedge.core.assets.PackCategory
import com.assessforge.proedge.core.assets.PackStatus
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.database.StorageTier
import com.assessforge.proedge.home.NotificationBanner
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.tr

@Composable
fun AssetStudioScreen(modifier: Modifier = Modifier, viewModel: AssetStudioViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onAction(Action.Resumed)
        onPauseOrDispose { }
    }
    var choosingAll by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { viewModel.onAction(Action.Import(it)) } }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.onAction(Action.Resumed) }

    // The question about notifications comes at the first download, when its use is obvious.
    fun startDownload(action: Action) {
        if (Build.VERSION.SDK_INT >= 33 && !state.canNotify) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        viewModel.onAction(action)
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { NotificationBanner(state.canNotify) }
        item { StorageCard(state, viewModel::onAction) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.missing.isNotEmpty()) Button(onClick = { choosingAll = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.assets_download_all)) }
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = state.import !is ImportStatus.Copying) { Text(stringResource(R.string.assets_import)) }
                OutlinedButton(onClick = { viewModel.onAction(Action.SelfHeal) }, Modifier.fillMaxWidth(), enabled = !state.healing) {
                    Text(stringResource(if (state.healing) R.string.assets_healing else R.string.assets_heal))
                }
                state.import?.let { ImportLine(it) }
                state.healed?.let { HealLine(it) }
            }
        }
        for (category in PackCategory.entries) {
            val group = state.packs.filter { it.pack.category == category }
            if (group.isEmpty()) continue
            item(key = category.name) { SectionTitle(stringResource(categoryName(category))) }
            items(group, key = { it.pack.id }) { status ->
                PackCard(status, state, onAction = { action -> if (action is Action.Download) startDownload(action) else viewModel.onAction(action) }, onDelete = { deleting = status.pack.id })
            }
        }
    }

    if (choosingAll) DownloadAllDialog(state, onDismiss = { choosingAll = false }) { ids -> choosingAll = false; startDownload(Action.DownloadAll(ids)) }
    state.packs.find { it.pack.id == deleting }?.let { status ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.assets_delete_title, status.pack.name)) },
            text = { Text(stringResource(if (status.pack.id.startsWith(AssetPackRepository.CUSTOM)) R.string.assets_delete_custom else R.string.assets_delete_text, fileSize(status.pack.bytes))) },
            confirmButton = { TextButton(onClick = { deleting = null; viewModel.onAction(Action.Delete(status.pack.id)) }) { Text(stringResource(R.string.assets_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(UiR.string.keep)) } },
        )
    }
}

@Composable
private fun StorageCard(state: AssetStudioViewModel.State, onAction: (Action) -> Unit) = InfoCard {
    Text(stringResource(R.string.storage_title), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        for (root in state.roots) {
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .selectable(root.tier == state.settings.tier, role = Role.RadioButton) { onAction(Action.SelectStorage(root.tier)) },
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = root.tier == state.settings.tier, onClick = null)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (root.tier == StorageTier.INTERNAL) R.string.storage_internal else R.string.storage_card))
                    Muted(stringResource(R.string.storage_free, fileSize(root.freeBytes), fileSize(root.totalBytes)))
                    LinearProgressIndicator(progress = { 1f - root.freeBytes.toFloat() / root.totalBytes.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (state.roots.none { it.tier == StorageTier.MICROSD }) Muted(stringResource(R.string.storage_no_card))
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).toggleable(state.settings.wifiOnly, role = Role.Switch) { onAction(Action.SetWifiOnly(it)) },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.storage_wifi_only), Modifier.weight(1f))
        Switch(checked = state.settings.wifiOnly, onCheckedChange = null)
    }
}

@Composable
private fun PackCard(status: PackStatus, state: AssetStudioViewModel.State, onAction: (Action) -> Unit, onDelete: () -> Unit) {
    val (pack, row) = status
    InfoCard(border = if (row.state == PackState.COMPLETED) App.colors.good else App.colors.outline.copy(alpha = 0.45f)) {
        Text(pack.name, style = MaterialTheme.typography.titleMedium)
        Muted(listOfNotNull(pack.locale, fileSize(pack.bytes), pack.license.ifEmpty { null }, if (pack.recommended) stringResource(R.string.assets_recommended) else null).joinToString(" · "))
        /* A phone sold with 6 GB shows a little less. */ if (pack.minRamGb > state.memoryGb + 1 && row.state != PackState.COMPLETED) StatusLine(UiR.drawable.ic_warning, stringResource(R.string.assets_needs_memory, pack.minRamGb), App.colors.warn)
        // A model the user brought along cannot be downloaded again.
        val gone = pack.id.startsWith(AssetPackRepository.CUSTOM) && !row.state.isWorking && row.state != PackState.COMPLETED
        if (gone) Failure(stringResource(R.string.state_custom_gone), row.errorMessage) else PackStateLine(status, state.settings.wifiOnly)
        state.modelTest?.takeIf { it.packId == pack.id }?.let { ModelTestLine(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                gone -> OutlinedButton(onClick = { onAction(Action.Delete(pack.id)) }) { Text(stringResource(R.string.assets_remove)) }
                row.state.isWorking -> OutlinedButton(onClick = { onAction(Action.Cancel(pack.id)) }) { Text(stringResource(UiR.string.cancel)) }
                row.state == PackState.COMPLETED -> {
                    if (pack.category == PackCategory.LLM) OutlinedButton(onClick = { onAction(Action.TestModel(pack.id)) }, enabled = state.modelTest?.running != true) { Text(stringResource(R.string.model_test)) }
                    OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.assets_delete)) }
                }
                row.state == PackState.FAILED_NETWORK || row.state == PackState.FAILED_DISK_SPACE -> {
                    Button(onClick = { onAction(Action.Download(pack.id)) }) { Text(stringResource(R.string.assets_resume)) }
                    OutlinedButton(onClick = { onAction(Action.Download(pack.id, clean = true)) }) { Text(stringResource(R.string.assets_restart)) }
                }
                row.state.isFailed -> Button(onClick = { onAction(Action.Download(pack.id, clean = true)) }) { Text(stringResource(R.string.assets_retry_clean)) }
                else -> Button(onClick = { onAction(Action.Download(pack.id)) }) { Text(stringResource(R.string.assets_download)) }
            }
        }
    }
}

@Composable
private fun PackStateLine(status: PackStatus, wifiOnly: Boolean) {
    val row = status.row
    val announce = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (row.state) {
        PackState.IDLE -> StatusLine(UiR.drawable.ic_download, stringResource(R.string.state_idle), App.colors.inkSoft)
        PackState.CANCELLED -> StatusLine(UiR.drawable.ic_download, stringResource(R.string.state_cancelled), App.colors.inkSoft)
        PackState.COMPLETED -> StatusLine(UiR.drawable.ic_check, tr(R.string.state_ready), App.colors.good, announce)
        PackState.FAILED_NETWORK -> Failure(stringResource(R.string.state_failed_network, fileSize(row.bytesDownloaded)), row.errorMessage)
        PackState.FAILED_CHECKSUM -> Failure(stringResource(R.string.state_failed_checksum), row.errorMessage)
        PackState.FAILED_CORRUPT_ARCHIVE -> Failure(stringResource(R.string.state_failed_archive), row.errorMessage)
        PackState.FAILED_DISK_SPACE -> {
            val missing = row.errorMessage?.removePrefix(AssetPackDownloadWorker.MISSING)?.toLongOrNull()
            if (missing != null) Failure(stringResource(R.string.state_failed_space, fileSize(missing)), null)
            else Failure(stringResource(R.string.state_failed_storage), row.errorMessage)
        }
        else -> {
            val waiting = row.state == PackState.QUEUED || row.state == PackState.CONNECTING || (row.isIndeterminateSize && row.state == PackState.DOWNLOADING_BYTES)
            if (waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { row.percent / 100f }, Modifier.fillMaxWidth())
            Text(
                when (row.state) {
                    PackState.QUEUED -> stringResource(if (wifiOnly) R.string.state_queued_wifi else R.string.state_queued)
                    PackState.CONNECTING -> stringResource(R.string.state_connecting)
                    PackState.VERIFYING_SHA256 -> stringResource(R.string.state_verifying, row.percent)
                    PackState.EXTRACTING_ARCHIVE -> stringResource(R.string.state_unpacking, row.percent)
                    PackState.VALIDATING_MANIFEST_AND_MODELS, PackState.COMMITTING_ATOMIC_RENAME -> stringResource(R.string.state_checking, row.percent)
                    else -> downloadText(status)
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun downloadText(status: PackStatus): String {
    val row = status.row
    if (row.isIndeterminateSize) return stringResource(R.string.state_downloading_unknown, fileSize(row.bytesDownloaded))
    val left = (row.expectedBytes - row.bytesDownloaded).coerceAtLeast(0)
    val time = if (row.bytesPerSecond > 0) left / row.bytesPerSecond else null
    return listOfNotNull(
        stringResource(R.string.state_downloading, row.percent, fileSize(row.bytesDownloaded), fileSize(row.expectedBytes)),
        if (row.bytesPerSecond > 0) stringResource(R.string.per_second, fileSize(row.bytesPerSecond)) else null,
        time?.let { if (it < 60) stringResource(R.string.seconds_left, it) else stringResource(R.string.minutes_left, (it + 59) / 60) },
    ).joinToString(" · ")
}

@Composable
private fun Failure(text: String, detail: String?) {
    StatusLine(UiR.drawable.ic_warning, text, App.colors.warn, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (detail != null) Muted(detail)
}

@Composable
private fun ModelTestLine(test: AssetStudioViewModel.ModelTest) {
    when {
        test.error != null -> Failure(stringResource(R.string.model_test_failed), test.error)
        test.answer.isEmpty() -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Muted(stringResource(R.string.model_loading)) }
        else -> {
            Text("“${test.answer}”")
            test.tokensPerSecond?.let { Muted(stringResource(R.string.model_speed, it)) }
        }
    }
}

@Composable
private fun ImportLine(status: ImportStatus) = when (status) {
    is ImportStatus.Copying -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Muted(stringResource(R.string.state_copying, status.fileName)) }
    is ImportStatus.Accepted -> StatusLine(UiR.drawable.ic_check, stringResource(R.string.import_accepted, status.packName), App.colors.good)
    is ImportStatus.Refused -> StatusLine(
        UiR.drawable.ic_warning,
        stringResource(
            when (status.reason) {
                ImportStatus.Reason.NOT_A_PACK -> R.string.import_not_a_pack
                ImportStatus.Reason.NO_SPACE -> R.string.import_no_space
                ImportStatus.Reason.UNREADABLE -> R.string.import_unreadable
            },
            status.fileName,
        ),
        App.colors.warn,
    )
}

@Composable
private fun HealLine(report: HealReport) {
    if (report.damaged.isEmpty()) {
        StatusLine(UiR.drawable.ic_check, pluralStringResource(R.plurals.heal_good, report.ready, report.ready), App.colors.good)
    } else {
        StatusLine(UiR.drawable.ic_warning, stringResource(R.string.heal_damaged, report.damaged.joinToString()), App.colors.warn)
    }
    if (report.finishing > 0) Muted(pluralStringResource(R.plurals.heal_finishing, report.finishing, report.finishing))
    if (report.freedBytes > 0) Muted(stringResource(R.string.heal_freed, fileSize(report.freedBytes)))
}

@Composable
private fun DownloadAllDialog(state: AssetStudioViewModel.State, onDismiss: () -> Unit, onChoose: (List<String>) -> Unit) {
    fun size(packs: List<PackStatus>) = packs.sumOf { it.pack.bytes }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assets_download_all)) },
        text = { Text(stringResource(if (state.settings.wifiOnly) R.string.download_all_text_wifi else R.string.download_all_text)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (state.recommended.isNotEmpty()) TextButton(onClick = { onChoose(state.recommended.map { it.pack.id }) }) { Text(stringResource(R.string.download_recommended, fileSize(size(state.recommended)))) }
                TextButton(onClick = { onChoose(state.missing.map { it.pack.id }) }) { Text(stringResource(R.string.download_everything, fileSize(size(state.missing)))) }
                TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.not_now)) }
            }
        },
    )
}

private fun categoryName(category: PackCategory) = when (category) {
    PackCategory.LLM -> R.string.category_llm
    PackCategory.ASR -> R.string.category_asr
    PackCategory.TTS -> R.string.category_tts
    PackCategory.VIDEO -> R.string.category_video
    PackCategory.REF_INDEX -> R.string.category_index
}
