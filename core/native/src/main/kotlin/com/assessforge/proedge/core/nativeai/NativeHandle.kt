package com.assessforge.proedge.core.nativeai

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Owns one pointer to a C++ object. Calls are serialised, and closing waits for the call that is running,
 * so native code never works on freed memory.
 */
abstract class NativeHandle internal constructor(private var pointer: Long) : AutoCloseable {
    private val lock = ReentrantLock()

    val isClosed: Boolean get() = lock.withLock { pointer == 0L }

    protected fun <T> use(block: (Long) -> T): T = lock.withLock {
        check(pointer != 0L) { "${this::class.simpleName} is closed" }
        block(pointer)
    }

    protected abstract fun release(pointer: Long)

    final override fun close() = lock.withLock {
        if (pointer != 0L) {
            val old = pointer
            pointer = 0L
            release(old)
        }
    }
}
