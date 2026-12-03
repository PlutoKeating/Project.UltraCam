package com.ultracam.app.core.camera

import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraState
import androidx.lifecycle.Observer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive

/** Each bounded wait suspends on pending device-close callbacks. A timeout never authorizes an open. */
internal suspend fun awaitStillClose() {
    while (!ConcurrentStillCloseFence.awaitClear()) kotlinx.coroutines.currentCoroutineContext().ensureActive()
}

class CameraHandoff(private val session: CameraSession, private val controller: CameraController) {
    // Page identity lives with the process camera, not with an individual ViewModel instance.
    private val pages = CameraHandoffPages()
    fun attach(token: Any, invalidate: () -> Unit) { pages.attach(token, invalidate) }
    fun detach(token: Any) { pages.detach(token) }
    fun current(token: Any?) = pages.current(token)
    suspend fun awaitReady() = awaitStillClose()

    suspend fun releaseDetached(token: Any, stillDetached: () -> Boolean) = session.withLease {
        if (current(token) && stillDetached()) controller.releaseLocked()
    }

    suspend fun <T> take(token: Any, capture: suspend () -> T): T = session.withLease {
        check(current(token)) { "Capture page changed" }
        val cameras = controller.activeCameraInfos
        val expected = if (controller.mode == com.ultracam.app.core.model.CaptureMode.CONCURRENT) 2 else 1
        afterCameraClose(cameras, expected, controller::releaseLocked, ::awaitClosed) {
            check(current(token)) { "Capture page changed" }
            capture()
        }
    }

    private suspend fun awaitClosed(camera: CameraInfo) {
        val closed = CompletableDeferred<Unit>()
        val state = camera.cameraState
        val observer = Observer<CameraState> { if (it.type == CameraState.Type.CLOSED) closed.complete(Unit) }
        state.observeForever(observer)
        try { closed.await() } finally { state.removeObserver(observer) }
    }
}
