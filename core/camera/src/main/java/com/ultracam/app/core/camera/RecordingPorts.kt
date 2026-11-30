package com.ultracam.app.core.camera

import androidx.lifecycle.LifecycleOwner
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import java.io.File
import kotlinx.coroutines.flow.Flow

/**
 * 录像协调者用到的最小相机端口。把具体的 CameraController 藏在接口后，
 * 终态编排就能在 JVM 上用假实现驱动，无需相机或 Android 运行时。
 */
interface RecordingCameraPort {
    suspend fun openVideo(
        owner: LifecycleOwner,
        pair: ConcurrentPair?,
        layout: CompositeLayout,
    ): Boolean

    fun startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal>

    suspend fun stopRecording()

    suspend fun release()
}

/** 录像 wake lock 的最小端口，便于验证终态一定释放锁。 */
interface RecordingWakeLockPort {
    fun acquire()

    fun release()
}
