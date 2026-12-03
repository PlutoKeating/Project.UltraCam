package com.ultracam.app.core.model

import java.io.File

/** 录像生命周期阶段。FINALIZING 覆盖 CameraX Finalize 与持久化两个阶段。 */
enum class RecordingPhase { IDLE, STARTING, RECORDING, FINALIZING, SAVED, FAILED }

/**
 * 录像失败的类型化原因。`error` 字符串只用于日志与诊断；
 * 界面必须按这里的类型选择本地化文案，不能显示原始文本。
 */
sealed interface RecordingFailure {
    /** CameraX Finalize 以非 0 错误码结束。 */
    data class Camera(val errorCode: Int) : RecordingFailure

    /** 双摄视频画面处理器失败；CameraX 的真实 Finalize 可能仍返回成功。 */
    data object Processing : RecordingFailure

    /** 等待 Finalize 超时，`.partial` 已保留。 */
    data object FinalizeTimeout : RecordingFailure

    /** 持久化或启动录制失败；可恢复片段按状态机规则保留。 */
    data object Persistence : RecordingFailure
}

/**
 * 进程内唯一的可观测录像状态。
 *
 * `outputFile` 在 STARTING/FINALIZING/FAILED 指向可恢复的 `.partial`，
 * SAVED 指向已保留的 `.ready`；FAILED 绝不把路径清空，以便恢复扫描接手。
 */
data class RecordingState(
    val phase: RecordingPhase,
    val elapsedNanos: Long,
    val outputFile: File?,
    val error: String?,
    /** FAILED 时为类型化原因，供界面按 locale 选择文案；其他阶段为 null。 */
    val failure: RecordingFailure? = null,
)
