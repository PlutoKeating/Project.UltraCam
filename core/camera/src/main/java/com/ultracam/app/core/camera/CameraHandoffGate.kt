package com.ultracam.app.core.camera

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull

/** Accessed on the main dispatcher; every attachment, including a return, gets a fresh token. */
internal class CameraHandoffPages {
    private var page: Any? = null
    private var onReplaced: (() -> Unit)? = null
    fun attach(token: Any, invalidate: () -> Unit = {}) {
        val previous = onReplaced
        page = token
        onReplaced = invalidate
        previous?.invoke()
    }
    fun detach(token: Any) { if (current(token)) onReplaced = null }
    fun current(token: Any?) = token != null && page === token
}

/** The caller holds the process lease throughout unbind, observed closure and Camera2 work. */
internal suspend fun <C, T> afterCameraClose(
    cameras: List<C>, expected: Int, release: () -> Unit,
    observeClosed: (C) -> Deferred<Unit>,
    fence: StillCloseRegistry = ConcurrentStillCloseFence.registry,
    capture: suspend () -> T,
): T {
    check(cameras.distinct().size == expected) { "Missing active physical camera" }
    val closed = cameras.map(observeClosed)
    closed.forEach(fence::track)
    release()
    check(withTimeoutOrNull(4_000) { closed.awaitAll(); true } == true) {
        "CameraX did not close its active cameras"
    }
    return capture()
}
