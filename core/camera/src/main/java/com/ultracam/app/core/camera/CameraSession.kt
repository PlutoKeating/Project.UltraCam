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
 * 任何页面切换都要先经过这里再解绑。租约串行化全部 bind/unbind，
 * 真正的 CameraX 调用只在主线程执行。
 */
class CameraSession(private val context: Context) {

    private val lease = CameraSessionLease()
    private val providerMutex = Mutex()
    private val providerRef = AtomicReference<ProcessCameraProvider?>(null)

    /** 串行租约；块内可以安全地再次调用 [provider]，不会被 provider 初始化锁挡住。 */
    suspend fun <T> withLease(block: suspend () -> T): T = lease.withLease {
        withContext(Dispatchers.Main) {
            awaitStillClose()
            block()
        }
    }

    suspend fun provider(): ProcessCameraProvider {
        providerRef.get()?.let { return it }
        return providerMutex.withLock {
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
