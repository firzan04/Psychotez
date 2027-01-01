package com.assessforge.proedge.feature.interview

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import id.psychotez.interview.Said
import id.psychotez.interview.readSrt
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One subtitle file. Null lines: it could not be read. */
private class Subtitles(val name: String, val lines: List<Said>?)

/** A video of the user's own, with up to two subtitle files at once. The app keeps nothing of it. */
@Composable
fun VideoScreen(go: InterviewNavigation) {
    val context = LocalContext.current; var video by rememberSaveable { mutableStateOf<String?>(null) }; var subs by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> context.hold(uri); video = uri.toString(); subs = emptyList() } }
    val pickSubs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> context.hold(uri); subs = (subs + uri.toString()).distinct().take(2) } }
    val clip = rememberClip(remember(video) { video?.toUri() }); val texts by produceState(emptyList<Subtitles>(), subs) { value = subs.map { context.subtitles(it.toUri()) } }
    ScreenFrame(tr(R.string.iv_video_title), go::back) { modifier -> CardList(modifier) {
        if (clip == null) item(key = "about") { InfoCard { Words(tr(R.string.iv_video_about)); MainButton(tr(R.string.iv_video_open), Modifier.fillMaxWidth()) { pickVideo.launch(arrayOf("video/*", "audio/*")) } } }
        else {
            item(key = "player") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Muted(context.nameOf(video!!.toUri())); ClipPicture(clip); if (clip.problem == null) ClipControls(clip) } }
            if (texts.any { it.lines != null }) item(key = "now") { InfoCard { for (t in texts) if (t.lines != null) Words(t.lines.lastOrNull { clip.at >= it.start && clip.at < it.end }?.text ?: "…", weight = FontWeight.SemiBold) } }
            for ((n, t) in texts.withIndex()) item(key = "file:$n") { Row(verticalAlignment = Alignment.CenterVertically) { if (t.lines == null) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_srt_bad, t.name), App.colors.warn, Modifier.weight(1f)) else Muted(t.name, Modifier.weight(1f)); IconAction(UiR.drawable.ic_close, tr(R.string.iv_srt_remove, t.name)) { subs = subs.filterIndexed { i, _ -> i != n } } } }
            if (subs.size < 2) item(key = "add") { SideButton(tr(R.string.iv_srt_add), Modifier.fillMaxWidth()) { pickSubs.launch(arrayOf("*/*")) } }
            item(key = "other") { SideButton(tr(R.string.iv_video_other), Modifier.fillMaxWidth()) { pickVideo.launch(arrayOf("video/*", "audio/*")) } }
            texts.firstOrNull { it.lines != null }?.lines?.let { lines -> item(key = "title") { CardTitle(tr(R.string.iv_srt_all)) }; for ((i, l) in lines.withIndex()) item(key = i) { val now = clip.at >= l.start && clip.at < l.end
                Words(l.text, Modifier.fillMaxWidth().clickable(role = Role.Button) { clip.seek(l.start) }.defaultMinSize(minHeight = 40.dp).padding(vertical = 4.dp).semantics { selected = now }, color = if (now) App.colors.accent else App.colors.ink, weight = if (now) FontWeight.SemiBold else null) } }
        }
    } }
}

/** So that the file can still be read after the app was closed. Some apps do not offer that, and then it works until then. */
private fun Context.hold(uri: Uri) { try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { } }
private fun Context.nameOf(uri: Uri): String = runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment.orEmpty()
private suspend fun Context.subtitles(uri: Uri): Subtitles = withContext(Dispatchers.IO) {
    val name = nameOf(uri)
    try { val bytes = contentResolver.openInputStream(uri)?.use { input -> ByteArrayOutputStream().also { out -> val part = ByteArray(65_536); while (out.size() < MOST_BYTES) { val n = input.read(part); if (n < 0) break; out.write(part, 0, n) } }.toByteArray() } ?: ByteArray(0); Subtitles(name, readSrt(decode(bytes)).takeIf { it.isNotEmpty() }) } catch (_: IOException) { Subtitles(name, null) } catch (_: SecurityException) { Subtitles(name, null) }
}
/** Old subtitle files are often not in UTF-8. */
private fun decode(bytes: ByteArray): String = try { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString() } catch (_: CharacterCodingException) { String(bytes, charset("windows-1252")) }
private const val MOST_BYTES = 5_000_000
