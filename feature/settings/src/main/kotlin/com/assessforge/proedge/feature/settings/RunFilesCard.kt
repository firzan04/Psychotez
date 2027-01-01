package com.assessforge.proedge.feature.settings

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.backup.FileWords
import com.assessforge.proedge.core.backup.RunFiles
import com.assessforge.proedge.core.backup.TreeFolder
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalSkills
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.model.Lang
import java.text.DecimalFormatSymbols
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves one run into a folder that the person chose once. Android remembers that choice for the app. */
@HiltViewModel
class RunFilesModel @Inject constructor(@param:ApplicationContext private val context: Context, private val files: RunFiles) : ViewModel() {
    /** @property folder the name of the folder, or null while none is chosen. @property saved the names of the new files. @property failed the folder did not take them */
    data class State(val folder: String? = null, val busy: Boolean = false, val saved: List<String> = emptyList(), val failed: Boolean = false)
    private val mutable = MutableStateFlow(State()); val state = mutable.asStateFlow()
    private val resolver get() = context.contentResolver
    private val held get() = resolver.persistedUriPermissions.filter { it.isWritePermission && DocumentsContract.isTreeUri(it.uri) }.maxByOrNull { it.persistedTime }?.uri
    init { viewModelScope.launch { val name = withContext(Dispatchers.IO) { held?.let(::name) }; mutable.update { it.copy(folder = name) } } }

    /** The folder before this one is given back. */
    fun choose(tree: Uri) {
        val before = held
        try { resolver.takePersistableUriPermission(tree, RIGHTS); if (before != null && before != tree) resolver.releasePersistableUriPermission(before, RIGHTS) } catch (_: SecurityException) { /* this place does not remember. Once more is then asked next time. */ }
        mutable.update { it.copy(folder = name(tree), failed = false, saved = emptyList()) }
    }
    fun save(runId: String, page: Boolean, lang: Lang, skill: (String) -> String) {
        val tree = held ?: return mutable.update { it.copy(folder = null) }; if (mutable.value.busy) return; mutable.update { it.copy(busy = true, failed = false, saved = emptyList()) }
        viewModelScope.launch {
            val words = withContext(Dispatchers.IO) { FileWords(ContextCompat.getContextForLanguage(context), lang, comma(), skill) }
            val saved = try { files.save(runId, TreeFolder(resolver, tree), words, page).orEmpty() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("RunFiles", "the files were not written: ${e.javaClass.simpleName}"); null }
            mutable.update { it.copy(busy = false, saved = saved.orEmpty(), failed = saved.isNullOrEmpty()) }
        }
    }
    private fun name(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').substringAfterLast('/').ifEmpty { "/" }
    /** As the region of the phone writes numbers, whatever the language of the app is. */
    private fun comma(): Boolean {
        val locales = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).systemLocales else Resources.getSystem().configuration.locales
        return DecimalFormatSymbols.getInstance(if (locales.isEmpty) Locale.getDefault() else locales[0]).decimalSeparator == ','
    }
    private companion object { const val RIGHTS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION }
}

@Composable
fun RunFilesCard(runId: String, model: RunFilesModel = hiltViewModel()) {
    val s by model.state.collectAsStateWithLifecycle(); var open by rememberSaveable { mutableStateOf(false) }; var page by rememberSaveable { mutableStateOf(false) }; val lang = langOf(); val skills = LocalSkills.current
    fun save() = model.save(runId, page, lang) { id -> skills[id]?.let { if (lang == Lang.ID) it.id else it.en } ?: id }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { tree -> model.choose(tree); save() } }
    if (!open) return SideButton(tr(R.string.files_open), Modifier.fillMaxWidth()) { open = true }
    InfoCard {
        CardTitle(tr(R.string.files_title)); Words(tr(R.string.files_text)); Muted(tr(R.string.files_books))
        SwitchRow(tr(R.string.files_page), page, enabled = !s.busy) { page = it }
        s.folder?.let { Muted(tr(R.string.files_folder, it)) }
        MainButton(tr(if (s.folder == null) R.string.files_choose else R.string.files_save), Modifier.fillMaxWidth(), enabled = !s.busy) { if (s.folder == null) choose.launch(null) else save() }
        if (s.folder != null) SideButton(tr(R.string.files_other), Modifier.fillMaxWidth(), enabled = !s.busy) { choose.launch(null) }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s.saved.isNotEmpty()) { StatusLine(UiR.drawable.ic_tick, tr(R.string.files_saved), App.colors.good); for (name in s.saved) Words(name) }; if (s.failed) WarningLine(tr(R.string.files_failed))
        }
    }
}
