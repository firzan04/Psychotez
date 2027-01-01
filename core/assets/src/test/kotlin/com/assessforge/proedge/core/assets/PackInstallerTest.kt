package com.assessforge.proedge.core.assets

import com.assessforge.proedge.core.database.PackState
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Serves one file the way real servers do, including their bad habits. */
private class FileServer(var content: ByteArray) : Dispatcher() {
    var sendsLength = true
    var knowsRanges = true
    var etag: String? = "\"v1\""
    /** One entry per request: cut the connection after this many bytes. Null lets the request through. */
    val cuts = ArrayDeque<Int?>()
    val statusCodes = ArrayDeque<Int>()
    val ranges = CopyOnWriteArrayList<String?>()
    var throttle = false

    override fun dispatch(request: RecordedRequest): MockResponse {
        val range = request.headers["Range"]
        ranges += range
        statusCodes.removeFirstOrNull()?.let { return MockResponse(code = it) }
        val ifRange = request.headers["If-Range"]
        val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
            ?.takeIf { knowsRanges && (ifRange == null || ifRange == etag) } ?: 0
        val response = MockResponse.Builder()
        etag?.let { response.setHeader("ETag", it) }
        if (offset >= content.size) return response.code(416).setHeader("Content-Range", "bytes */${content.size}").build()
        val rest = content.copyOfRange(offset, content.size)
        if (offset > 0) response.code(206).setHeader("Content-Range", "bytes $offset-${content.size - 1}/${content.size}")
        val cut = cuts.removeFirstOrNull()
        when {
            cut != null -> {
                // Promise everything, send a part, hang up.
                response.body(Buffer().write(rest, 0, minOf(cut, rest.size))).setHeader("Content-Length", rest.size)
                response.onResponseEnd(SocketEffect.ShutdownConnection)
            }
            sendsLength -> response.body(Buffer().write(rest))
            else -> response.chunkedBody(Buffer().write(rest), 8_192)
        }
        if (throttle) response.throttleBody(16_384, 1, TimeUnit.SECONDS)
        return response.build()
    }
}

class PackInstallerTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val gguf = "GGUF".encodeToByteArray() + byteArrayOf(3, 0, 0, 0) + Random(1).nextBytes(500_000)
    private val files = FileServer(gguf)
    private val root get() = File(folder.root, "packs")
    private val steps = CopyOnWriteArrayList<PackProgress>()

    @Before fun start() { server.dispatcher = files; server.start() }
    @After fun stop() = server.close()

    private fun installer(free: Long = Long.MAX_VALUE / 4) = PackInstaller(
        OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build(), PackManifestVerifier(),
        freeBytes = { free }, now = { 42 }, backoffMillis = List(5) { 1L },
    )

    private fun pack(content: ByteArray = files.content, format: PackFormat = PackFormat.SINGLE_FILE, bytes: Long = content.size.toLong(), needs: List<String> = emptyList(), skip: List<String> = emptyList()) =
        AssetPack(
            id = "test-pack", name = "Test", category = PackCategory.LLM, version = "1", url = server.url("/model.gguf").toString(),
            sha256 = File(folder.newFolder(), "hash").apply { writeBytes(content) }.sha256(), bytes = bytes, format = format, license = "MIT", needs = needs, skip = skip,
        )

    private fun install(pack: AssetPack, installer: PackInstaller = installer(), clean: Boolean = false) = runBlocking {
        withTimeout(20_000) { installer.install(pack, root, clean) { steps += it } }
    }

    private fun assertReady(result: InstallResult) {
        assertTrue("$result", result is InstallResult.Ready)
        assertEquals(100, steps.last().percent)
        assertEquals(PackState.COMPLETED, steps.last().state)
        assertEquals("only the pack itself is left", listOf("test-pack"), root.list()!!.toList())
    }

    private fun assertFailed(state: PackState, result: InstallResult): InstallResult.Failed {
        assertEquals(state, (result as? InstallResult.Failed)?.state)
        return result as InstallResult.Failed
    }

    private fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, data) -> zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() } }
    }.toByteArray()

    private fun tarBz2(vararg entries: Pair<String, ByteArray?>) = ByteArrayOutputStream().also { out ->
        TarArchiveOutputStream(BZip2CompressorOutputStream(out, 1)).use { tar ->
            for ((name, data) in entries) {
                val entry = if (data == null) TarArchiveEntry(name, TarArchiveEntry.LF_SYMLINK).apply { linkName = "/etc/passwd" }
                else TarArchiveEntry(name).apply { size = data.size.toLong() }
                tar.putArchiveEntry(entry)
                data?.let(tar::write)
                tar.closeArchiveEntry()
            }
        }
    }.toByteArray()

    private val onnx = byteArrayOf(8, 8, 0x12, 6) + Random(2).nextBytes(100_000)

    @Test fun `installs a model and passes through every step in order`() {
        val result = install(pack())
        assertReady(result)
        val dir = (result as InstallResult.Ready).dir
        assertEquals(File(root, "test-pack/1"), dir)
        assertArrayEquals(gguf, File(dir, "model.gguf").readBytes())
        assertEquals(steps.map { it.percent }, steps.map { it.percent }.sorted())
        assertEquals(
            listOf(PackState.CONNECTING, PackState.DOWNLOADING_BYTES, PackState.VERIFYING_SHA256, PackState.EXTRACTING_ARCHIVE, PackState.VALIDATING_MANIFEST_AND_MODELS, PackState.COMMITTING_ATOMIC_RENAME, PackState.COMPLETED),
            steps.map { it.state }.distinct(),
        )
    }

    @Test fun `a server without a size still ends at 100 percent`() {
        files.sendsLength = false
        assertReady(install(pack()))
        // Nobody knows the size: no percent is made up, and nothing is divided by zero.
        steps.clear()
        val unknown = pack(bytes = 0)
        assertReady(install(unknown, clean = true))
        val downloading = steps.filter { it.state == PackState.DOWNLOADING_BYTES }
        assertTrue(downloading.all { it.totalBytes == null && it.percent == 0 })
    }

    @Test fun `a cut connection continues where it stopped`() {
        files.cuts += listOf(200_000, 100_000, null)
        assertReady(install(pack()))
        assertEquals(listOf(null, "bytes=200000-", "bytes=300000-"), files.ranges.toList())
    }

    @Test fun `a server that ignores ranges starts again from zero`() {
        files.knowsRanges = false
        files.cuts += listOf(200_000, null)
        assertReady(install(pack()))
    }

    @Test fun `a file that changed on the server is not glued together`() {
        val pack = pack()
        root.mkdirs()
        File(root, "test-pack.part").writeBytes(ByteArray(1000)) // from before the change, with the old ETag
        File(root, "test-pack.part.json").writeText("""{"url":"${pack.url}","sha256":"${pack.sha256}","validator":"\"old\""}""")
        assertReady(install(pack))
        assertEquals(listOf("bytes=1000-"), files.ranges.toList())
    }

    @Test fun `a part without its note is not trusted`() {
        root.mkdirs()
        File(root, "test-pack.part").writeBytes(ByteArray(1000))
        assertReady(install(pack()))
        assertEquals(listOf(null), files.ranges.toList())
    }

    @Test fun `gives up after five attempts without progress and keeps the part`() {
        files.cuts += 300_000
        val pack = pack()
        runBlocking {
            // First request delivers 300 kB, then the server is down.
            val installer = installer()
            val result = withTimeout(20_000) {
                installer.install(pack, root) { step ->
                    steps += step
                    if (step.receivedBytes == 300_000L && files.statusCodes.isEmpty()) repeat(20) { files.statusCodes += 503 }
                }
            }
            assertFailed(PackState.FAILED_NETWORK, result)
        }
        assertEquals("one good request and five retries", 6, files.ranges.size)
        assertEquals(300_000, File(root, "test-pack.part").length())
        files.statusCodes.clear()
        steps.clear()
        assertReady(install(pack))
        assertEquals("bytes=300000-", files.ranges.last())
    }

    @Test fun `a complete part needs no network at all`() {
        val pack = pack()
        root.mkdirs()
        File(root, "test-pack.part").writeBytes(gguf)
        File(root, "test-pack.part.json").writeText("""{"url":"${pack.url}","sha256":"${pack.sha256}"}""")
        assertReady(install(pack))
        assertEquals(0, files.ranges.size)
    }

    @Test fun `answer 416 on a complete part counts as finished`() {
        val pack = pack(bytes = 0) // size unknown, so the server has to be asked
        root.mkdirs()
        File(root, "test-pack.part").writeBytes(gguf)
        File(root, "test-pack.part.json").writeText("""{"url":"${pack.url}","sha256":"${pack.sha256}"}""")
        assertReady(install(pack))
        assertEquals(listOf("bytes=${gguf.size}-"), files.ranges.toList())
    }

    @Test fun `an app killed at any step finishes at the next start`() {
        val states = listOf(PackState.DOWNLOADING_BYTES, PackState.VERIFYING_SHA256, PackState.EXTRACTING_ARCHIVE, PackState.VALIDATING_MANIFEST_AND_MODELS)
        val archive = zip("voice/model.onnx" to onnx, "voice/tokens.txt" to "a 1".encodeToByteArray())
        for (archiveCase in listOf(false, true)) for (state in states) {
            files.content = if (archiveCase) archive else gguf
            files.ranges.clear()
            root.deleteRecursively()
            steps.clear()
            val pack = pack(format = if (archiveCase) PackFormat.ZIP else PackFormat.SINGLE_FILE)
            runBlocking {
                lateinit var job: Job
                job = launch(Dispatchers.Default) {
                    installer().install(pack, root) { if (it.state == state && (state != PackState.DOWNLOADING_BYTES || it.receivedBytes > 0)) job.cancel() }
                }
                withTimeout(20_000) { job.join() }
            }
            val downloaded = files.ranges.size
            assertReady(install(pack))
            if (state != PackState.DOWNLOADING_BYTES) assertEquals("no second download after $state", downloaded, files.ranges.size)
        }
    }

    @Test fun `killed between the last check and the rename`() {
        val pack = pack()
        val staging = File(root, "test-pack_tmp").apply { mkdirs() }
        File(staging, "model.gguf").writeBytes(gguf)
        InstalledPack("test-pack", "1", pack.sha256, 1, listOf(InstalledFile("model.gguf", gguf.size.toLong(), pack.sha256))).write(staging)
        val found = runBlocking { installer().inspect(pack, root) }
        assertTrue("$found", found is PackOnDisk.Ready)
        assertEquals(listOf("test-pack"), root.list()!!.toList())
        assertEquals(0, files.ranges.size)
    }

    @Test fun `killed after the file left its part`() {
        val pack = pack()
        File(root, "test-pack_tmp").apply { mkdirs() }.resolve("model.gguf").writeBytes(gguf)
        File(root, "test-pack.part.json").writeText("""{"url":"${pack.url}","sha256":"${pack.sha256}"}""")
        assertReady(install(pack))
        assertEquals(0, files.ranges.size)
    }

    @Test fun `cancelling does not wait for a silent server`() = runBlocking {
        files.throttle = true
        val started = System.nanoTime()
        val job = launch(Dispatchers.Default) { installer().install(pack(), root) { steps += it } }
        while (steps.none { it.receivedBytes > 0 }) delay(5)
        withTimeout(2_000) { job.cancelAndJoin() }
        assertTrue(System.nanoTime() - started < 5_000_000_000)
        assertTrue("the part stays for later", File(root, "test-pack.part").length() > 0)
    }

    @Test fun `a wrong hash is refused, and the next try works`() {
        val good = pack()
        files.content = gguf.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        val failed = assertFailed(PackState.FAILED_CHECKSUM, install(good))
        assertTrue(failed.detail.contains(good.sha256))
        assertEquals("nothing damaged stays", emptyList<String>(), root.list()!!.toList())
        files.content = gguf
        steps.clear()
        assertReady(install(good, clean = true))
    }

    @Test fun `upper case hash is fine`() = assertReady(install(pack().let { it.copy(sha256 = it.sha256.uppercase()) }))

    @Test fun `another file on the server is refused before the download`() {
        val expected = pack()
        files.content = gguf + 1
        assertFailed(PackState.FAILED_CHECKSUM, install(expected))
        assertTrue(steps.none { it.state == PackState.DOWNLOADING_BYTES })
    }

    @Test fun `too little storage stops before the first request`() {
        val failed = assertFailed(PackState.FAILED_DISK_SPACE, install(pack(format = PackFormat.ZIP), installer(free = 1_000_000)))
        assertEquals((gguf.size * 2.3).toLong() - 1_000_000, failed.missingBytes)
        val exact = assertFailed(PackState.FAILED_DISK_SPACE, install(pack(format = PackFormat.ZIP).copy(unpackedBytes = 900_000), installer(free = 1_000_000)))
        assertEquals(gguf.size + 900_000 + 50_000_000 - 1_000_000L, exact.missingBytes)
        assertEquals(0, files.ranges.size)
    }

    @Test fun `a missing page is not tried again`() {
        files.statusCodes += 404
        val failed = assertFailed(PackState.FAILED_NETWORK, install(pack()))
        assertEquals("HTTP 404", failed.detail)
        assertEquals(1, files.ranges.size)
    }

    @Test fun `unpacks a voice and leaves out sample files`() {
        files.content = tarBz2(
            "voice/id.onnx" to onnx, "voice/tokens.txt" to "a 1".encodeToByteArray(),
            "voice/espeak-ng-data/phontab" to ByteArray(10), "voice/test_wavs/a.wav" to ByteArray(9999),
        )
        val pack = pack(format = PackFormat.TAR_BZ2, needs = listOf("*.onnx", "tokens.txt", "**/espeak-ng-data/phontab"), skip = listOf("**/test_wavs/**"))
        val result = install(pack)
        assertReady(result)
        val installed = (result as InstallResult.Ready).installed
        assertEquals(listOf("voice/espeak-ng-data/phontab", "voice/id.onnx", "voice/tokens.txt"), installed.files.map { it.path }.sorted())
        assertArrayEquals(onnx, File(result.dir, "voice/id.onnx").readBytes())
    }

    @Test fun `an archive without the needed files is refused`() {
        files.content = zip("voice/id.onnx" to onnx)
        val failed = assertFailed(PackState.FAILED_CORRUPT_ARCHIVE, install(pack(format = PackFormat.ZIP, needs = listOf("tokens.txt"))))
        assertEquals("no file matches tokens.txt", failed.detail)
        assertEquals(emptyList<String>(), root.list()!!.toList())
    }

    @Test fun `files json is checked`() {
        val list = """{"files":[{"path":"id.onnx"},{"path":"gone.txt"}]}""".encodeToByteArray()
        files.content = zip("voice/id.onnx" to onnx, "voice/files.json" to list)
        assertEquals("gone.txt is missing", assertFailed(PackState.FAILED_CORRUPT_ARCHIVE, install(pack(format = PackFormat.ZIP))).detail)
        files.content = zip("id.onnx" to onnx, "empty.txt" to ByteArray(0), "files.json" to """{"files":[{"path":"empty.txt"}]}""".encodeToByteArray())
        assertEquals("empty.txt is empty", assertFailed(PackState.FAILED_CORRUPT_ARCHIVE, install(pack(format = PackFormat.ZIP))).detail)
    }

    @Test fun `hostile archives are refused and write nothing outside`() {
        val evil = listOf(
            PackFormat.ZIP to zip("../../evil.txt" to ByteArray(5)),
            PackFormat.ZIP to zip("a/../../evil.txt" to ByteArray(5)),
            PackFormat.ZIP to zip("/evil.txt" to ByteArray(5)),
            PackFormat.ZIP to zip("..\\evil.txt" to ByteArray(5)),
            PackFormat.ZIP to zip(".installed.json" to ByteArray(5)),
            PackFormat.TAR_BZ2 to tarBz2("../evil.txt" to ByteArray(5)),
            PackFormat.TAR_BZ2 to tarBz2("ok.txt" to ByteArray(5), "evil.txt" to null),
            PackFormat.TAR_BZ2 to tarBz2("twice.txt" to ByteArray(5), "twice.txt" to ByteArray(5)),
            PackFormat.ZIP to "this is not a zip".encodeToByteArray(),
            PackFormat.TAR_BZ2 to "this is not a tar".encodeToByteArray(),
            PackFormat.TAR_BZ2 to tarBz2("cut.bin" to Random(3).nextBytes(300_000)).copyOf(100_000),
            PackFormat.ZIP to ByteArrayOutputStream().also { ZipOutputStream(it).close() }.toByteArray(),
        )
        for ((format, content) in evil) {
            files.content = content
            val failed = assertFailed(PackState.FAILED_CORRUPT_ARCHIVE, install(pack(format = format)))
            assertEquals("${failed.detail}: nothing is left", emptyList<String>(), root.list()!!.toList())
            assertTrue(folder.root.walk().none { it.name == "evil.txt" })
        }
    }

    @Test fun `an archive bomb is stopped`() {
        val archive = File(folder.root, "bomb.zip").apply { writeBytes(zip("zeros" to ByteArray(5_000_000))) }
        val error = runCatching { SafeZipExtractor().extract(archive, PackFormat.ZIP, File(folder.root, "out"), maxBytes = 1_000_000) }.exceptionOrNull()
        assertTrue("$error", error is CorruptArchiveException)
        val many = File(folder.root, "many.zip").apply { writeBytes(zip(*Array(50) { "f$it" to ByteArray(1) })) }
        assertTrue(runCatching { SafeZipExtractor(maxEntries = 20).extract(many, PackFormat.ZIP, File(folder.root, "out2"), 1_000) }.exceptionOrNull() is CorruptArchiveException)
    }

    @Test fun `a model with the wrong header is refused`() {
        files.content = ByteArray(5_000) { 'x'.code.toByte() }
        assertEquals("model.gguf: not a GGUF model", assertFailed(PackState.FAILED_CORRUPT_ARCHIVE, install(pack())).detail)
    }

    @Test fun `finds damage and repairs it`() {
        val pack = pack()
        val dir = (install(pack) as InstallResult.Ready).dir
        val model = File(dir, "model.gguf")
        val installer = installer()
        model.writeBytes(gguf.copyOf().also { it[9] = 0; it[10] = 0; it[11] = 0 }) // same size
        assertTrue(runBlocking { installer.inspect(pack, root) } is PackOnDisk.Ready)
        assertEquals(listOf("model.gguf"), (runBlocking { installer.inspect(pack, root, deep = true) } as PackOnDisk.Damaged).files)
        model.delete()
        assertEquals(listOf("model.gguf"), (runBlocking { installer.inspect(pack, root) } as PackOnDisk.Damaged).files)
        assertReady(install(pack, installer))
        assertArrayEquals(gguf, model.readBytes())
    }

    @Test fun `a new version replaces the old one`() {
        assertReady(install(pack()))
        assertReady(install(pack().copy(version = "2")))
        assertEquals(listOf("2"), File(root, "test-pack").list()!!.toList())
    }

    @Test fun `an imported file goes through the same checks without network`() = runBlocking {
        val pack = pack()
        val file = File(root.apply { mkdirs() }, "import.part").apply { writeBytes(gguf) }
        val installer = installer()
        installer.adoptFile(pack, root, file)
        assertFalse(file.exists())
        assertReady(installer.install(pack, root) { steps += it })
        assertEquals(0, files.ranges.size)
    }

    /** The app's own client speaks https only. Files on the phone itself are the one exception. */
    @Test fun `plain http stays inside the phone`() {
        val safe = PackInstaller(OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).build(), PackManifestVerifier(), freeBytes = { Long.MAX_VALUE / 4 }, now = { 42 }, backoffMillis = List(2) { 1L })
        val inside = install(pack(), safe); assertTrue("$inside", inside !is InstallResult.Failed)
        val outside = assertFailed(PackState.FAILED_NETWORK, install(pack().copy(id = "outside", url = "http://192.0.2.1/model.gguf"), safe))
        assertTrue("$outside", outside.detail.contains("CLEARTEXT"))
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse.Builder().code(302).setHeader("Location", "http://192.0.2.1/model.gguf").build() }
        assertFailed(PackState.FAILED_NETWORK, install(pack().copy(id = "sent-away"), safe))
    }

    @Test fun `cleaning removes only left-overs of unknown packs`() = runBlocking {
        root.mkdirs()
        for (name in listOf("gone.part", "gone.part.json", "known.part", "import.part")) File(root, name).writeBytes(ByteArray(10))
        File(root, "gone_tmp/deep").mkdirs()
        File(root, "gone_tmp/deep/file").writeBytes(ByteArray(10))
        File(root, "other/1").mkdirs()
        val known = mutableSetOf("known", "import")
        assertEquals(30, installer().removeOrphans(root) { it in known })
        assertEquals(listOf("import.part", "known.part", "other"), root.list()!!.sorted())

        // A model that the user adds while the check of all packs is still running keeps its download.
        File(root, "gone.part").writeBytes(ByteArray(10))
        File(root, "added.part").writeBytes(ByteArray(10))
        assertEquals(10, installer().removeOrphans(root) { id -> known += "added"; id in known })
        assertEquals(listOf("added.part", "import.part", "known.part", "other"), root.list()!!.sorted())
    }

    @Test fun `speed is an average and never a division by zero`() {
        var now = 0L
        val meter = SpeedMeter(1_000, { now })
        assertEquals(0, meter.update(1_000))
        repeat(20) { now += 500_000_000; meter.update(1_000 + (it + 1) * 500_000L) }
        assertEquals(1_000_000, meter.update(1_000 + 20 * 500_000L))
    }

    @Test fun `the shipped catalogue is valid`() {
        val json = checkNotNull(listOf("src/main/assets", "core/assets/src/main/assets").map { File(it, AssetCatalog.FILE_NAME) }.find { it.exists() } ?: System.getenv("CATALOGUE")?.let(::File))
        val catalogue = AssetCatalog.parse(json.readText())
        assertTrue(catalogue.packs.isNotEmpty())
        for (pack in catalogue.packs) {
            assertTrue(pack.id, pack.url.startsWith("https://"))
            assertTrue(pack.id, pack.bytes > 0)
            assertTrue(pack.id, pack.format == PackFormat.SINGLE_FILE || pack.unpackedBytes > 0)
            (pack.needs + pack.skip).forEach(::PathPattern)
            if (pack.category == PackCategory.TTS) assertTrue(pack.id, pack.locale != null)
        }
        assertNull(catalogue["unknown"])
        assertEquals(1, catalogue.packs.count { it.category == PackCategory.LLM && it.recommended })
    }
}
