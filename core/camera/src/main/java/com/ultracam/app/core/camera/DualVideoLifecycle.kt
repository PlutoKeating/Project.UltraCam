package com.ultracam.app.core.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal inline fun runDualVideoCallback(onFailure: (Throwable) -> Unit, block: () -> Unit) {
    try {
        block()
    } catch (error: Throwable) {
        onFailure(error)
    }
}

internal fun releaseDualVideoResources(vararg releases: () -> Unit) {
    var failure: Throwable? = null
    releases.forEach { release ->
        try {
            release()
        } catch (error: Throwable) {
            failure?.addSuppressed(error) ?: run { failure = error }
        }
    }
    failure?.let { throw it }
}

internal class DualVideoFailure(
    private val onFirstFailure: (Throwable) -> Unit = {},
) {
    private val completion = CompletableDeferred<Throwable>()

    @Volatile
    private var cause: Throwable? = null

    fun record(error: Throwable): Boolean {
        val recorded = synchronized(this) {
            if (cause != null) return@synchronized false
            cause = error
            completion.complete(error)
        }
        if (recorded) onFirstFailure(error)
        return recorded
    }

    fun current(): Throwable? = cause

    suspend fun await(): Throwable = completion.await()
}

internal class DualVideoInputProvision {
    var provided: Boolean = false
        private set

    fun markProvided() {
        provided = true
    }
}

internal inline fun runDualVideoInputProvision(
    reject: () -> Unit,
    block: (DualVideoInputProvision) -> Unit,
) {
    val provision = DualVideoInputProvision()
    try {
        block(provision)
    } catch (error: Throwable) {
        if (!provision.provided) {
            try {
                reject()
            } catch (rejection: Throwable) {
                error.addSuppressed(rejection)
            }
        }
        throw error
    }
}

internal class CurrentRecording<T> {
    private var generation = 0L
    var current: T? = null
        private set

    fun reserve(): Long = ++generation

    fun attach(token: Long, value: T): Boolean {
        if (token != generation) return false
        current = value
        return true
    }

    fun clear(token: Long): Boolean {
        if (token != generation) return false
        generation++
        current = null
        return true
    }

    fun current(token: Long): T? = current.takeIf { token == generation }

    fun requestStop(token: Long, stop: (T) -> Unit): Boolean {
        val active = current(token) ?: return false
        stop(active)
        return true
    }

    fun invalidate(): T? {
        generation++
        return current.also { current = null }
    }
}

data class DualVideoProcessingFailure(
    val sessionId: Long,
    val cause: Throwable,
)

internal class DualVideoFailureState {
    private val mutableFailure = MutableStateFlow<DualVideoProcessingFailure?>(null)
    val failure: StateFlow<DualVideoProcessingFailure?> = mutableFailure.asStateFlow()
    private var sessionId = 0L

    @Synchronized
    fun beginSession(): Long = ++sessionId

    @Synchronized
    fun invalidateSession() {
        sessionId++
    }

    @Synchronized
    fun report(sourceSessionId: Long, cause: Throwable): DualVideoProcessingFailure? {
        if (sourceSessionId != sessionId) return null
        return DualVideoProcessingFailure(sourceSessionId, cause).also { mutableFailure.value = it }
    }

    @Synchronized
    fun acknowledge(expected: DualVideoProcessingFailure): Boolean {
        if (mutableFailure.value !== expected) return false
        mutableFailure.value = null
        return true
    }
}
