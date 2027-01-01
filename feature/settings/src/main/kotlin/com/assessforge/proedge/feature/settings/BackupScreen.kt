package com.assessforge.proedge.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.backup.BackupDesk
import com.assessforge.proedge.core.backup.DeskWork
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.backup.BackupRefusal
import id.psychotez.backup.Manifest
import id.psychotez.backup.backupName
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class BackupModel @Inject constructor(private val desk: BackupDesk, settings: AppSettings, private val clock: SessionClock) : ViewModel() {
    val work = desk.work
    val savedAt = settings.values.map { it.savedAt.takeIf { at -> at > 0 } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun name() = backupName(Instant.ofEpochMilli(clock.wall()).atZone(ZoneId.systemDefault()).toLocalDateTime())
    fun save(to: Uri, personality: Boolean, transcripts: Boolean) = desk.save(to, Manifest.Includes(personality, transcripts))
    fun restore(from: Uri) = desk.restore(from)
    fun seen() = desk.seen()
}

/** One file that holds the whole history, and the way back. */
@Composable
fun BackupScreen(go: SettingsNavigation, model: BackupModel = hiltViewModel()) {
    val work by model.work.collectAsStateWithLifecycle(); val savedAt by model.savedAt.collectAsStateWithLifecycle(); val busy = work is DeskWork.Busy
    var personality by rememberSaveable { mutableStateOf(false) }; var transcripts by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ZIP)) { it?.let { to -> model.save(to, personality, transcripts) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::restore) }
    ScreenFrame(tr(R.string.backup_title), go::back) { modifier ->
        CardList(modifier) {
            work?.let { w -> item(key = "work") { Work(w, model::seen) } }
            item(key = "save") { InfoCard {
                CardTitle(tr(R.string.backup_save)); Words(tr(R.string.backup_save_text))
                SwitchRow(tr(R.string.backup_personality), personality, enabled = !busy) { personality = it }; SwitchRow(tr(R.string.backup_transcripts), transcripts, enabled = !busy) { transcripts = it }
                Muted(tr(R.string.backup_never)); MainButton(tr(R.string.backup_save_button), Modifier.fillMaxWidth(), enabled = !busy) { model.seen(); save.launch(model.name()) }
                savedAt?.let { Muted(tr(R.string.backup_last, dayText(it))) }
            } }
            item(key = "restore") { InfoCard {
                CardTitle(tr(R.string.backup_restore)); Words(tr(R.string.backup_restore_text)); Muted(tr(R.string.backup_restore_books))
                // Some file pages give a zip file another type, so everything can be chosen. What it is shows when it is read.
                SideButton(tr(R.string.backup_restore_button), Modifier.fillMaxWidth(), enabled = !busy) { model.seen(); open.launch(arrayOf("*/*")) }
            } }
        }
    }
}
private const val ZIP = "application/zip"

@Composable
internal fun dayText(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))

@Composable
private fun Work(w: DeskWork, onSeen: () -> Unit) = InfoCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, border = App.colors.accent) {
    when (w) {
        is DeskWork.Busy -> { Words(tr(if (w.saving) R.string.backup_saving else R.string.backup_reading)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        is DeskWork.Saved -> { StatusLine(UiR.drawable.ic_tick, tr(R.string.backup_saved), App.colors.good); if (w.name.isNotEmpty()) Words(w.name); Muted(listOf(tr(R.string.backup_answers) to "attempt", tr(R.string.backup_tests) to "pack_run").map { (name, table) -> "$name: ${number(w.manifest.tables[table]?.rows ?: 0)}" }.joinToString(" · ")) }
        DeskWork.NotSaved -> WarningLine(tr(R.string.backup_not_saved))
        is DeskWork.Refused -> WarningLine(tr(when (w.why) { null -> R.string.backup_unreadable; BackupRefusal.NO_BACKUP -> R.string.backup_other; BackupRefusal.DAMAGED -> R.string.backup_damaged; BackupRefusal.NEWER -> R.string.backup_newer; BackupRefusal.TOO_LARGE -> R.string.backup_large; BackupRefusal.NO_SPACE -> R.string.backup_no_space }))
        is DeskWork.Restored -> Report(w)
    }
    if (w !is DeskWork.Busy) SideButton(tr(UiR.string.got_it), onClick = onSeen)
}

@Composable
private fun Report(w: DeskWork.Restored) {
    StatusLine(UiR.drawable.ic_tick, tr(R.string.backup_back), App.colors.good); runCatching { Instant.parse(w.createdAt).toEpochMilli() }.getOrNull()?.let { Muted(tr(R.string.backup_from, dayText(it))) }
    for ((name, tables) in GROUPS) { val m = w.report.of(*tables); if (m.added + m.here > 0) Words(tr(R.string.backup_group, tr(name), number(m.added), number(m.here))) }
    if (w.report.renumbered > 0) Muted(trCount(R.plurals.backup_renumbered, w.report.renumbered)); if (w.report.unknown.isNotEmpty()) Muted(tr(R.string.backup_unknown, w.report.unknown.joinToString(", ")))
    Muted(tr(R.string.backup_restore_books))
}
private val GROUPS = listOf(
    R.string.backup_answers to arrayOf("attempt"), R.string.backup_tests to arrayOf("pack_run"), R.string.backup_checks to arrayOf("check_session"),
    R.string.backup_plans to arrayOf("day_plan", "training_rule", "position_target", "external_result", "exam_plan", "own_pack", "user_decision", "skill_note"),
    R.string.backup_interviews to arrayOf("interview_take"), R.string.backup_questionnaires to arrayOf("personality_attempt"),
)
@Composable
internal fun number(n: Int): String = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(n)
