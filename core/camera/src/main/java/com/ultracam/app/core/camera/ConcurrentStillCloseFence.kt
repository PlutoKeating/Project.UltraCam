package com.ultracam.app.core.camera

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull

/** Check inside the process camera lease, before every subsequent CameraX or Camera2 open. */
object ConcurrentStillCloseFence {
    internal val registry = StillCloseRegistry()
    suspend fun awaitClear(): Boolean = registry.awaitClear()
}

/** Suspends on pending device-close callbacks. Only real closure or caller cancellation can release it. */
internal suspend fun awaitStillClose(fence: StillCloseRegistry = ConcurrentStillCloseFence.registry) =
    fence.awaitPending()

internal class StillCloseRegistry {
    private val pending = mutableSetOf<Deferred<Unit>>()

    fun track(closed: Deferred<Unit>) {
        synchronized(pending) { pending.add(closed) }
        closed.invokeOnCompletion { synchronized(pending) { pending.remove(closed) } }
    }

    suspend fun awaitPending() {
        while (true) {
            val signals = synchronized(pending) { pending.toList() }
            if (signals.isEmpty()) return
            signals.awaitAll()
        }
    }

    suspend fun awaitClear(): Boolean {
        val signals = synchronized(pending) { pending.toList() }
        if (signals.isEmpty()) return true
        return withTimeoutOrNull(3_000) { signals.awaitAll(); true } ?: false
    }
}
