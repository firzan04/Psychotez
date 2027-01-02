package com.assessforge.proedge.feature.code

import android.content.Context
import android.util.Log
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.code.CodeTask
import id.psychotez.code.JsHarness
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface JsResult { data class Ok(val text: String) : JsResult; data class Failed(val message: String) : JsResult; data object TooSlow : JsResult; data object Missing : JsResult }

/** Runs a program in the JavaScript engine of the system, which lives in a process of its own. A crash there cannot hurt the app. */
@Singleton
class JsRunner @Inject constructor(@ApplicationContext private val context: Context) {
    private val lock = Mutex(); private var sandbox: JavaScriptSandbox? = null
    val supported: Boolean by lazy { runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false) }

    private fun open(box: JavaScriptSandbox): JavaScriptIsolate = box.createIsolate(IsolateStartupParameters().apply {
        if (box.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) maxHeapSizeBytes = HEAP
        if (box.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) maxEvaluationReturnSizeBytes = OUTPUT
    })

    /** Each run has an isolate of its own, so nothing is left over from the run before. */
    suspend fun run(script: String, limitMs: Long = TEST_MS): JsResult = lock.withLock {
        if (!supported) return JsResult.Missing
        for (attempt in 1..2) {
            var isolate: JavaScriptIsolate? = null
            try {
                val box = sandbox ?: withTimeoutOrNull(START_MS) { JavaScriptSandbox.createConnectedInstanceAsync(context).await() }?.also { sandbox = it } ?: return JsResult.Missing
                val own = open(box); isolate = own
                // Starting up is not the fault of the program, so it is over before the clock starts.
                withTimeoutOrNull(START_MS) { own.evaluateJavaScriptAsync("''").await() }
                val text = withTimeoutOrNull(limitMs) { own.evaluateJavaScriptAsync(script).await() ?: "" }
                if (text == null && !box.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION)) { isolate = null; close() }
                return if (text == null) JsResult.TooSlow else JsResult.Ok(text)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                val dead = e.javaClass.simpleName; Log.i("AssessForge", "javascript: $dead")
                // The engine itself went away. It is opened again once, and a program that kills it twice has failed.
                if ("Sandbox" in dead) { isolate = null; close(); if (attempt == 1) continue }
                return JsResult.Failed(e.message.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(300).ifEmpty { dead })
            } finally { runCatching { isolate?.close() } }
        }
        JsResult.Missing
    }
    private fun close() { runCatching { sandbox?.close() }; sandbox = null }

    /** @property got what the function gave back, as JSON */
    data class Test(val ok: Boolean, val got: String?, val result: JsResult)
    suspend fun test(task: CodeTask, program: String, onlyVisible: Boolean): List<Test> = task.tests.filter { !onlyVisible || !it.hidden }.map { t ->
        val r = run(JsHarness.one(program, checkNotNull(task.entry), t)); if (r !is JsResult.Ok) return@map Test(false, null, r)
        runCatching { Json.parseToJsonElement(r.text).jsonObject.let { o -> Test(o["ok"]?.jsonPrimitive?.content == "true", o["got"]?.jsonPrimitive?.content, r) } }.getOrElse { Test(false, null, JsResult.Failed(it.message.orEmpty().take(200))) }
    }
    /** Null when the task has no speed test or the run could not be measured. */
    suspend fun fast(task: CodeTask, program: String): Boolean? { val s = task.speedTest ?: return null; return when (val r = run(JsHarness.speed(program, checkNotNull(task.entry), s.make), maxOf(s.ms * 5L, 2_000L))) { is JsResult.Ok -> r.text.toLongOrNull()?.let { it <= s.ms }; JsResult.TooSlow -> false; else -> null } }

    private companion object { const val TEST_MS = 500L; const val START_MS = 8_000L; const val HEAP = 32L * 1024 * 1024; const val OUTPUT = 64 * 1024 }
}

private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { c ->
    addListener({ try { c.resume(get()) } catch (e: ExecutionException) { c.resumeWithException(e.cause ?: e) } catch (e: java.util.concurrent.CancellationException) { c.cancel() } }, Runnable::run)
    c.invokeOnCancellation { cancel(true) }
}
