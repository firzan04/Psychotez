package com.assessforge.proedge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.assessforge.proedge.core.ai.AiStandIns
import com.assessforge.proedge.core.ai.LiveSpeaker
import com.assessforge.proedge.core.ai.Locker
import com.assessforge.proedge.core.ai.ModelOpener
import com.assessforge.proedge.core.ai.OpenModel
import com.assessforge.proedge.core.assets.InstalledFile
import com.assessforge.proedge.core.assets.InstalledPack
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiPrompt
import id.psychotez.ai.AiProviderInfo
import id.psychotez.ai.AiTask
import id.psychotez.ai.Reply
import id.psychotez.ai.Stop
import id.psychotez.ai.Usage
import id.psychotez.ai.provider
import id.psychotez.content.model.Lang
import java.io.File
import java.net.InetAddress
import java.net.Proxy
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.rules.ExternalResource

/** A model on the phone, a safe for keys and the servers of the providers, which all do what a test tells them. */
class Models : ExternalResource() {
    val phone = Phone()
    class Phone : ModelOpener {
        /** What the model writes for an instruction. */
        var writes: (AiPrompt) -> String = { if (it.task == AiTask.EXPLAIN) explained(it) else GOOD.getValue(it.task) }
        val asked = CopyOnWriteArrayList<AiPrompt>(); @Volatile var opened = 0; @Volatile var closed = 0; @Volatile var slowMs = 0L
        override fun open(file: File): OpenModel { check(file.isFile) { "no such file" }; opened++; return object : OpenModel {
            @Volatile private var stopped = false
            override fun write(prompt: AiPrompt, seed: Int, onText: (String) -> Boolean): Reply {
                asked += prompt; stopped = false; val text = writes(prompt); var ms = 0L; while (ms < slowMs && !stopped) { Thread.sleep(20); ms += 20 }
                if (!stopped) onText(text); return Reply(if (stopped) Stop.BROKEN else Stop.DONE, text, Usage(400, 60))
            }
            override fun cancel() { stopped = true }
            override val pace get() = 60.0 to 9.0
            override fun close() { closed++ }
        } }
    }

    /** Real encryption with a key that only this test knows. */
    val locker = Safe()
    class Safe : Locker {
        private var key = fresh(); private fun fresh() = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES"); var refuses = false
        override fun lock(plain: ByteArray, label: String): ByteArray { if (refuses) throw GeneralSecurityException("no"); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key); c.updateAAD(label.encodeToByteArray()); return c.iv + c.doFinal(plain) }
        override fun unlock(locked: ByteArray, label: String): ByteArray { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, locked, 0, 12)); c.updateAAD(label.encodeToByteArray()); return c.doFinal(locked, 12, locked.size - 12) }
        override fun forget() { key = fresh() }
        /** As if the files came from another phone. */
        fun otherPhone() = forget()
    }

    val server = MockWebServer()
    /** The next answers of the server, and the last of them for everything after that. */
    val answers = ArrayDeque<MockResponse>()
    val requests = CopyOnWriteArrayList<RecordedRequest>(); val waits = CopyOnWriteArrayList<Long>()
    val base get() = "http://localhost:${server.port}"
    var leadsTo: Map<String, String> = emptyMap(); val speaker = Loudspeaker()
    class Loudspeaker : LiveSpeaker { @Volatile var bytes = 0; @Volatile var cleared = 0; override fun play(pcm: ByteArray) { bytes += pcm.size }; override fun clear() { cleared++ }; override val playing = false; override fun close() = Unit }

    override fun before() {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { requests += request; return synchronized(answers) { if (answers.size > 1) answers.removeFirst() else answers.firstOrNull() } ?: MockResponse(code = 500) } }; server.start(); worksAtOnce()
        AiStandIns.opener = phone; AiStandIns.locker = locker; AiStandIns.memoryGb = 7.6; AiStandIns.pause = { waits += it }; AiStandIns.speaker = speaker
        AiStandIns.cloud = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build(); AiStandIns.names = object : Dns { override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getByName(leadsTo[hostname] ?: "127.0.0.1")) }
    }
    override fun after() { AiStandIns.clear(); server.close() }

    /** Long work starts at once instead of waiting for Android. */
    private fun worksAtOnce() { val app = ApplicationProvider.getApplicationContext<Application>(); val theirs = (app as Configuration.Provider).workManagerConfiguration; WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setWorkerFactory(theirs.workerFactory).setExecutor(Dispatchers.IO.asExecutor()).setTaskExecutor(Dispatchers.IO.asExecutor()).build()) }

    /** Puts a file of the right name where a finished download would be. */
    suspend fun install(parts: TestParts, id: String = "llm-qwen3.5-2b") {
        val pack = parts.packs().catalog[id]!!; val dir = parts.storage().roots().first().dir.resolve(id).resolve(pack.version).apply { mkdirs() }; dir.resolve(pack.fileName).writeText("weights")
        dir.resolve(InstalledPack.FILE_NAME).writeText(Json.encodeToString(InstalledPack.serializer(), InstalledPack(id, pack.version, pack.sha256, 1, listOf(InstalledFile(pack.fileName, 7, "")))))
        check(parts.packs().selfHeal(deep = false).ready >= 1) { "the model is not installed" }; parts.packs().markCompletionSeen(id)
    }
    /** Everything that the page for a key asks for, with the server of this test in place of the real one. */
    suspend fun connect(parts: TestParts, place: AiPlace, vararg tasks: AiTask, key: String = KEY) {
        parts.models().save(parts.models().now.value.let { m -> m.copy(providers = m.providers + (place.provider!! to AiProviderInfo(base, m.providers.getValue(place.provider!!).version))) }); parts.keys().save(place, key)
        parts.aiSettings().change { c -> c.copy(billingRead = true, privacyRead = c.privacyRead + place, geminiPaid = true, places = c.places + tasks.associateWith { place }) }
    }
    fun says(vararg all: MockResponse) = synchronized(answers) { answers.clear(); answers += all }

    companion object {
        const val KEY = "sk-test-0123456789-abcdefghij-WXYZ"
        private const val STORY = "Situation: sentence 1, clear\nOwn part: sentence 1, clear\nAction: sentence 2, clear\nResult: none\nFit: sentence 1, partly"
        val GOOD = mapOf(
            AiTask.SIMPLIFY to "Easy version: How many things are there on that day in the place?", AiTask.FOLLOW_UP to "Question: What did you decide yourself?", AiTask.RATE_ANSWER to STORY, AiTask.RATE_ESSAY to "Task: sentence 1, clear\nMain point: sentence 1, partly\nReasons: none",
        )
        /** The beginnings of the lines stand in the grammar, and the rest is what the model adds. */
        fun explained(p: AiPrompt, right: String = "It says the same as the question asks for.", wrong: String = "It is about something else."): String {
            val starts = Regex("\"((?:Step|Langkah|Why|Kenapa|What|Yang|\\\\n)[^\"]*: )\"").findAll(p.grammar).map { it.groupValues[1].removePrefix("\\n") }.toList(); val key = Regex("(Key|Kunci): (.*)").findAll(p.user).last().groupValues[2]
            val id = p.lang == Lang.ID; return (starts.take(1).map { it + if (id) "Jawabannya dicari di soal, yaitu $key." else "The answer is in the question, and it is $key." } + listOf(starts[starts.size - 2] + if (id) "Ini sama dengan yang ditanyakan di soal." else right, starts.last() + if (id) "Yang itu bukan tentang hal yang ditanyakan." else wrong)).joinToString("\n")
        }
        fun claude(json: String, stop: String = "end_turn") = MockResponse(body = buildJsonObject {
            put("type", "message"); put("model", "claude-opus-5-6"); put("stop_reason", stop); putJsonArray("content") { addJsonObject { put("type", "thinking"); put("thinking", "") }; if (json.isNotEmpty()) addJsonObject { put("type", "text"); put("text", json) } }; putJsonObject("usage") { put("input_tokens", 700); put("output_tokens", 600) }
        }.toString())
        fun gemini(json: String, finish: String = "STOP") = MockResponse(body = buildJsonObject { putJsonArray("candidates") { addJsonObject { putJsonObject("content") { putJsonArray("parts") { addJsonObject { put("text", json) } } }; put("finishReason", finish) } }; putJsonObject("usageMetadata") { put("promptTokenCount", 700); put("candidatesTokenCount", 600) } }.toString())
        fun home(json: String) = MockResponse(body = buildJsonObject { putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", json) }; put("finish_reason", "stop") } } }.toString())
        fun names(vararg ids: String) = MockResponse(body = JsonObject(mapOf("data" to JsonArray(ids.map { JsonObject(mapOf("id" to JsonPrimitive(it))) }))).toString())
        fun error(status: Int, wait: Int? = null) = MockResponse.Builder().code(status).body("""{"type":"error","error":{"type":"x","message":"m"}}""").apply { if (wait != null) setHeader("retry-after", "$wait") }.build()
        fun explained(right: String = "Three times four is twelve.", steps: List<String> = listOf("3 x 4 = 12"), doubts: Boolean = false, rule: String = "Multiply the two numbers.", wrong: String = "Ten is too small for that.", drill: String = "Practise the times tables.") = buildJsonObject {
            put("key_rule_summary", rule); putJsonArray("step_by_step_derivation") { steps.forEach { add(it) } }; put("why_correct_simple", right); put("why_distractor_wrong", wrong); put("error_root_cause_code", "ARITHMETIC_SLIP"); put("improvement_drill_suggestion", drill); put("disagrees_with_key", doubts)
        }.toString()
    }
}
