package com.ultracam.app.core.camera

import android.Manifest
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Looper
import android.util.Log
import androidx.camera.core.CameraState
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.lifecycle.asFlow
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.LensRole
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureByteCopyTest {
    @Test fun realBackCameraReadsAndClosesOnInjectedWorker() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val session = CameraSession(context)
        val worker = AtomicReference<Thread>()
        val readThread = AtomicReference<Thread>()
        val closeThread = AtomicReference<Thread>()
        val closeCount = AtomicInteger()
        Executors.newSingleThreadExecutor { Thread(it, "capture-copy-test").also(worker::set) }
            .asCoroutineDispatcher().use { dispatcher ->
                val controller = CameraController(context, session, dispatcher)
                val shot = ActivityScenario.launch(CapturePreviewActivity::class.java).use { scenario ->
                    lateinit var activity: CapturePreviewActivity
                    scenario.onActivity { activity = it }
                    withContext(Dispatchers.Main) {
                        val provider = session.provider()
                        val capture = ImageCapture.Builder().build()
                        val preview = Preview.Builder().build().apply { setSurfaceProvider(activity.preview.surfaceProvider) }
                        try {
                            val camera = provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                            withTimeout(15_000) {
                                camera.cameraInfo.cameraState.asFlow().first { it.type == CameraState.Type.OPEN }
                                activity.preview.previewStreamState.asFlow().first { it == PreviewView.StreamState.STREAMING }
                            }
                            controller.take(LensRole.BACK) { executor, callback ->
                                capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        callback.onCaptureSuccess(object : ImageProxy by image {
                                            override fun getPlanes(): Array<ImageProxy.PlaneProxy> {
                                                readThread.set(Thread.currentThread())
                                                return image.planes
                                            }
                                            override fun close() {
                                                closeThread.set(Thread.currentThread())
                                                closeCount.incrementAndGet()
                                                image.close()
                                            }
                                        })
                                    }
                                    override fun onError(exception: ImageCaptureException) = callback.onError(exception)
                                })
                            }
                        } finally {
                            provider.unbind(preview, capture)
                        }
                    }
                }
                assertEquals(1, closeCount.get())
                assertSame(worker.get(), readThread.get())
                assertSame(worker.get(), closeThread.get())
                assertNotSame(Looper.getMainLooper().thread, readThread.get())
                val decoded = requireNotNull(BitmapFactory.decodeByteArray(shot.jpeg, 0, shot.jpeg.size))
                try {
                    assertEquals(shot.size.width, decoded.width)
                    assertEquals(shot.size.height, decoded.height)
                    Log.i("CaptureByteCopyTest", "Decoded ${decoded.width}x${decoded.height} JPEG (${shot.jpeg.size} bytes); read/close: ${worker.get().name}")
                } finally {
                    decoded.recycle()
                }
            }
    }
}
