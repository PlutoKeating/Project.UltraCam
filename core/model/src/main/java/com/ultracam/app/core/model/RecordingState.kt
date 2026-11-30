package com.ultracam.app.core.model

import java.io.File

/** 录像生命周期阶段。FINALIZING 覆盖 CameraX Finalize 与持久化两个阶段。 */
enum class RecordingPhase { IDLE, STARTING, RECORDING, FINALIZING, SAVED, FAILED }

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
)
