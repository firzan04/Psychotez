package com.assessforge.proedge.core.ai

import android.content.Context
import android.util.Log
import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.assets.PackCategory
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.nativeai.LlamaEvaluator
import com.assessforge.proedge.core.nativeai.NativeRuntime
import com.assessforge.proedge.core.nativeai.SamplingOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPrompt
import id.psychotez.ai.Reply
import id.psychotez.ai.Stop
import id.psychotez.ai.Usage
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A model file that is open. */
interface OpenModel : AutoCloseable {
    /** Blocks. @param onText the text so far is this much longer. False stops the model */
    fun write(prompt: AiPrompt, seed: Int, onText: (String) -> Boolean): Reply
    fun cancel()
    /** Tokens a second, for reading the question and for writing the answer. */
    val pace: Pair<Double, Double>
}
fun interface ModelOpener {
    /** Blocks for seconds. Throws when the file is not a model. */
    fun open(file: File): OpenModel
    val works: Boolean get() = true
}

internal class LlamaOpener(private val context: Context) : ModelOpener {
    override val works get() = NativeRuntime.aiReady
    override fun open(file: File): OpenModel = object : OpenModel {
        private val model = LlamaEvaluator.open(file, File(context.applicationInfo.nativeLibraryDir), contextSize = WINDOW, threads = 2)
        override fun write(prompt: AiPrompt, seed: Int, onText: (String) -> Boolean): Reply {
            // The chat format adds a few tokens of its own.
            if (model.countTokens(prompt.system) + model.countTokens(prompt.user) + prompt.maxTokens + 64 > WINDOW) return Reply(Stop.TOO_LONG, "", Usage(0, 0))
            val text = model.generate(prompt.system, prompt.user, prompt.grammar, SamplingOptions(maxTokens = prompt.maxTokens, temperature = prompt.temperature, seed = seed), onText); val s = model.stats
            return Reply(if (s.generatedTokens >= prompt.maxTokens) Stop.BROKEN else Stop.DONE, text, Usage(s.promptTokens, s.generatedTokens))
        }
        override fun cancel() = model.cancel()
        override val pace: Pair<Double, Double> get() = model.stats.let { (if (it.promptMillis > 0) it.promptTokens * 1000.0 / it.promptMillis else 0.0) to it.tokensPerSecond }
        override fun close() = model.close()
    }
    private companion object { const val WINDOW = 4096 }
}

/** The model on the phone. It is in memory only while it works and for two minutes after that, and never while the camera is open. */
@Singleton
class PhoneModel @Inject constructor(@param:ApplicationContext private val context: Context, private val packs: AssetPackRepository, private val heavy: HeavyWork, private val opener: ModelOpener, private val memory: PhoneMemory) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex(); private var open: OpenModel? = null; private var openId: String? = null; private var idle: Job? = null
    @Volatile private var working: OpenModel? = null; @Volatile private var interrupted = false; @Volatile private var loadMs = 0L
    val inMemory: Boolean get() = open != null

    init { heavy.onCamera { interrupted = true; working?.cancel(); unload() } }

    /** Every model that is installed and can work here, the one for this phone first. */
    val installed: Flow<List<ReadyPack>> = packs.readyPacks.map { all -> all.filter { it.pack.category == PackCategory.LLM && opener.works }.sortedWith(compareBy<ReadyPack> { it.pack.id.startsWith(AssetPackRepository.CUSTOM) }.thenBy { it.pack.minRamGb > memory.gb + 1 }.thenByDescending { it.pack.forPhone(memory.gb) }.thenByDescending { it.pack.bytes }) }
    /** The model that the user chose, or the one that fits best. A file of the user's own is only used when it passed its two tries. */
    suspend fun chosen(c: AiChoices): ReadyPack? { val all = installed.first(); return all.find { it.pack.id == c.phoneModel && usable(it, c) } ?: all.firstOrNull { usable(it, c) } }
    fun nameOf(id: String) = packs.catalog[id]?.name ?: id.removePrefix(AssetPackRepository.CUSTOM)
    fun usable(p: ReadyPack, c: AiChoices) = !p.pack.id.startsWith(AssetPackRepository.CUSTOM) || c.phone[p.pack.id]?.good == TRIES

    class Written(val heard: Heard, val facts: PhoneFacts?)
    /** Waits half a minute for its turn. After that the phone counts as busy. */
    suspend fun write(pack: ReadyPack, prompt: AiPrompt, seed: Int, onText: (String) -> Unit): Written = heavy.runWithin(LONGEST_WAIT, HeavyWork.Job.MODEL) {
        withContext(Dispatchers.Default) { lock.withLock {
            idle?.cancel(); interrupted = false
            try {
                val model = ready(pack); working = model; if (interrupted) return@withLock Written(Heard.Failed(AiFailure.BUSY), null)
                val reply = coroutineScope {
                    val watcher = launch { try { awaitCancellation() } finally { model.cancel() } }
                    try { val text = StringBuilder(); model.write(prompt, seed) { piece -> text.append(piece); onText(text.toString()); true } } finally { watcher.cancel() }
                }
                if (interrupted) Written(Heard.Failed(AiFailure.BUSY), null)
                else Written(Heard.Answer(reply), model.pace.takeIf { reply.usage.tokensOut >= 20 }?.let { (read, write) -> PhoneFacts(loadMs, read, write) })
            } catch (error: RuntimeException) { // what the engine throws: no memory, not a model, no library for this processor
                if (error is CancellationException) throw error
                Log.w(TAG, "the model stopped: ${error.message}"); close(); Written(Heard.Failed(AiFailure.BROKEN), null)
            } finally { working = null; idle = scope.launch { delay(IDLE_MS); unload() } }
        } }
    } ?: Written(Heard.Failed(AiFailure.BUSY), null)

    private fun ready(pack: ReadyPack): OpenModel {
        open?.let { if (openId == pack.pack.id) return it }; close(); val from = System.nanoTime()
        return opener.open(File(pack.dir, pack.pack.fileName)).also { open = it; openId = pack.pack.id; loadMs = (System.nanoTime() - from) / 1_000_000 }
    }
    private fun close() { open?.close(); open = null; openId = null }
    suspend fun unload() = lock.withLock { close() }
    /** For when Android runs out of memory. A model that is writing is left alone. */
    suspend fun releaseIdle() { if (working == null) unload() }

    companion object { const val TRIES = 2; private const val TAG = "PhoneModel"; private const val LONGEST_WAIT = 30_000L; private const val IDLE_MS = 120_000L }
}

/** Memory of the phone in gigabytes, as makers count it. */
fun interface PhoneMemory { fun read(): Double; val gb: Double get() = read() }
private fun com.assessforge.proedge.core.assets.AssetPack.forPhone(gb: Double) = minRamGb in 1..(gb + 1).toInt()
