package com.ultracam.app.core.camera

import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Shot
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine

internal object CaptureByteCopier {
    fun copy(buffer: ByteBuffer): ByteArray = ByteArray(buffer.remaining()).also { buffer.get(it) }
}

internal suspend fun awaitCaptureShot(
    role: LensRole,
    executor: Executor,
    takePicture: (Executor, ImageCapture.OnImageCapturedCallback) -> Unit,
): Shot = suspendCancellableCoroutine { continuation ->
    takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            // CameraX owns scheduling; this callback owns the proxy even if the caller has gone away.
            val shot = try {
                image.use {
                    if (!continuation.isActive) return
                    Shot(CaptureByteCopier.copy(it.planes[0].buffer), ImageSize(it.width, it.height), role)
                }
            } catch (error: CancellationException) {
                continuation.cancel(error)
                return
            } catch (error: Throwable) {
                continuation.resumeWithException(CaptureFailure("读取图像失败：${error.message}", error, recoverable = true))
                return
            }
            continuation.resume(shot)
        }

        override fun onError(exception: ImageCaptureException) {
            if (continuation.isActive) continuation.resumeWithException(
                CaptureFailure("拍照失败（${exception.imageCaptureError}）：${exception.message}", exception, recoverable = true),
            )
        }
    })
}
