package com.ultracam.app.core.model

import java.io.File

/** 录像成片的元数据；尺寸在发布或恢复扫描时由检查器给出。 */
data class RecordingMetadata(
    val captureId: String,
    val capturedAtMillis: Long,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
)

/** 尚未 Finalize 的录像输出，位于应用私有 `.partial` 路径。 */
data class PartialRecording(
    val captureId: String,
    val file: File,
)

enum class RecoveryState { PUBLISHED, READY, CORRUPT }

/** 启动恢复的单条结果；PUBLISHED/READY 的 file 为保留的本地副本，CORRUPT 指向隔离文件。 */
data class RecordingRecovery(
    val captureId: String,
    val file: File?,
    val state: RecoveryState,
)

data class VideoPlaybackInfo(
    val width: Int,
    val height: Int,
)

/** 纯 JVM 接口：返回 null 表示文件不可播放，必须隔离为 `.corrupt`。 */
interface VideoPlaybackInspector {
    fun inspect(file: File): VideoPlaybackInfo?
}
