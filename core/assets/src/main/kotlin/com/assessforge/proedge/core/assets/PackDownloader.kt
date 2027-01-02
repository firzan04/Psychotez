package com.assessforge.proedge.core.assets

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Trying again will not help: the address is wrong, or the file on the server is another one. */
internal class PermanentDownloadException(message: String, val wrongFile: Boolean = false) : IOException(message)

/** Remembers which file a .part belongs to. */
@Serializable
internal data class PartInfo(val url: String, val sha256: String, val validator: String? = null)

/**
 * Fetches one file into a .part and goes on where it stopped, also after the app was killed.
 *
 * A server may leave out the file size, ignore the request for the rest of a file, or answer "nothing left" (416)
 * when the .part is already complete. All three are normal here. In the old app each of them ended at 99%.
 */
internal class PackDownloader(
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher,
    private val backoffMillis: List<Long>,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    /** Plain http only to the phone itself. Nobody can listen in there, and the tests on a real phone keep their files there. */
    private val onPhone = client.newBuilder().connectionSpecs(listOf(ConnectionSpec.CLEARTEXT)).followRedirects(false).build()

    /** @property total size of the whole file, or null when nobody knows it */
    data class Progress(val received: Long, val total: Long?, val bytesPerSecond: Long, val connecting: Boolean)

    suspend fun fetch(pack: AssetPack, part: File, info: File, onProgress: (Progress) -> Unit) = withContext(io) {
        val known = pack.bytes.takeIf { it > 0 }
        val old = readJson(info, PartInfo.serializer())
        if (part.exists() && (old == null || old.url != pack.url || !old.sha256.equals(pack.sha256, ignoreCase = true))) part.delete()

        var failures = 0
        while (true) {
            if (known != null && part.length() == known) return@withContext
            if (pack.url.toHttpUrlOrNull() == null) throw PermanentDownloadException("this file did not come from the internet, import it again")
            val before = part.length()
            try {
                onProgress(Progress(before, known, 0, connecting = true))
                fetchOnce(pack, part, info, known, onProgress)
                return@withContext
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (error is PermanentDownloadException || error.isDiskFull()) throw error
                if (part.length() > before) failures = 0 // the line is bad but alive
                if (failures == backoffMillis.size) throw error
                delay(backoffMillis[failures++])
            }
        }
    }

    private suspend fun fetchOnce(pack: AssetPack, part: File, info: File, known: Long?, onProgress: (Progress) -> Unit) = coroutineScope {
        val offset = part.length()
        val request = Request.Builder().url(pack.url)
            .header("Accept-Encoding", "identity") // a compressed answer has no usable size and cannot be resumed
        if (offset > 0) {
            request.header("Range", "bytes=$offset-")
            readJson(info, PartInfo.serializer())?.validator?.let { request.header("If-Range", it) }
        }
        val url = pack.url.toHttpUrl(); val line = if (!url.isHttps && url.host in THIS_PHONE) onPhone else client
        val call = line.newCall(request.build())
        // A read can wait 30 seconds for data. Cancelling the job has to end it at once.
        val watcher = launch(Dispatchers.Default) { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { response -> receive(pack, response, offset, part, info, known, onProgress) }
        } finally {
            watcher.cancel()
        }
    }

    private suspend fun receive(
        pack: AssetPack, response: Response, offset: Long, part: File, info: File, known: Long?, onProgress: (Progress) -> Unit,
    ) {
        val range = response.header("Content-Range")
        val start = when (response.code) {
            200 -> 0L // new download, or a server that always sends the whole file
            206 -> {
                if (RANGE.find(range.orEmpty())?.groupValues?.get(1)?.toLongOrNull() != offset) {
                    part.delete()
                    throw IOException("the server sent another range than asked: $range")
                }
                offset
            }
            416 -> {
                if (range?.substringAfter('/')?.trim()?.toLongOrNull() == offset) return // nothing left: already complete
                part.delete()
                throw IOException("the server has no byte $offset of this file")
            }
            408, 429, in 500..599 -> throw IOException("HTTP ${response.code}")
            else -> throw PermanentDownloadException("HTTP ${response.code}")
        }

        val body = response.body
        val length = body.contentLength().takeIf { it >= 0 }
        val total = length?.let { start + it }
        if (total != null && known != null && total != known) {
            if (body.contentType()?.subtype == "html") throw IOException("a web page came instead of the file (Wi-Fi login page?)")
            throw PermanentDownloadException("the server has a file of $total bytes, expected $known", wrongFile = true)
        }
        if (start == 0L) {
            val validator = response.header("ETag")?.takeIf { it.startsWith('"') } ?: response.header("Last-Modified")
            writeSynced(info, packJson.encodeToString(PartInfo.serializer(), PartInfo(pack.url, pack.sha256, validator)))
        }

        val shownTotal = total ?: known
        val speed = SpeedMeter(start, nanoTime)
        var received = start
        val file = FileOutputStream(part, start > 0)
        // Closing also writes what is still in the buffer, so a lost connection costs no bytes.
        BufferedOutputStream(file, BUFFER_BYTES).use { output ->
            val input = body.byteStream()
            val buffer = ByteArray(BUFFER_BYTES)
            onProgress(Progress(received, shownTotal, 0, connecting = false))
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                received += count
                if (known != null && received > known) throw PermanentDownloadException("the server sends more than $known bytes", wrongFile = true)
                onProgress(Progress(received, shownTotal, speed.update(received), connecting = false))
            }
            output.flush()
            file.fd.sync()
        }
        if (total != null && received != total) throw IOException("the connection ended at $received of $total bytes")
    }

    private companion object {
        val THIS_PHONE = setOf("localhost", "127.0.0.1", "::1")
        val RANGE = Regex("""bytes\s+(\d+)-""")
    }
}

/** Average speed over the last few seconds, so that the number on the screen does not jump. */
internal class SpeedMeter(start: Long, private val nanoTime: () -> Long, private val windowNanos: Long = 5_000_000_000) {
    private val samples = ArrayDeque(listOf(nanoTime() to start))
    private var last = 0L

    fun update(bytes: Long): Long {
        val now = nanoTime()
        if (now - samples.last().first < 200_000_000) return last
        samples.addLast(now to bytes)
        while (samples.size > 2 && now - samples.first().first > windowNanos) samples.removeFirst()
        val (time, count) = samples.first()
        last = ((bytes - count) * 1e9 / (now - time)).toLong()
        return last
    }
}

internal fun IOException.isDiskFull(): Boolean =
    generateSequence<Throwable>(this) { it.cause }.any { "ENOSPC" in it.message.orEmpty() || "No space left" in it.message.orEmpty() }
