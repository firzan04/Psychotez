package com.assessforge.proedge.core.ai

import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiPrompt
import id.psychotez.ai.AiProviderInfo
import id.psychotez.ai.ClaudeWire
import id.psychotez.ai.GeminiWire
import id.psychotez.ai.HomeAddress
import id.psychotez.ai.HomeWire
import id.psychotez.ai.Reply
import id.psychotez.ai.Trouble
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** What a server said, or why there is nothing. */
sealed interface Heard {
    data class Answer(val reply: Reply) : Heard
    data class Failed(val why: AiFailure) : Heard
}

internal class Page(val status: Int, val body: String, val waitMs: Long?) { val ok get() = status in 200..299 }

/** One address on another computer. Two new tries when it is busy, and a request ends at once when the user stops it. */
internal class Line(private val client: OkHttpClient, private val pause: suspend (Long) -> Unit = { delay(it) }) {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()) = send(Request.Builder().url(url), headers)
    suspend fun post(url: String, headers: Map<String, String>, body: JsonObject) = send(Request.Builder().url(url).post(body.toString().toRequestBody(JSON)), headers)

    /** @throws IOException when the line is cut */
    suspend fun patient(troubleOf: (Page) -> Trouble, ask: suspend () -> Page): Pair<Page, Trouble?> {
        var page = ask(); var wait = 2_000L
        repeat(TRIES) {
            if (page.ok) return page to null
            val trouble = troubleOf(page); if (trouble is Trouble.Final) return page to trouble
            val asked = page.waitMs ?: wait; if (asked > LONGEST_WAIT) return page to trouble
            pause(asked); wait *= 4; page = ask()
        }
        return page to if (page.ok) null else troubleOf(page)
    }

    private suspend fun send(builder: Request.Builder, headers: Map<String, String>): Page {
        for ((name, value) in headers) builder.header(name, value)
        val call = client.newCall(builder.build())
        return suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (!waiting.isCancelled) waiting.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    val page = try { response.use { Page(it.code, it.body.source().run { request(MOST_BYTES); if (buffer.size >= MOST_BYTES) throw IOException("the answer is too large"); buffer.readUtf8() }, later(it.header("retry-after"))) } } catch (e: IOException) { if (!waiting.isCancelled) waiting.resumeWithException(e); return }
                    waiting.resume(page)
                }
            })
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType(); private const val TRIES = 2; const val LONGEST_WAIT = 60_000L; private const val MOST_BYTES = 4L * 1024 * 1024
        /** Seconds, or a date. */
        fun later(text: String?): Long? = text?.trim()?.let { t -> t.toDoubleOrNull()?.let { (it * 1000).toLong().coerceAtLeast(0) } ?: try { Duration.between(Instant.now(), ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME)).toMillis().coerceAtLeast(0) } catch (_: DateTimeParseException) { null } }

        /** Only encrypted lines, and no redirects: a key must never follow one to another address. */
        fun cloudClient(): OkHttpClient = OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).followRedirects(false).followSslRedirects(false).connectTimeout(Duration.ofSeconds(15)).readTimeout(Duration.ofSeconds(150)).callTimeout(Duration.ofSeconds(180)).build()
        /** No proxy, no redirects and only private addresses, because nothing on this line is encrypted. */
        fun homeClient(dns: Dns = Dns.SYSTEM): OkHttpClient = OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.CLEARTEXT)).followRedirects(false).followSslRedirects(false).proxy(Proxy.NO_PROXY).dns(HomeDns(dns)).connectTimeout(Duration.ofSeconds(6)).readTimeout(Duration.ofMinutes(10)).build()
    }
}

internal class NotPrivateException(host: String) : UnknownHostException("$host is not a private address")
/** A name that leads out of the home is refused, also when only one of its addresses does. */
internal class HomeDns(private val real: Dns) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = real.lookup(hostname).also { all -> if (all.isEmpty() || all.any { !HomeAddress.isPrivate(it) }) throw NotPrivateException(hostname) }
}

/** Claude or Gemini, with the user's own key. */
internal class CloudLine(private val place: AiPlace, private val line: Line, private val keys: KeySafe, private val info: () -> AiProviderInfo?) {
    private fun trouble(p: Page) = if (place == AiPlace.CLAUDE) ClaudeWire.trouble(p.status, p.body) else GeminiWire.trouble(p.status, p.body)
    private fun headers(info: AiProviderInfo, key: String, model: AiModel?): Map<String, String> =
        if (place == AiPlace.CLAUDE) buildMap { put("x-api-key", key); put("anthropic-version", info.version); model?.beta?.takeIf { it.isNotEmpty() }?.let { put("anthropic-beta", it.joinToString(",")) } } else mapOf("x-goog-api-key" to key)

    suspend fun ask(p: AiPrompt, model: AiModel, maxTokens: Int): Heard = withKey { info, key ->
        val (url, body) = if (place == AiPlace.CLAUDE) info.base + ClaudeWire.PATH to ClaudeWire.request(p, model, maxTokens) else info.base + GeminiWire.path(model.id) to GeminiWire.request(p, maxTokens)
        val (page, trouble) = line.patient(::trouble) { line.post(url, headers(info, key, model), body) }
        if (trouble != null) return@withKey Heard.Failed(trouble.failure)
        (if (place == AiPlace.CLAUDE) ClaudeWire.read(page.body) else GeminiWire.read(page.body))?.let { Heard.Answer(it) } ?: Heard.Failed(AiFailure.BROKEN)
    }

    /** The names that the provider knows, or why not. It costs nothing, so it also tries a new key. */
    suspend fun models(): Result<List<String>> {
        var names: List<String>? = null
        val r = withKey { info, key ->
            val (page, trouble) = line.patient(::trouble) { line.get(info.base + if (place == AiPlace.CLAUDE) ClaudeWire.MODELS else GeminiWire.MODELS, headers(info, key, null)) }
            names = if (trouble == null) (if (place == AiPlace.CLAUDE) ClaudeWire.models(page.body) else GeminiWire.models(page.body)) else null
            Heard.Failed(trouble?.failure ?: AiFailure.BROKEN)
        }
        return names?.let { Result.success(it) } ?: Result.failure(AiTrouble((r as Heard.Failed).why))
    }

    private suspend fun withKey(act: suspend (AiProviderInfo, String) -> Heard): Heard {
        val info = info() ?: return Heard.Failed(AiFailure.MODEL_UNKNOWN); val key = keys.read(place) ?: return Heard.Failed(AiFailure.NO_KEY)
        return try { act(info, key) } catch (_: IOException) { Heard.Failed(AiFailure.OFFLINE) } catch (_: IllegalArgumentException) { Heard.Failed(AiFailure.MODEL_UNKNOWN) } // an address or a key that no request can carry
    }
}
class AiTrouble(val why: AiFailure) : Exception(why.name)
private val Trouble.failure get() = if (this is Trouble.Final) why else AiFailure.BUSY

/** A computer in the same network. */
internal class HomeLine(private val line: Line) {
    suspend fun ask(p: AiPrompt, address: HomeAddress, model: String, maxTokens: Int): Heard = at(address) {
        suspend fun send(strict: Boolean) = line.patient({ HomeWire.trouble(it.status) }) { line.post(address.base + HomeWire.PATH, emptyMap(), HomeWire.request(p, model, strict, maxTokens)) }
        // Not every server knows schemas. It then says 400, and the plain JSON mode has to do.
        var (page, trouble) = send(strict = true); if (page.status == 400 || page.status == 422) send(strict = false).let { page = it.first; trouble = it.second }
        trouble?.let { return@at Heard.Failed(it.failure) }; HomeWire.read(page.body)?.let { Heard.Answer(it) } ?: Heard.Failed(AiFailure.BROKEN)
    }
    suspend fun models(address: HomeAddress): Result<List<String>> {
        var names: List<String>? = null
        val r = at(address) { val page = line.get(address.base + HomeWire.MODELS); names = if (page.ok) HomeWire.models(page.body) else null; Heard.Failed(AiFailure.BROKEN) }
        return names?.let { Result.success(it) } ?: Result.failure(AiTrouble((r as Heard.Failed).why))
    }

    /** An address in numbers never asks [HomeDns], so it is looked at here, before anything is sent. */
    private suspend fun at(address: HomeAddress, act: suspend () -> Heard): Heard = try {
        if (address.host.all { it.isDigit() || it == '.' } || ':' in address.host) withContext(Dispatchers.IO) { if (InetAddress.getAllByName(address.host).any { !HomeAddress.isPrivate(it) }) throw NotPrivateException(address.host) }
        act()
    } catch (_: NotPrivateException) { Heard.Failed(AiFailure.NOT_PRIVATE) } catch (_: IOException) { Heard.Failed(AiFailure.OFFLINE) } catch (_: IllegalArgumentException) { Heard.Failed(AiFailure.NO_HOME) }
}
