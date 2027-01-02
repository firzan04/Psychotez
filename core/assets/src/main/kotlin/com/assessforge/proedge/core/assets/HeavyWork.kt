package com.assessforge.proedge.core.assets

import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One heavy job at a time. The phone has two fast cores and little memory, so a model never works while another
 * one does, and none of them while a video is recorded. Finding speech and live captions are light enough to go on.
 */
@Singleton
class HeavyWork @Inject constructor() {
    enum class Job { VOICE, TRANSCRIPT, MODEL, CAMERA }

    private val lock = Mutex()
    private val mutableNow = MutableStateFlow<Job?>(null)
    /** What runs at the moment. */
    val now: StateFlow<Job?> = mutableNow.asStateFlow()

    private val beforeCamera = CopyOnWriteArrayList<suspend () -> Unit>()
    /** [act] stops what can be done later and gives its memory back. It runs each time before the camera opens, and must not wait for this lock. */
    fun onCamera(act: suspend () -> Unit) { beforeCamera += act }
    suspend fun cameraOpens() = beforeCamera.forEach { it() }

    suspend fun <T> run(job: Job, block: suspend () -> T): T { lock.lock(); return held(job, block) }

    /** Gives up, and returns null, when the phone is still busy after [waitMillis]. */
    suspend fun <T : Any> runWithin(waitMillis: Long, job: Job, block: suspend () -> T): T? {
        var got = false // and not the result of the timeout, which can come in the instant after the lock was taken
        withTimeoutOrNull(waitMillis) { lock.lock(); got = true }
        return if (got) held(job, block) else null
    }

    private suspend fun <T> held(job: Job, block: suspend () -> T): T = try {
        mutableNow.value = job
        block()
    } finally {
        mutableNow.value = null
        lock.unlock()
    }
}
