package com.assessforge.proedge.feature.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.ui.aboveAndroidsButtons
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.content.imports.plainText
import id.psychotez.content.model.Block

/** Words to find the question on its page. */
internal fun List<Block>.firstWords(): String = plainText().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()

/** The original page, as wide as the screen. Two fingers enlarge it. */
@Composable
internal fun PagePicture(pictures: ContentPictures, sha256: String, page: Int, words: String?, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val width = with(LocalDensity.current) { maxWidth.roundToPx() }
    var view by remember(sha256, page) { mutableStateOf<ContentPictures.PageView?>(null) }; var gone by remember(sha256, page) { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val down = rememberScrollState(); val side = rememberScrollState()
    LaunchedEffect(sha256, page, width) { view = pictures.page(sha256, page, (width * SHARP).toInt(), words); gone = view == null }
    val shown = view
    LaunchedEffect(shown) { shown?.focus?.let { f -> down.scrollTo((f * width * shown.image.height / shown.image.width - width / 4).toInt().coerceAtLeast(0)) } }
    val fingers = rememberTransformableState { change, pan, _ -> zoom = (zoom * change).coerceIn(1f, 4f); side.dispatchRawDelta(-pan.x); down.dispatchRawDelta(-pan.y) }
    when {
        gone -> Muted(tr(R.string.page_gone), Modifier.padding(16.dp))
        shown == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> Box(Modifier.transformable(fingers).verticalScroll(down).horizontalScroll(side)) {
            Image(shown.image.asImageBitmap(), tr(R.string.page, page).toString(), Modifier.width(this@BoxWithConstraints.maxWidth * zoom).aspectRatio(shown.image.width.toFloat() / shown.image.height), contentScale = ContentScale.FillBounds)
        }
    }
}

/** Drawn a little larger than the screen, so that a first enlargement stays sharp. */
private const val SHARP = 1.6f

@Composable
internal fun PageDialog(pictures: ContentPictures, sha256: String, page: Int, words: String?, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize(), color = App.colors.background) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) { Words(tr(R.string.page, page), Modifier.weight(1f)); IconAction(UiR.drawable.ic_close, tr(UiR.string.close), onClick = onClose) }
            PagePicture(pictures, sha256, page, words, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
fun BookPageScreen(onBack: () -> Unit, model: BookPageViewModel = hiltViewModel()) {
    val page by model.page.collectAsStateWithLifecycle(); val text by model.text.collectAsStateWithLifecycle(); val book by model.book.collectAsStateWithLifecycle()
    var asText by rememberSaveable { mutableStateOf(false) }
    ScreenFrame(titleOf(book.second), onBack, bottom = {
        Surface(color = App.colors.surface) {
            Row(Modifier.fillMaxWidth().aboveAndroidsButtons().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(UiR.drawable.ic_back, tr(R.string.page_before), enabled = page > 1) { model.turn(page - 1) }
                Muted(tr(R.string.page_of, page, book.first), Modifier.weight(1f))
                SideButton(tr(if (asText) R.string.page_picture else R.string.page_text)) { asText = !asText }
                IconAction(UiR.drawable.ic_next, tr(R.string.page_after), enabled = page < book.first) { model.turn(page + 1) }
            }
        }
    }) { modifier ->
        if (!asText) PagePicture(model.pictures, model.sha256, page, null, modifier)
        else Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val read = text
            if (read == null) Muted(tr(R.string.page_no_text)) else {
                if ((read.confidence ?: 1f) < 0.8f) WarningLine(tr(R.string.page_weak))
                SelectionContainer { Words(read.text) }
            }
        }
    }
}
