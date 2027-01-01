package com.assessforge.proedge.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.withContext

/** @property file a whole licence text that came with the app, or null. @property link the home of the project */
internal class Part(val name: String, val licence: String, val link: String, val file: String? = null)
private const val APACHE = "Apache-2.0"; private const val GPL = "GPL-3.0"; private const val OFL = "OFL-1.1"
private val PARTS = listOf(
    Part("espeak-ng", "GPL-3.0-or-later", "https://github.com/espeak-ng/espeak-ng", GPL), Part("llama.cpp", "MIT", "https://github.com/ggml-org/llama.cpp"), Part("sherpa-onnx", APACHE, "https://github.com/k2-fsa/sherpa-onnx", APACHE),
    Part("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime"), Part("PDFium", "BSD-3-Clause, Apache-2.0", "https://pdfium.googlesource.com/pdfium/", APACHE),
    Part("Tesseract, Tesseract4Android", APACHE, "https://github.com/adaptech-cz/Tesseract4Android", APACHE), Part("Leptonica", "BSD-2-Clause", "https://github.com/DanBloomberg/leptonica"), Part("libjpeg", "IJG", "https://ijg.org"), Part("libpng", "libpng", "http://www.libpng.org"),
    Part("Kotlin, kotlinx.coroutines, kotlinx.serialization", APACHE, "https://github.com/JetBrains/kotlin", APACHE), Part("AndroidX: Compose, Room, WorkManager, CameraX, Media3, Glance, Navigation, DataStore", APACHE, "https://developer.android.com/jetpack/androidx", APACHE),
    Part("Dagger Hilt", APACHE, "https://github.com/google/dagger", APACHE), Part("OkHttp, Okio", APACHE, "https://github.com/square/okhttp", APACHE), Part("Apache Commons Compress", APACHE, "https://commons.apache.org/proper/commons-compress/", APACHE),
    Part("Atkinson Hyperlegible Next", OFL, "https://github.com/googlefonts/atkinson-hyperlegible-next", OFL),
)
private const val SOURCE = "https://github.com/firzan04/psychotez"

/** @param commit the exact version of the source, or empty when nobody knows it */
@Composable
fun AboutScreen(go: SettingsNavigation, version: String, commit: String) {
    val links = LocalUriHandler.current; fun open(link: String) { runCatching { links.openUri(link) } }
    ScreenFrame(tr(R.string.about_title), go::back) { modifier ->
        CardList(modifier) {
            item(key = "app") { InfoCard {
                CardTitle("AssessForge Pro Edge"); Words(tr(R.string.about_version, version)); if (commit.isNotEmpty()) Muted(tr(R.string.about_commit, commit.take(12)))
                MainButton(tr(R.string.about_source), Modifier.fillMaxWidth()) { open(if (commit.isEmpty()) SOURCE else "$SOURCE/tree/$commit") }
            } }
            item(key = "licence") { InfoCard { CardTitle(tr(R.string.about_licence)); Words(tr(R.string.about_licence_text)); SideButton(tr(R.string.about_read, GPL), Modifier.fillMaxWidth()) { go.licence(GPL) } } }
            item(key = "own") { InfoCard { CardTitle(tr(R.string.about_content)); Words(tr(R.string.about_content_text)) } }
            item(key = "parts") { SectionTitle(tr(R.string.about_parts)) }
            for (p in PARTS) item(key = p.name) { InfoCard {
                Words(p.name, weight = FontWeight.SemiBold); Muted(p.licence)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.about_open)) { open(p.link) }; p.file?.let { f -> SideButton(tr(R.string.about_read, f)) { go.licence(f) } } }
            } }
            item(key = "models") { Muted(tr(R.string.about_models)) }
        }
    }
}

/** Lines that were broken for a wide page flow again. Headings and lists stay as they are. */
private fun flowing(paragraph: String): String { val lines = paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() }; return lines.joinToString(if (lines.dropLast(1).all { it.length > NARROW }) " " else "\n") }
private const val NARROW = 50

/** The whole text of a licence, as its makers wrote it. */
@Composable
fun LicenceScreen(file: String, onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val parts by produceState<List<String>?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { assets.open("licences/$file.txt").use { it.readBytes().decodeToString() }.split("\n\n").map(::flowing) }.getOrDefault(emptyList()) } }
    ScreenFrame(file, onBack) { modifier -> SelectionContainer(modifier) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(parts.orEmpty()) { Muted(it) } } } }
}
