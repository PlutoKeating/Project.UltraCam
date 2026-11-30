package com.ultracam.app.core.storage

import android.net.Uri
import com.ultracam.app.core.camera.RecordingPersistence
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingRecovery
import com.ultracam.app.core.model.RecoveryState
import com.ultracam.app.core.model.RoleOriginals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 录像与照片的持久化实现。
 *
 * 录像事务交给 [CaptureFileStore]，成片入库交给 [MediaStoreGallery]；照片的私有
 * 原图/sidecar 走 [PhotoFileStore]：先暂存，MediaStore 发布成功后才提交。
 */
class CapturePersistenceService(
    private val fileStore: CaptureFileStore,
    private val gallery: MediaStoreGallery,
    private val photoStore: PhotoFileStore,
    private val publisher: PhotoPublisher = gallery,
) : RecordingPersistence, PhotoPersistence {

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

    /**
     * 照片发布事务。
     *
     * 需要保留原图时，先把角色原图与 sidecar 写进 `.staging`，再发布成片：
     * 发布成功提交私有目录，任一步失败删除暂存目录与 pending 行；取消继续向上抛出。
     * 不需要原图时没有可再编辑的私有产物，直接允许 captureId 关联失败。
     */
    override suspend fun savePhoto(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originals: RoleOriginals?,
    ): Uri = withContext(Dispatchers.IO) {
        if (originals == null) {
            return@withContext gallery.savePhoto(
                jpeg = jpeg,
                captureId = captureId,
                sidecar = sidecar,
                requireCaptureId = false,
            )
        }
        val staged = photoStore.stage(captureId, originals, sidecar)
        try {
            // 发布一旦开始就不再接受取消：否则可能已经发布成片却回滚了私有原图，
            // 留下「能看到、不能再编辑」的照片。取消仍会在外层下一个挂起点继续传播。
            return@withContext withContext(NonCancellable) {
                val uri = publisher.publish(jpeg, captureId, sidecar)
                try {
                    photoStore.commit(staged)
                } catch (error: Throwable) {
                    // 成片已经发布但私有原图没能提交：删掉这一行，保持「有照片就一定能再编辑」。
                    runCatching { gallery.delete(uri) }.onFailure { error.addSuppressed(it) }
                    throw error
                }
                uri
            }
        } catch (error: Throwable) {
            rollback(staged, error)
            throw error
        }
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

    private fun rollback(staged: File, error: Throwable) {
        try {
            photoStore.rollback(staged)
        } catch (cleanup: Throwable) {
            error.addSuppressed(cleanup)
        }
    }
}
