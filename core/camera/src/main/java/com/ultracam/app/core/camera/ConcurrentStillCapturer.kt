package com.ultracam.app.core.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RAW_CAPTURE_ID_MARKER
import com.ultracam.app.core.model.RAW_DESCRIPTION_PREFIX
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private object StillCallbacks {
    // Also receives onOpened/onConfigured after a timeout. Never quit beneath a late callback.
    val handler = Handler(HandlerThread("UltraCam-Still").apply { start() }.looper)
    val dispatcher = handler.asCoroutineDispatcher()
    val executor = Executor { handler.post(it) }
}

class ConcurrentStillCapturer(context: Context) : ConcurrentStillCapture {
    private val manager = context.getSystemService(CameraManager::class.java)

    override suspend fun capture(
        pair: ConcurrentPair, format: ConcurrentStillFormat, captureIds: Map<LensRole, String>,
        onFramesReady: ConcurrentStillFramesReady,
    ): ConcurrentStillResult = withContext(Dispatchers.IO) {
        if (!ConcurrentStillCloseFence.awaitClear()) return@withContext ConcurrentStillResult(emptySet(), emptyMap(), closeConfirmed = false)
        val camera = manager ?: return@withContext rejected(IllegalStateException("Camera service unavailable"))
        val imageFormat = format.platformFormat() ?: return@withContext rejected(UnsupportedOperationException("JPEG_R requires API 34"))
        // Only preparation errors may produce a pre-submission rejection.
        var started = false
        try {
            val sizes = camera.findStillSizes(pair, imageFormat) { ensureActive() }
                ?: return@withContext rejected(UnsupportedOperationException("No supported concurrent $format sizes"))
            sizes.first.reader(imageFormat).use { back -> sizes.second.reader(imageFormat).use { front ->
                val legs = listOf(
                    Camera2Leg(camera, pair.backId, LensRole.BACK, format, captureIds[LensRole.BACK], back),
                    Camera2Leg(camera, pair.frontId, LensRole.FRONT, format, captureIds[LensRole.FRONT], front),
                )
                if (!camera.accepts(legs.associate { it.id to it.configuration })) {
                    return@withContext rejected(UnsupportedOperationException("Camera2 rejected actual outputs"))
                }
                started = true
                withContext(StillCallbacks.dispatcher) {
                    runStillBatch(legs, ConcurrentStillCloseFence.registry, onFramesReady)
                }
            } }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { if (started) throw error else rejected(error) }
    }

    private fun rejected(error: Exception) = ConcurrentStillResult(emptySet(), emptyMap(), LensRole.entries.associateWith { error })
}

/** All ownership transitions (including late callback disposal) run on StillCallbacks.handler. */
private class Camera2Leg(
    private val manager: CameraManager, val id: String, override val role: LensRole,
    private val format: ConcurrentStillFormat, private val captureId: String?, private val reader: ImageReader,
) : ConcurrentStillLeg {
    private val characteristics = manager.getCameraCharacteristics(id)
    private val device = StillResource<CameraDevice>()
    private val session = StillResource<CameraCaptureSession>()
    private val metadata = CompletableDeferred<TotalCaptureResult>()
    private val image = StillResource<Image>()
    private val deviceClosed = CompletableDeferred<Unit>()
    private var opening = false

    private fun fail(error: Exception) {
        device.fail(error)
        session.fail(error)
        metadata.completeExceptionally(error)
        image.fail(error)
    }

    val configuration = stillConfiguration(listOf(reader.surface), StillCallbacks.executor,
        object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(value: CameraCaptureSession) = session.accept(value)
            override fun onConfigureFailed(value: CameraCaptureSession) {
                value.close()
                fail(IllegalStateException("Camera $id configuration failed"))
            }
        })

    @SuppressLint("MissingPermission") // Camera permission and the exclusive lease belong to the caller.
    override suspend fun open() {
        manager.openCamera(id, StillCallbacks.executor, object : CameraDevice.StateCallback() {
            override fun onOpened(value: CameraDevice) = device.accept(value)
            override fun onDisconnected(value: CameraDevice) {
                value.close(); fail(IllegalStateException("Camera $id disconnected"))
            }
            override fun onError(value: CameraDevice, error: Int) {
                value.close(); fail(IllegalStateException("Camera $id error $error"))
            }
            override fun onClosed(value: CameraDevice) { deviceClosed.complete(Unit) }
        })
        opening = true
        device.await()
    }

    override suspend fun configure() {
        device.await().createCaptureSession(configuration)
        session.await()
    }

    override fun submit() {
        reader.setOnImageAvailableListener({ source ->
            if (image.waiting) source.acquireNextImage()?.let(image::accept)
        }, StillCallbacks.handler)
        val request = checkNotNull(device.value).createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(reader.surface)
            if (format == ConcurrentStillFormat.JPEG_R) set(CaptureRequest.JPEG_ORIENTATION,
                characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION))
        }.build()
        checkNotNull(session.value).captureSingleRequest(request, StillCallbacks.executor, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(s: CameraCaptureSession, req: CaptureRequest, result: TotalCaptureResult) {
                metadata.complete(result)
            }
            override fun onCaptureFailed(s: CameraCaptureSession, req: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                stillCaptureFailed(format, failure.wasImageCaptured(), metadata, image,
                    IllegalStateException("Camera $id capture failed: ${failure.reason}"))
            }
            override fun onCaptureSequenceAborted(s: CameraCaptureSession, sequenceId: Int) {
                fail(IllegalStateException("Camera $id aborted sequence $sequenceId"))
            }
        })
    }

    override suspend fun frame(): ConcurrentStillFrame {
        val frame = image.await()
        val timestamp = frame.timestamp
        val size = ImageSize(frame.width, frame.height)
        val result = if (format == ConcurrentStillFormat.RAW) metadata.await().also {
            check(it.get(CaptureResult.SENSOR_TIMESTAMP) == timestamp) { "Camera $id RAW timestamp mismatch" }
        } else null
        val bytes = withContext(Dispatchers.IO) {
            if (result == null) {
                val buffer = frame.planes.single().buffer
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            } else ByteArrayOutputStream().also { out ->
                DngCreator(characteristics, result).use { creator ->
                    creator.setDescription(if (captureId.isNullOrBlank()) RAW_DESCRIPTION_PREFIX
                        else "$RAW_DESCRIPTION_PREFIX $RAW_CAPTURE_ID_MARKER$captureId")
                    creator.writeImage(out, frame)
                }
            }.toByteArray()
        }
        return ConcurrentStillFrame(role, id, timestamp, size, bytes)
    }

    override fun close() {
        reader.setOnImageAvailableListener(null, null)
        session.close(); device.close(); image.close()
    }

    override val pendingClose get() = deviceClosed.takeIf { opening }
}
