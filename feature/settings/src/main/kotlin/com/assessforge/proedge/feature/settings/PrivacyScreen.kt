package com.assessforge.proedge.feature.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.backup.CrashBook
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
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.codeStyle
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class PrivacyModel @Inject constructor(@param:ApplicationContext private val context: Context, private val crash: CrashBook) : ViewModel() {
    data class Stopped(val at: Long, val text: String)
    private val mutable = MutableStateFlow<Stopped?>(null); val stopped = mutable.asStateFlow()
    /** True after the text was saved, false when that failed. */
    private val mutableSaved = MutableStateFlow<Boolean?>(null); val saved = mutableSaved.asStateFlow()
    init { look() }
    private fun look() { viewModelScope.launch { mutable.value = withContext(Dispatchers.IO) { crash.read()?.let { Stopped(crash.at ?: 0, it) } } } }
    fun save(to: Uri) { val s = mutable.value ?: return; viewModelScope.launch { mutableSaved.value = withContext(Dispatchers.IO) { try { context.contentResolver.openOutputStream(to, "w")!!.use { it.write(s.text.toByteArray()) }; true } catch (_: Exception) { false } } } }
    fun forget() { viewModelScope.launch { withContext(Dispatchers.IO) { crash.forget() }; mutableSaved.value = null; look() } }
}

/** Where each kind of data lies, and whether it ever leaves the phone. */
@Composable
fun PrivacyScreen(go: SettingsNavigation, model: PrivacyModel = hiltViewModel()) {
    val stopped by model.stopped.collectAsStateWithLifecycle(); val saved by model.saved.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { it?.let(model::save) }
    ScreenFrame(tr(R.string.privacy_title), go::back) { modifier ->
        CardList(modifier) {
            stopped?.let { s -> item(key = "crash") { InfoCard(border = App.colors.warn) {
                CardTitle(tr(R.string.crash_title)); Words(tr(R.string.crash_text, dayText(s.at)))
                if (open) Text(s.text, Modifier.horizontalScroll(rememberScrollState()), style = codeStyle()) else SideButton(tr(R.string.crash_show), Modifier.fillMaxWidth()) { open = true }
                MainButton(tr(R.string.crash_save), Modifier.fillMaxWidth()) { save.launch("assessforge-error.txt") }; SideButton(tr(UiR.string.delete), Modifier.fillMaxWidth(), onClick = model::forget)
                saved?.let { if (it) StatusLine(UiR.drawable.ic_tick, tr(R.string.crash_saved), App.colors.good) else WarningLine(tr(R.string.crash_not_saved)) }
            } } }
            item(key = "none") { InfoCard { CardTitle(tr(R.string.privacy_none_title)); Words(tr(R.string.privacy_none)) } }
            for ((i, row) in ROWS.withIndex()) item(key = "row$i") { InfoCard {
                CardTitle(tr(row[0])); Muted(tr(R.string.privacy_kept)); Words(tr(row[1])); Muted(tr(R.string.privacy_leaves)); Words(tr(row[2]))
            } }
            item(key = "google") { InfoCard { CardTitle(tr(R.string.privacy_google)); Words(tr(R.string.privacy_google_text)) } }
        }
    }
}
private val ROWS = listOf(
    intArrayOf(R.string.privacy_answers, R.string.privacy_in_app, R.string.privacy_answers_out), intArrayOf(R.string.privacy_personality, R.string.privacy_in_app, R.string.privacy_personality_out),
    intArrayOf(R.string.privacy_videos, R.string.privacy_videos_in, R.string.privacy_videos_out), intArrayOf(R.string.privacy_texts, R.string.privacy_in_app, R.string.privacy_texts_out),
    intArrayOf(R.string.privacy_books, R.string.privacy_in_app, R.string.privacy_books_out), intArrayOf(R.string.privacy_forms, R.string.privacy_in_app, R.string.privacy_forms_out),
    intArrayOf(R.string.privacy_keys, R.string.privacy_keys_in, R.string.privacy_keys_out), intArrayOf(R.string.privacy_packs, R.string.privacy_in_app, R.string.privacy_packs_out),
)
