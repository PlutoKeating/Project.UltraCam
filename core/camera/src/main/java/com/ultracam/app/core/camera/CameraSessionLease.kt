package com.ultracam.app.core.camera

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 进程级相机租约：全部 bind/unbind 串行进入，杜绝并发 `unbindAll()`。
 *
 * CameraX 调用本身由 [CameraSession.withLease] 限定在主线程；这里只负责互斥。
 */
internal class CameraSessionLease {
    private val mutex = Mutex()

    suspend fun <T> withLease(block: suspend () -> T): T = mutex.withLock { block() }
}
