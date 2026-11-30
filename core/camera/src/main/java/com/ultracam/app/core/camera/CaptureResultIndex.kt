package com.ultracam.app.core.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** 一次采集帧的定位键：相机 ID + `SENSOR_TIMESTAMP` 纳秒。 */
data class CaptureFrameKey(
    val cameraId: String,
    val timestampNanos: Long,
)

/** [CaptureResultIndex.put] 的裁决结果，重复与迟到必须能被调用方诊断。 */
enum class CaptureResultAdmission { STORED, DUPLICATE, LATE }

/**
 * 在超时窗口内没有等到精确匹配的 `SENSOR_TIMESTAMP`。RAW 拍摄必须据此放弃
 * 生成 DNG，而不是退回“最近一次拍摄结果”。
 */
class CaptureResultTimeoutException(
    val cameraId: String,
    val timestampNanos: Long,
    val timeoutMillis: Long,
) : Exception(
    "相机 $cameraId 未在 ${timeoutMillis}ms 内给出 SENSOR_TIMESTAMP=$timestampNanos 的拍摄结果",
)

/**
 * 按 `SENSOR_TIMESTAMP` 保存 `TotalCaptureResult`。
 *
 * Camera2 的 `onCaptureCompleted` 与 `ImageProxy` 回调没有固定先后：结果可能
 * 先到、后到，甚至同一帧的重复回调。索引以 (cameraId, timestamp) 精确定位：
 *
 * - 先到的结果暂存，`await` 立即取走；
 * - 后到的结果直接唤醒等待者；
 * - 重复结果返回 [CaptureResultAdmission.DUPLICATE]，保留第一次的帧；
 * - 超时后才到的结果返回 [CaptureResultAdmission.LATE]，绝不复活已放弃的拍摄。
 *
 * 泛型参数只用于让 JVM 测试不必构造 Android 框架的 `TotalCaptureResult`；
 * 生产代码固定使用 `CaptureResultIndex<TotalCaptureResult>`。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureResultIndex<T : Any>(
    private val capacity: Int = DEFAULT_CAPACITY,
) {

    init {
        require(capacity > 0) { "capacity 必须大于 0" }
    }

    private val lock = Any()
    private val stored = LinkedHashMap<CaptureFrameKey, T>()
    private val waiters = HashMap<CaptureFrameKey, MutableList<CompletableDeferred<T>>>()
    private val delivered = LinkedHashSet<CaptureFrameKey>()
    private val timedOut = LinkedHashSet<CaptureFrameKey>()

    fun put(cameraId: String, timestampNanos: Long, result: T): CaptureResultAdmission {
        val key = CaptureFrameKey(cameraId, timestampNanos)
        var wake: List<CompletableDeferred<T>>? = null
        val admission = synchronized(lock) {
            when {
                key in stored || key in delivered -> CaptureResultAdmission.DUPLICATE
                waiters[key]?.isNotEmpty() == true -> {
                    wake = waiters.remove(key)
                    remember(delivered, key)
                    CaptureResultAdmission.STORED
                }

                key in timedOut -> CaptureResultAdmission.LATE
                else -> {
                    stored[key] = result
                    if (stored.size > capacity) {
                        stored.remove(stored.keys.iterator().next())
                    }
                    CaptureResultAdmission.STORED
                }
            }
        }
        wake?.forEach { deferred -> deferred.complete(result) }
        return admission
    }

    suspend fun await(cameraId: String, timestampNanos: Long, timeoutMillis: Long): T {
        val key = CaptureFrameKey(cameraId, timestampNanos)
        val deferred = CompletableDeferred<T>()
        var ready: T? = null
        synchronized(lock) {
            val storedResult = stored.remove(key)
            if (storedResult != null) {
                ready = storedResult
                remember(delivered, key)
            } else {
                waiters.getOrPut(key) { mutableListOf() }.add(deferred)
            }
        }
        ready?.let { return it }

        return try {
            withTimeout(timeoutMillis) { deferred.await() }
        } catch (error: TimeoutCancellationException) {
            val completedOnDeadline = synchronized(lock) {
                removeWaiterLocked(key, deferred)
                if (deferred.isCompleted) {
                    deferred.getCompleted()
                } else {
                    if (key !in delivered) remember(timedOut, key)
                    null
                }
            }
            completedOnDeadline?.let { return it }
            throw CaptureResultTimeoutException(cameraId, timestampNanos, timeoutMillis)
        } finally {
            // 取消或正常结束后都不能留下悬挂等待者；移除是幂等的。
            synchronized(lock) { removeWaiterLocked(key, deferred) }
        }
    }

    /** 当前仍在等待的帧，用于超时/取消后的诊断。 */
    fun pendingKeys(): List<CaptureFrameKey> = synchronized(lock) { waiters.keys.toList() }

    /** 已暂存但尚未被 `await` 取走的帧。 */
    fun storedKeys(): List<CaptureFrameKey> = synchronized(lock) { stored.keys.toList() }

    fun clear() = synchronized(lock) {
        stored.clear()
        waiters.clear()
        delivered.clear()
        timedOut.clear()
    }

    /** 返回 `true` 表示该 key 已经没有等待者。 */
    private fun removeWaiterLocked(key: CaptureFrameKey, deferred: CompletableDeferred<T>): Boolean {
        val pending = waiters[key] ?: return true
        pending.remove(deferred)
        if (pending.isEmpty()) {
            waiters.remove(key)
            return true
        }
        return false
    }

    private fun remember(set: LinkedHashSet<CaptureFrameKey>, key: CaptureFrameKey) {
        set.add(key)
        while (set.size > capacity) {
            set.remove(set.iterator().next())
        }
    }

    private companion object {
        const val DEFAULT_CAPACITY = 32
    }
}
