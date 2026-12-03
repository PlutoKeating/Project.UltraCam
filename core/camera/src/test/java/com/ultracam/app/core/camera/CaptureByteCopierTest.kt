package com.ultracam.app.core.camera

import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureByteCopierTest {
    @Test fun copiesOnlyRemainingBytesFromDirectBuffer() {
        val buffer = ByteBuffer.allocateDirect(6).put(byteArrayOf(0, -1, 2, -3, 4, 0))
        buffer.position(1).limit(5)
        assertArrayEquals(byteArrayOf(-1, 2, -3, 4), CaptureByteCopier.copy(buffer))
    }

    @Test fun copyFailureClosesThatFrameAndKeepsTheOtherShot() = runBlocking {
        val failure = IllegalStateException("plane unavailable")
        val bad = Frame { throw failure }
        val good = Frame { ByteBuffer.wrap(byteArrayOf(1, -2, 3)) }
        val failedLeg = async { runCatching { capture(bad) } }
        val otherLeg = async { capture(good) }
        val error = failedLeg.await().exceptionOrNull()
        assertTrue(error is CaptureFailure)
        assertSame(failure, error?.cause)
        val shot = otherLeg.await()
        assertArrayEquals(byteArrayOf(1, -2, 3), shot.jpeg)
        assertEquals(ImageSize(8, 6), shot.size)
        assertEquals(LensRole.FRONT, shot.role)
        assertEquals(1, good.closes)
        assertEquals(1, bad.closes)
    }

    @Test fun lateSuccessAfterCancellationClosesWithoutReading() = runBlocking {
        lateinit var callback: ImageCapture.OnImageCapturedCallback
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            awaitCaptureShot(LensRole.BACK, Executor(Runnable::run)) { _, cb -> callback = cb }
        }
        waiting.cancelAndJoin()
        val late = Frame { error("cancelled frame was read") }
        callback.onCaptureSuccess(late.proxy)
        assertEquals(0, late.reads)
        assertEquals(1, late.closes)
    }

    @Test fun cancellationDuringReadStillClosesOnce() = runBlocking {
        lateinit var callback: ImageCapture.OnImageCapturedCallback
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            awaitCaptureShot(LensRole.BACK, Executor(Runnable::run)) { _, cb -> callback = cb }
        }
        val frame = Frame { waiting.cancel(); ByteBuffer.wrap(byteArrayOf(7)) }
        callback.onCaptureSuccess(frame.proxy)
        waiting.join()
        assertTrue(waiting.isCancelled)
        assertEquals(1, frame.closes)
    }

    private suspend fun capture(frame: Frame) =
        awaitCaptureShot(LensRole.FRONT, Executor(Runnable::run)) { executor, cb ->
            executor.execute { cb.onCaptureSuccess(frame.proxy) }
        }

    private class Frame(readBuffer: () -> ByteBuffer) {
        var reads = 0
        var closes = 0
        private val plane = object : ImageProxy.PlaneProxy {
            override val buffer: ByteBuffer get() { reads++; return readBuffer() }
            override val pixelStride = 1
            override val rowStride = 8
        }
        val proxy = Proxy.newProxyInstance(ImageProxy::class.java.classLoader, arrayOf(ImageProxy::class.java)) { _, method, _ ->
            when (method.name) {
                "getPlanes" -> arrayOf(plane)
                "getWidth" -> 8
                "getHeight" -> 6
                "close" -> { closes++; null }
                else -> error("Unexpected ImageProxy call: $method")
            }
        } as ImageProxy
    }
}
