package com.ultracam.app.core.camera

import android.content.Context
import android.os.PowerManager

/**
 * 录像期间的 PARTIAL_WAKE_LOCK：从开始录制一直持有到 Finalize 与持久化结束。
 * 非引用计数 + 幂等 acquire/release，终态释放一次即可，锁屏不会让 CPU 睡过去。
 */
class RecordingWakeLock(context: Context) : RecordingWakeLockPort {

    private val lock = (context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG)
        .apply { setReferenceCounted(false) }

    override fun acquire() {
        // 四小时兜底超时只防进程被杀后遗漏释放，正常终态会立刻 release()。
        if (!lock.isHeld) lock.acquire(MAX_RECORDING_MS)
    }

    override fun release() {
        if (lock.isHeld) lock.release()
    }

    private companion object {
        const val TAG = "UltraCam:Recording"
        const val MAX_RECORDING_MS = 4L * 60L * 60L * 1_000L
    }
}
