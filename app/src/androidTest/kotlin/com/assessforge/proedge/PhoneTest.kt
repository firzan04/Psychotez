package com.assessforge.proedge

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.pdf.PdfRenderer
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.PackNotifications
import com.assessforge.proedge.core.audio.SoundEffect
import com.assessforge.proedge.core.audio.SpeechResult
import com.assessforge.proedge.core.audio.VoiceLayer
import com.assessforge.proedge.core.backup.FileWords
import com.assessforge.proedge.core.backup.OutFolder
import com.assessforge.proedge.core.database.AssetPackRow
import com.assessforge.proedge.core.database.AudioHealth
import com.assessforge.proedge.core.database.PackState
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.CameraUse
import com.assessforge.proedge.core.media.RecordEnd
import com.assessforge.proedge.core.nativeai.LlamaEvaluator
import com.assessforge.proedge.core.nativeai.NativeRuntime
import com.assessforge.proedge.core.nativeai.SamplingOptions
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.feature.code.JsResult
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.code.CodeKind
import id.psychotez.content.model.Lang
import id.psychotez.content.model.asAnswer
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.Phase
import id.psychotez.pack.RunMode
import id.psychotez.pack.Source
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What only a real Android can show: the native libraries, WorkManager, notifications and sound. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)
    private val model = InstrumentationRegistry.getInstrumentation().context.assets.open("tiny-random.gguf").use { it.readBytes() }

    private fun run(block: suspend () -> Unit) = runBlocking { withTimeout(120_000) { block() } }

    @Test fun nativeLibrariesLoadAndTheModelRuns() {
        val ai = NativeRuntime.ai
        assertTrue("$ai", ai is NativeRuntime.AiStatus.Ready)
        assertTrue(NativeRuntime.cpu.coreKhz.isNotEmpty())
        val file = File(context.cacheDir, "tiny.gguf").apply { writeBytes(model) }
        LlamaEvaluator.open(file, File(context.applicationInfo.nativeLibraryDir), contextSize = 256).use { llama ->
            var heard = ""
            val json = llama.generate("s", "u", grammar = "root ::= \"{\\\"ok\\\":\" (\"true\" | \"false\") \"}\"", options = SamplingOptions(maxTokens = 30)) { heard += it; true }
            assertTrue(json, json == "{\"ok\":true}" || json == "{\"ok\":false}")
            assertEquals(json, heard)
        }
    }

    /** Every model solution passes its tests in the real engine, and a program without an end does not take the app with it. */
    @Test fun javaScriptRunsAndIsStopped() = run {
        val js = parts.javaScript(); assumeTrue("the WebView of this Android is too old", js.supported)
        for (task in PracticeContent(context).codeTasks.filter { it.kind == CodeKind.JS }) {
            val tests = js.test(task, task.solution!!, onlyVisible = false)
            assertTrue("${task.id} $tests", tests.size == task.tests.size && tests.all { it.ok }); if (task.speedTest != null) assertEquals(task.id, true, js.fast(task, task.solution!!))
            assertTrue("${task.id}: the empty start must not pass", js.test(task, task.starter!!, onlyVisible = false).any { !it.ok })
        }
        assertEquals(JsResult.TooSlow, js.run("while(true){}")); assertEquals(JsResult.Ok("3"), js.run("String(1+2)"))
        assertTrue(js.run("const a=[];while(true)a.push(new Array(1e6).fill(1))") !is JsResult.Ok); assertEquals(JsResult.Ok("4"), js.run("String(2+2)"))
        val failed = js.run("nothing()"); assertTrue("$failed", failed is JsResult.Failed && "nothing" in failed.message)
    }

    /** Reading a file on the main thread holds up the screen. The phone itself notices that, see SlowWork. */
    @Test fun theTabsNeverWaitForAFile() {
        run { parts.settings().started() }; val device = InstrumentationRegistry.getInstrumentation().uiAutomation
        // On a slow computer the home screen of the virtual phone stops answering, and a message about it would lie over this app.
        device.executeShellCommand("settings put global hide_error_dialogs 1").close(); SlowWork.found.clear()
        // findAccessibilityNodeInfosByText finds nothing in a Compose screen, so this walks through the screen itself.
        fun look(node: AccessibilityNodeInfo?, words: String): AccessibilityNodeInfo? = if (node == null || node.text?.toString() == words) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it), words) }
        fun find(words: String) = look(device.rootInActiveWindow, words)
        fun wait(words: String): AccessibilityNodeInfo { val end = SystemClock.elapsedRealtime() + 60_000; while (SystemClock.elapsedRealtime() < end) { find(words)?.let { return it }; SystemClock.sleep(200) }; throw AssertionError("'$words' is not on the screen") }
        fun tap(words: String) { var node: AccessibilityNodeInfo? = wait(words); while (node != null && !node.isClickable) node = node.parent; assertTrue(words, node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) }
        ActivityScenario.launch(MainActivity::class.java).use { wait("Today's plan"); tap("Practise"); wait("Short practice"); tap("Results"); wait("Abilities"); tap("More"); wait("Library"); SystemClock.sleep(1_000) }
        assertEquals(emptyList<String>(), SlowWork.found.map { v -> v.stackTrace.take(25).joinToString("\n", "${v.javaClass.simpleName}\n") })
    }

    /** The page to print is drawn by Android, so only a phone can show whether anything is on it. */
    @Test fun aTestBecomesAPage() = run {
        val pack = Pack("page", title = Both("Tes cetak", "Printed test"), clock = ClockKind.NONE, sections = listOf(1, 2).map { PackSection(Both("Bagian $it", "Part $it"), count = 20, source = listOf(Source(generator = "scan"))) })
        val id = parts.runs().start(pack, RunMode.SIMULATION, 1.0, Lang.EN); val run = parts.runs().open(id)!!; var turn = 0
        while (run.state.value.phase != Phase.FINISHED) { val s = run.state.value; if (s.phase == Phase.PART) { run.begin(); continue }; if (turn++ % 4 == 3) { run.skip(); continue }; run.answer(run.question(s.part, s.at)!!.key!!.asAnswer()!!); run.submit() }
        val files = mutableMapOf<String, ByteArrayOutputStream>()
        val folder = object : OutFolder { override suspend fun names() = files.keys.toList(); override suspend fun create(name: String, type: String): OutputStream = ByteArrayOutputStream().also { files[name] = it } }
        assertEquals(listOf("json", "csv", "pdf"), parts.runFiles().save(id, folder, FileWords(context, Lang.EN, comma = false) { it }, page = true)!!.map { it.substringAfterLast('.') })
        val pdf = File(context.getExternalFilesDir(null), "page.pdf").apply { writeBytes(files.entries.single { it.key.endsWith(".pdf") }.value.toByteArray()) }
        PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { book ->
            assertEquals(2, book.pageCount)
            for (i in 0..1) book.openPage(i).use { page -> val b = createBitmap(page.width, page.height); page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); var dark = 0; for (y in 0 until b.height) for (x in 0 until b.width) if (b[x, y].let { Color.alpha(it) > 200 && Color.luminance(it) < 0.3f }) dark++; assertTrue("page $i has $dark dark dots", dark > 1_000) }
        }
    }

    @Test fun databaseUsesTheBundledSqlite() = run {
        assertTrue(File(context.noBackupFilesDir, "device.db").exists() || parts.packDao().all().isEmpty())
        parts.packDao().all()
        assertTrue("outside the backup", File(context.noBackupFilesDir, "device.db").exists())
    }

    /** The defect of the old app: no file size, a cut connection, and then stuck at 99% without a notification. */
    @Test fun downloadWithoutSizePassesTheEndAndTellsTheUser() {
        val requests = mutableListOf<String?>()
        withServer({ request ->
            val range = request.headers["Range"]
            synchronized(requests) { requests += range }
            val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            val rest = Buffer().write(model, offset, model.size - offset)
            val response = MockResponse.Builder().setHeader("ETag", "\"1\"")
            if (offset > 0) {
                response.code(206).setHeader("Content-Range", "bytes $offset-${model.size - 1}/${model.size}").chunkedBody(rest, 4096)
            } else {
                // The first answer breaks off after 100 kB.
                response.body(Buffer().write(model, 0, 100_000)).setHeader("Content-Length", model.size).onResponseEnd(SocketEffect.ShutdownConnection)
            }
            response.build()
        }) { url ->
            val id = addPack("resume", url, sha256(model))
            parts.packs().download(id)
            val row = waitUntil(id) { it.state == PackState.COMPLETED }
            assertEquals(100, row.percent)
            assertEquals(listOf(null, "bytes=100000-"), requests.toList())
            assertEquals(model.size.toLong(), File(row.localDirPath!!, "resume.gguf").length())
            assertEquals("the app still has to announce it", false, row.completionSeen)

            val manager = context.getSystemService(NotificationManager::class.java)
            // Android puts a summary of its own over several notifications of one app. It borrows the channel of one of them.
            fun channels() = manager.activeNotifications.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.map { "${it.notification.channelId} flags ${it.notification.flags}" }
            withTimeoutOrNull(10_000) { while (channels().none { PackNotifications.CHANNEL_DONE in it }) delay(100) } ?: fail("not announced: ${channels()}")
            withTimeoutOrNull(10_000) { while (channels().any { PackNotifications.CHANNEL_PROGRESS in it }) delay(100) } ?: fail("left over: ${channels()}")
            assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(PackNotifications.CHANNEL_DONE).importance)

            parts.packs().delete(id)
            assertTrue(!File(row.localDirPath!!).exists())
        }
    }

    @Test fun wrongFileIsRefusedAndRetryCleanWorks() {
        var damaged = true
        withServer({ MockResponse.Builder().body(Buffer().write(if (damaged) model.copyOf().also { it[500] = 1; it[501] = 2 } else model)).build() }) { url ->
            val id = addPack("damaged", url, sha256(model))
            parts.packs().download(id)
            waitUntil(id) { it.state == PackState.FAILED_CHECKSUM }
            damaged = false
            parts.packs().download(id, clean = true)
            waitUntil(id) { it.state == PackState.COMPLETED }
            parts.packs().delete(id)
        }
    }

    @Test fun cancelStopsAndCleansUp() {
        withServer({ MockResponse.Builder().body(Buffer().write(model)).throttleBody(1_000, 1, java.util.concurrent.TimeUnit.SECONDS).build() }) { url ->
            val id = addPack("cancel", url, sha256(model))
            parts.packs().download(id)
            val row = waitUntil(id) { it.bytesDownloaded > 0 }
            parts.packs().cancel(id)
            waitUntil(id) { it.state == PackState.CANCELLED }
            assertEquals(emptyList<String>(), parts.storage().dir(row.storageTier)!!.list()!!.filter { it.startsWith(id) })
            parts.packs().delete(id)
        }
    }

    /** A missing voice, then a broken one: something is heard both times, and the check names the missing file. */
    @Test fun brokenVoiceFallsBackAndIsNamed() = onScreen {
        val missing = parts.audio().speak("Halo", "id-ID")
        assertTrue("$missing", missing is SpeechResult.Spoken && missing.choice.layer != VoiceLayer.NEURAL)

        val pack = parts.packs().catalog["tts-id-news"]!!
        val dir = File(context.cacheDir, "broken-voice").apply { mkdirs() }
        File(dir, "voice.onnx").writeText("this is not a model")
        val row = AssetPackRow(pack.id, pack.name, "TTS", pack.version, pack.url, pack.sha256, pack.bytes, state = PackState.COMPLETED, localDirPath = dir.path)
        try {
            parts.packDao().save(row)
            parts.packs().readyPacks.first { ready -> ready.any { it.pack.id == pack.id } }
            val spoken = parts.audio().speak("Halo", "id-ID") as SpeechResult.Spoken
            assertTrue(spoken.choice.layer != VoiceLayer.NEURAL)
            assertEquals(listOf("tts-id-news: missing model file: tokens.txt"), spoken.problems.filter { "tts-id-news" in it })

            File(dir, "tokens.txt").writeText("a 1")
            File(dir, "espeak-ng-data").mkdirs()
            for (name in listOf("phontab", "phonindex", "phondata", "intonations")) File(dir, "espeak-ng-data/$name").writeText("x")
            parts.audioHealth().check(deep = true)
            val health = parts.audioHealth().rows.first().first { it.packId == pack.id }
            assertEquals(health.toString(), AudioHealth.CORRUPT, health.status)
            assertNotNull(health.lastErrorMsg)
        } finally {
            parts.packs().delete(pack.id)
        }
    }

    @Test fun effectsAndSoundFilesPlay() = onScreen {
        SoundEffect.entries.forEach { parts.audio().play(it); delay(30) }
        parts.audioHealth().check(deep = true)
        val rows = parts.audioHealth().rows.first()
        assertEquals(SoundEffect.entries.size, rows.count { it.voiceOrSfxId.startsWith("sfx:") && it.status == AudioHealth.OK })
        val clip = rows.first { it.voiceOrSfxId == "clip:media3" }
        assertEquals(clip.toString(), AudioHealth.OK, clip.status)
    }

    /** The old app once filmed without a picture, and once without sound. This looks into the finished file, and then whether the microphone is free again. */
    @Test fun aFilmHoldsPictureAndSound() {
        for (name in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, name)
        val camera = parts.camera(); val film = File(context.cacheDir, "film.mp4").apply { delete() }
        onScreen { owner ->
            coroutineScope {
                val open = launch { camera.open(owner, CameraUse.RECORD, lessDetail = true) }
                val picture = camera.picture.first { it.surface != null || it.state == CameraState.NO_CAMERA || it.state == CameraState.BROKEN }
                val request = checkNotNull(picture.surface) { "no picture: $picture" }
                // Somebody has to take the pictures, as the preview on the screen does.
                val reader = ImageReader.newInstance(request.resolution.width, request.resolution.height, ImageFormat.PRIVATE, 2).apply { setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper())) }
                request.provideSurface(reader.surface, Runnable::run) { reader.close() }
                val ready = camera.picture.first { it.state != CameraState.OPENING }; assertEquals("$ready", CameraState.READY, ready.state)
                var told = 0L; val end = camera.record(film, longestMs = 4_000) { told = it }
                assertEquals("$end", RecordEnd.DONE, end.end); assertFalse("$end", end.silent); assertTrue("$told", told > 1_000)
                open.cancelAndJoin(); assertEquals(CameraState.CLOSED, camera.picture.value.state)
            }
            val look = parts.takeCheck().look(film); assertTrue("$look", look.picture && look.durationMs in 2_500..6_000)
            // The pretended camera of an emulator has a clock of its own, which can run ahead of the microphone. The recorder then drops the sound, and the check says so.
            val pretended = Build.HARDWARE in setOf("ranchu", "goldfish"); Log.i("PhoneTest", "film: $look"); assertTrue("$look", look.sound || pretended)
            if (look.sound) { var windows = 0; val ms = withContext(Dispatchers.Default) { parts.soundTrack().read(film) { windows++ } }; assertTrue("$ms ms, $windows windows", ms in 1_000..6_000 && windows > 20) }
            assertEquals(20, withContext(Dispatchers.Default) { parts.microphone().listen(loudspeaker = false).take(20).count() })
        }
    }

    /** Since Android 15, only an app that the user can see gets the sound. */
    private fun onScreen(block: suspend (MainActivity) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { screen -> lateinit var activity: MainActivity; screen.onActivity { activity = it }; run { block(activity) } }
    }

    private suspend fun addPack(name: String, url: String, sha256: String): String {
        parts.packs().setWifiOnly(false)
        val id = AssetPackRepository.CUSTOM + name
        parts.packs().delete(id)
        parts.packDao().save(AssetPackRow(id, name, "LLM", "1", "$url$name.gguf", sha256, expectedBytes = model.size.toLong()))
        return id
    }

    private suspend fun waitUntil(id: String, test: (AssetPackRow) -> Boolean): AssetPackRow {
        var last: AssetPackRow? = null
        try {
            return withTimeout(60_000) { parts.packDao().observeAll().first { rows -> rows.find { it.packId == id }.also { last = it }?.let(test) == true }.first { it.packId == id } }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("still $last", error)
        }
    }

    private fun withServer(answer: (RecordedRequest) -> MockResponse, block: suspend (String) -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(request) }
            server.start()
            run { block(server.url("/").toString()) }
        }
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
