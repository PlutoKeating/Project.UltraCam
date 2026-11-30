package com.ultracam.app.core.camera

import android.net.Uri
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingRecovery
import java.io.File

/**
 * 录像落盘端口，由录像消费方（core:camera）定义、core:storage 实现。
 *
 * 状态链：`newPartial` → `finalizeReady` → `publishReady`；任一步崩溃后由 `recover` 幂等补齐。
 */
interface RecordingPersistence {
    suspend fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording

    suspend fun finalizeReady(file: File): File

    suspend fun publishReady(file: File, metadata: RecordingMetadata): Uri

    suspend fun recover(): List<RecordingRecovery>
}
