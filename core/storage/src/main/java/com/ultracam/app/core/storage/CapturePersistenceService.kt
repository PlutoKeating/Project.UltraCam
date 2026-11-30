package com.ultracam.app.core.storage

import android.net.Uri
import com.ultracam.app.core.camera.RecordingPersistence
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingRecovery
import com.ultracam.app.core.model.RecoveryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** RecordingPersistence 的 core:storage 实现：文件事务交给 CaptureFileStore，入库交给 MediaStoreGallery。 */
class CapturePersistenceService(
    private val fileStore: CaptureFileStore,
    private val gallery: MediaStoreGallery,
) : RecordingPersistence {

    override suspend fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording =
        withContext(Dispatchers.IO) { fileStore.newPartial(capturedAtMillis, hasAudio) }

    override suspend fun finalizeReady(file: File): File =
        withContext(Dispatchers.IO) { fileStore.finalizeReady(file) }

    override suspend fun publishReady(file: File, metadata: RecordingMetadata): Uri =
        withContext(Dispatchers.IO) {
            val uri = gallery.saveVideo(file, metadata)
            fileStore.markPublished(file, metadata, uri.toString())
            uri
        }

    override suspend fun recover(): List<RecordingRecovery> = withContext(Dispatchers.IO) {
        val result = mutableListOf<RecordingRecovery>()
        for (stored in fileStore.descriptors()) {
            val current = if (stored.file != null && !stored.file.exists()) {
                fileStore.reconcileMissing(stored.file) ?: stored
            } else {
                stored
            }
            val file = current.file
            result += when {
                current.state == LedgerState.PUBLISHED ->
                    RecordingRecovery(current.captureId, file, RecoveryState.PUBLISHED)

                file == null || current.state == LedgerState.CORRUPT ->
                    RecordingRecovery(current.captureId, file, RecoveryState.CORRUPT)

                !file.exists() -> {
                    fileStore.markMissing(file)
                    RecordingRecovery(current.captureId, null, RecoveryState.CORRUPT)
                }

                else -> when (val promotion = fileStore.inspectAndPromote(file)) {
                    is Promotion.Corrupt ->
                        RecordingRecovery(current.captureId, promotion.file, RecoveryState.CORRUPT)

                    is Promotion.Ready -> {
                        val metadata = RecordingMetadata(
                            captureId = current.captureId,
                            capturedAtMillis = current.capturedAtMillis,
                            width = promotion.width,
                            height = promotion.height,
                            hasAudio = current.hasAudio,
                        )
                        try {
                            publishReady(promotion.file, metadata)
                            RecordingRecovery(current.captureId, promotion.file, RecoveryState.PUBLISHED)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            fileStore.markPublishFailed(promotion.file)
                            RecordingRecovery(current.captureId, promotion.file, RecoveryState.READY)
                        }
                    }
                }
            }
        }
        result
    }
}
