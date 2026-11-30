package com.ultracam.app.core.camera

import java.io.File

/** CameraX 录制事件映射出的唯一信号源；不携带 Android 类型，便于纯 JVM 测试。 */
sealed interface RecordingSignal {
    data object Started : RecordingSignal
    data class Status(val elapsedNanos: Long) : RecordingSignal
    data class Finalized(val file: File, val errorCode: Int) : RecordingSignal
}
