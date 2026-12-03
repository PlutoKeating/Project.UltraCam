package com.ultracam.app.core.camera

import java.io.File

/** CameraX 录制事件映射出的唯一信号源；不携带 Android 类型，便于纯 JVM 测试。 */
sealed interface RecordingSignal {
    data object Started : RecordingSignal
    data class Status(val elapsedNanos: Long) : RecordingSignal
    /** 双摄画面处理器已失败；CameraX 仍必须发送真实 [Finalized] 才能结束会话。 */
    data object ProcessingFailed : RecordingSignal
    data class Finalized(
        val file: File,
        val errorCode: Int,
        val processingFailed: Boolean = false,
    ) : RecordingSignal
}

internal fun recordingFinalizedSignal(
    file: File,
    errorCode: Int,
    processingFailureOrNull: () -> Throwable?,
): RecordingSignal.Finalized = RecordingSignal.Finalized(
    file = file,
    errorCode = errorCode,
    processingFailed = processingFailureOrNull() != null,
)
