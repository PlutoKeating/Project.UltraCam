package com.ultracam.app.core.camera

import android.content.Context
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 进程内唯一的 [ProcessCameraProvider] 持有者。
 *
 * CameraX 的 `unbindAll()` 是进程级操作，必须只有一个人拥有 provider；
 * 任何页面切换都要先经过这里再解绑。
 */
class CameraSession(private val context: Context) {

    private val mutex = Mutex()
    private val providerRef = AtomicReference<ProcessCameraProvider?>(null)

    suspend fun provider(): ProcessCameraProvider {
        providerRef.get()?.let { return it }
        return mutex.withLock {
            providerRef.get() ?: loadProvider().also { providerRef.set(it) }
        }
    }

    private suspend fun loadProvider(): ProcessCameraProvider = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        continuation.resume(future.get())
                    } catch (throwable: Throwable) {
                        continuation.resumeWithException(throwable)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }
    }

    fun unbindAll() {
        providerRef.get()?.unbindAll()
    }
}
