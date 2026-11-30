package com.ultracam.app.core.storage

import android.net.Uri
import com.ultracam.app.core.camera.RecordingPersistence
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingRecovery
import com.ultracam.app.core.model.RecoveryState
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 启动恢复对一张照片做过的实际修复动作。 */
enum class CaptureRecoveryAction {
    /** 媒体已发布、私有原图还在 staged：补提交并补账本。 */
    COMMITTED_STAGING,

    /** 没有对应媒体行的 staged 事务：回滚。 */
    ROLLED_BACK_STAGING,

    /** 崩溃残留的 UltraCam pending 行：删除。 */
    DELETED_PENDING_MEDIA,

    /** 已发布照片缺少账本记录：补上。 */
    REPAIRED_LEDGER,

    /** 账本引用的媒体或原图已不存在：移除引用。 */
    DROPPED_REFERENCE,

    /** 没有任何引用指向的原图目录：删除。 */
    DELETED_ORPHAN_ORIGINALS,

    /** 原图文件损坏：整体移入 `.corrupt` 供诊断。 */
    QUARANTINED_ORIGINALS,

    /** sidecar 无法解析；原图保留，报告供诊断。 */
    CORRUPT_SIDECAR,

    /** 账本本身损坏：已隔离并重建常规引用。 */
    CORRUPT_LEDGER,

    /** 单条恢复动作失败；报告继续处理其他条目，不中断整轮恢复。 */
    RECOVERY_FAILED,
}

data class CaptureRecovery(
    val action: CaptureRecoveryAction,
    val captureId: String? = null,
    val originalSetId: String? = null,
    val detail: String? = null,
)

/**
 * 一次启动恢复的结果。
 *
 * [entries] 同时包含状态变更和诊断信息（例如损坏 sidecar）。诊断条目在后续
 * 启动中可能重复出现，因此幂等性以 [hasMutations] 为准：第二次恢复应为
 * `hasMutations == false`，且文件字节不变；不能仅用 [isEmpty] 判断。
 */
data class CaptureRecoveryReport(
    val entries: List<CaptureRecovery> = emptyList(),
    val ledgerCorrupt: Boolean = false,
) {
    val isEmpty: Boolean get() = entries.isEmpty() && !ledgerCorrupt

    /** 本轮是否真的改变过文件或账本；诊断-only 条目不算变更。 */
    val hasMutations: Boolean get() = entries.any { it.action in MUTATING_ACTIONS }

    fun count(action: CaptureRecoveryAction): Int = entries.count { it.action == action }

    private companion object {
        val MUTATING_ACTIONS = setOf(
            CaptureRecoveryAction.COMMITTED_STAGING,
            CaptureRecoveryAction.ROLLED_BACK_STAGING,
            CaptureRecoveryAction.DELETED_PENDING_MEDIA,
            CaptureRecoveryAction.REPAIRED_LEDGER,
            CaptureRecoveryAction.DROPPED_REFERENCE,
            CaptureRecoveryAction.DELETED_ORPHAN_ORIGINALS,
            CaptureRecoveryAction.QUARANTINED_ORIGINALS,
            CaptureRecoveryAction.CORRUPT_LEDGER,
        )
    }
}

/**
 * 录像与照片的持久化实现。
 *
 * 录像事务交给 [CaptureFileStore]，成片入库交给 [MediaStoreGallery]；照片的私有
 * 原图/sidecar 走 [PhotoFileStore]：先暂存，MediaStore 发布成功后才提交。
 * 照片发布、另存为与启动恢复共用同一把锁，恢复不会把正在发布的事务当成孤儿。
 */
class CapturePersistenceService(
    private val fileStore: CaptureFileStore,
    private val gallery: MediaStoreGallery,
    private val photoStore: PhotoFileStore,
    private val references: CaptureReferenceLedger =
        CaptureReferenceLedger(File(photoStore.root, CaptureReferenceLedger.FILE_NAME)),
    private val publisher: PhotoPublisher = gallery,
    /** 与 [CaptureStorage.photoMutex] 共用，保证发布/删除/恢复不会交叉。 */
    private val photoLock: Mutex = Mutex(),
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
     * 发布成功提交私有目录并补账本，任一步失败删除暂存目录、已发布行与账本；
     * 取消继续向上抛出。不需要原图时没有可再编辑的私有产物，直接允许
     * captureId 关联失败。
     */
    override suspend fun savePhoto(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originals: RoleOriginals?,
    ): Uri = photoLock.withLock {
        withContext(Dispatchers.IO) {
            if (originals == null) {
                return@withContext saveWithoutOriginals(jpeg, captureId, sidecar)
            }
            val staged = photoStore.stage(captureId, originals, sidecar)
            try {
                // 发布一旦开始就不再接受取消：否则可能已经发布成片却回滚了私有原图，
                // 留下「能看到、不能再编辑」的照片。取消仍会在外层下一个挂起点继续传播。
                withContext(NonCancellable) {
                    publishAndCommit(staged, jpeg, captureId, sidecar, originalSetId = captureId)
                }
            } catch (error: Throwable) {
                rollback(staged, error)
                throw error
            }
        }
    }

    /**
     * 另存为：把新 captureId 引用到同一份原图集合。
     *
     * 只发布新的处理版与它自己的 sidecar，不复制原图。调用方应先用
     * [CaptureStorage.saveAsNewReference] 登记引用，这样媒体行发布前崩溃时
     * 恢复扫描只会丢弃空引用，不会删掉仍被源照片使用的原图。
     */
    override suspend fun saveAsNew(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originalSetId: String,
    ): Uri = photoLock.withLock {
        withContext(Dispatchers.IO) {
            var staged: File? = null
            try {
                check(photoStore.hasOriginals(photoStore.committedDirectory(originalSetId))) {
                    "原图集合不存在：$originalSetId"
                }
                staged = photoStore.stageMetadata(captureId, sidecar)
                withContext(NonCancellable) {
                    publishAndCommit(staged, jpeg, captureId, sidecar, originalSetId)
                }
            } catch (error: Throwable) {
                staged?.let { rollback(it, error) }
                dropUnpublishedReference(captureId, error)
                throw error
            }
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

    /**
     * 启动恢复：对齐 staging、MediaStore pending/published 与引用账本。
     *
     * 恢复幂等，只触碰 UltraCam 自己的私有一集与 `Pictures/UltraCam` /
     * `DCIM/UltraCam` 的 UltraCam 行；共享原图引用计数归零前绝不删除，
     * 损坏的原图整体移入 `.corrupt`，绝不静默删除。
     */
    suspend fun recoverCaptures(): CaptureRecoveryReport = photoLock.withLock {
        withContext(Dispatchers.IO) { recoverCapturesLocked() }
    }

    private suspend fun saveWithoutOriginals(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
    ): Uri {
        val uri = publisher.publish(
            jpeg = jpeg,
            captureId = captureId,
            sidecar = sidecar,
            requireCaptureId = false,
        )
        // 没有私有原图时，账本只是可选的删除索引；写不进去也不能丢掉照片。
        try {
            references.record(captureId, null, uri.toString())
        } catch (error: IOException) {
            // 见上：成片优先；删除时仍可通过 EXIF 解析 captureId。
        } catch (error: CaptureLedgerException) {
            // 账本损坏由启动恢复隔离；没有私有原图，照片本身不受影响。
        }
        return uri
    }

    private suspend fun publishAndCommit(
        staged: File,
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originalSetId: String,
    ): Uri {
        val uri = publisher.publish(jpeg, captureId, sidecar, requireCaptureId = true)
        try {
            photoStore.commit(staged)
        } catch (error: Throwable) {
            // 提交失败可能只是因为同名目录已存在（旧照片的原图）。绝不能删掉它：
            // 只回滚本次新发布的媒体行，旧原图必须原样保留。
            runCatching { gallery.delete(uri) }.onFailure { error.addSuppressed(it) }
            throw error
        }
        try {
            references.record(captureId, originalSetId, uri.toString())
            return uri
        } catch (error: Throwable) {
            if (originalSetId == captureId) {
                // 普通拍摄的原图目录与 captureId 同名，即使账本没写成也能由
                // 启动恢复按「已发布 + 同名原图目录」补回来；不能因此丢掉照片。
                return uri
            }
            // 另存为必须依赖账本才能找到共享原图；写不进去就回滚这一行，
            // 避免产生「能看到、但再编辑指向错误目录」的照片。
            runCatching { gallery.delete(uri) }.onFailure { error.addSuppressed(it) }
            runCatching { photoStore.deleteCommitted(captureId) }.onFailure { error.addSuppressed(it) }
            throw error
        }
    }

    private fun dropUnpublishedReference(captureId: String, error: Throwable) {
        val reference = runCatching { references.reference(captureId) }.getOrNull() ?: return
        if (reference.mediaUri != null) return
        try {
            references.remove(captureId)
        } catch (cleanup: Throwable) {
            error.addSuppressed(cleanup)
        }
    }

    private suspend fun recoverCapturesLocked(): CaptureRecoveryReport {
        val report = mutableListOf<CaptureRecovery>()

        fun failure(captureId: String?, detail: String) {
            report += CaptureRecovery(
                action = CaptureRecoveryAction.RECOVERY_FAILED,
                captureId = captureId,
                detail = detail,
            )
        }

        // 1. 崩溃残留的 pending 行：只删 UltraCam 两个目录里的行。
        val pending = try {
            gallery.pendingUltraCamImages()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failure(null, "扫描 pending 失败：${error.message}")
            emptyList()
        }
        for (uri in pending) {
            try {
                val captureId = try {
                    gallery.captureIdOf(uri)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    null
                }
                val deleted = gallery.delete(uri)
                if (deleted > 0) {
                    report += CaptureRecovery(
                        action = CaptureRecoveryAction.DELETED_PENDING_MEDIA,
                        captureId = captureId,
                        detail = uri.toString(),
                    )
                } else {
                    failure(captureId, "pending 行删除未生效：$uri")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure(null, "删除 pending 行失败：$uri：${error.message}")
            }
        }

        // 2. 账本损坏时先隔离并重建常规引用；本轮不删除任何原图目录。
        var ledgerCorrupt = false
        val ledger = try {
            references.references()
        } catch (error: CaptureLedgerException) {
            ledgerCorrupt = true
            val quarantined = try {
                references.quarantineCorrupt()
            } catch (cleanup: CancellationException) {
                throw cleanup
            } catch (cleanup: Throwable) {
                failure(null, "隔离损坏账本失败：${cleanup.message}")
                null
            }
            report += CaptureRecovery(
                action = CaptureRecoveryAction.CORRUPT_LEDGER,
                detail = quarantined?.name,
            )
            emptyList()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failure(null, "读取引用账本失败：${error.message}")
            return CaptureRecoveryReport(report)
        }

        // 账本已记录媒体 URI 的照片无需再逐行读 EXIF；只有升级前/未补账本的行才回退。
        val knownCaptureIds = ledger.mapNotNull { reference ->
            reference.mediaUri?.let { it to reference.captureId }
        }.toMap()
        val published = try {
            gallery.publishedPhotos(knownCaptureIds).associateBy { it.captureId }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failure(null, "扫描已发布照片失败：${error.message}")
            return CaptureRecoveryReport(report, ledgerCorrupt)
        }

        // 3. staging：已发布则补提交，否则回滚。单条失败只报告，不中断整轮。
        for (staged in photoStore.stagingDirectories()) {
            val captureId = staged.name
            try {
                val media = published[captureId]
                val committed = photoStore.committedDirectory(captureId)
                if (media != null && !committed.exists()) {
                    photoStore.commit(staged)
                    val knownSet = ledger.firstOrNull { it.captureId == captureId }?.originalSetId
                    val set = when {
                        photoStore.hasOriginalFiles(committed) -> captureId
                        knownSet != null -> knownSet
                        else -> null
                    }
                    if (set != null) {
                        references.record(captureId, set, media.uri.toString())
                    }
                    report += CaptureRecovery(
                        action = CaptureRecoveryAction.COMMITTED_STAGING,
                        captureId = captureId,
                        originalSetId = set,
                    )
                } else {
                    photoStore.rollback(staged)
                    report += CaptureRecovery(
                        action = CaptureRecoveryAction.ROLLED_BACK_STAGING,
                        captureId = captureId,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // 保留 staged 供下次启动重试；不报告成功。
                failure(captureId, "提交/回滚暂存失败：${error.message}")
            }
        }

        if (ledgerCorrupt) {
            // 只重建「媒体行 + 同名原图目录」的常规引用，避免下次把正常照片当孤儿。
            for (media in published.values) {
                try {
                    val directory = photoStore.committedDirectory(media.captureId)
                    if (photoStore.hasOriginals(directory)) {
                        references.record(media.captureId, media.captureId, media.uri.toString())
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    failure(media.captureId, "重建引用失败：${error.message}")
                }
            }
            return CaptureRecoveryReport(report, ledgerCorrupt = true)
        }

        // 4. 先隔离损坏的原图目录：账本清理绝不能把「有字节但不可读」的原图当孤儿删掉。
        val protectedOrphans = mutableSetOf<String>()
        for (directory in photoStore.committedDirectories()) {
            if (!photoStore.hasOriginalFiles(directory)) continue
            if (photoStore.hasOriginals(directory)) continue
            val captureId = directory.name
            try {
                val quarantined = photoStore.quarantineCommitted(directory)
                for (reference in references.referencesTo(captureId)) {
                    references.remove(reference.captureId)
                    if (reference.captureId != captureId) {
                        photoStore.deleteCommitted(reference.captureId)
                    }
                }
                report += CaptureRecovery(
                    action = CaptureRecoveryAction.QUARANTINED_ORIGINALS,
                    captureId = captureId,
                    originalSetId = captureId,
                    detail = quarantined.name,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // 隔离失败时保留现场，后续账本清理不得删除这份损坏数据。
                protectedOrphans += captureId
                failure(captureId, "隔离损坏原图失败：${error.message}")
            }
        }

        // 5. 已发布照片缺少账本：必须先补引用，再释放「媒体已删」的引用。
        //    否则旧账本里只有副本引用时，会先把仍在相册的源照片原图删掉。
        for (media in published.values) {
            try {
                if (references.reference(media.captureId) != null) continue
                val directory = photoStore.committedDirectory(media.captureId)
                if (photoStore.hasOriginals(directory)) {
                    references.record(media.captureId, media.captureId, media.uri.toString())
                    report += CaptureRecovery(
                        action = CaptureRecoveryAction.REPAIRED_LEDGER,
                        captureId = media.captureId,
                        originalSetId = media.captureId,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure(media.captureId, "补账本失败：${error.message}")
            }
        }

        // 6. 账本 → 媒体：媒体已删的引用要释放；计数归零才删原图。
        for (reference in ledger) {
            try {
                if (references.reference(reference.captureId) == null) continue
                val media = published[reference.captureId]
                if (media == null) {
                    val removal = references.remove(reference.captureId)
                    if (reference.originalSetId != null && reference.originalSetId != reference.captureId) {
                        photoStore.deleteCommitted(reference.captureId)
                    }
                    if (removal.remainingForSet == 0 && reference.originalSetId != null) {
                        if (reference.originalSetId in protectedOrphans) {
                            report += CaptureRecovery(
                                action = CaptureRecoveryAction.DROPPED_REFERENCE,
                                captureId = reference.captureId,
                                originalSetId = reference.originalSetId,
                                detail = "隔离失败，保留损坏原图",
                            )
                        } else {
                            photoStore.deleteCommitted(reference.originalSetId)
                            report += CaptureRecovery(
                                action = CaptureRecoveryAction.DELETED_ORPHAN_ORIGINALS,
                                captureId = reference.captureId,
                                originalSetId = reference.originalSetId,
                            )
                        }
                    } else {
                        report += CaptureRecovery(
                            action = CaptureRecoveryAction.DROPPED_REFERENCE,
                            captureId = reference.captureId,
                            originalSetId = reference.originalSetId,
                        )
                    }
                    continue
                }
                val set = reference.originalSetId
                if (set == null) {
                    if (reference.mediaUri != media.uri.toString()) {
                        references.linkMedia(reference.captureId, media.uri.toString())
                    }
                    continue
                }
                val directory = photoStore.committedDirectory(set)
                if (!photoStore.hasOriginalFiles(directory)) {
                    references.remove(reference.captureId)
                    if (set != reference.captureId) photoStore.deleteCommitted(reference.captureId)
                    report += CaptureRecovery(
                        action = CaptureRecoveryAction.DROPPED_REFERENCE,
                        captureId = reference.captureId,
                        originalSetId = set,
                        detail = "原图目录不存在",
                    )
                    continue
                }
                if (reference.mediaUri != media.uri.toString()) {
                    references.linkMedia(reference.captureId, media.uri.toString())
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure(reference.captureId, "释放引用失败：${error.message}")
            }
        }

        // 7. 扫描私有目录：清理无引用孤儿，报告损坏的 sidecar。
        for (directory in photoStore.committedDirectories()) {
            val captureId = directory.name
            try {
                if (photoStore.hasOriginalFiles(directory)) {
                    // 损坏原图已在第 4 步隔离；这里只会看到可用原图。
                    if (!photoStore.hasOriginals(directory)) continue
                    if (references.referencesTo(captureId).isEmpty()) {
                        photoStore.deleteCommitted(captureId)
                        report += CaptureRecovery(
                            action = CaptureRecoveryAction.DELETED_ORPHAN_ORIGINALS,
                            captureId = captureId,
                            originalSetId = captureId,
                        )
                    } else if (photoStore.sidecarCorruption(captureId)) {
                        report += CaptureRecovery(
                            action = CaptureRecoveryAction.CORRUPT_SIDECAR,
                            captureId = captureId,
                            originalSetId = captureId,
                        )
                    }
                } else {
                    // 只有 sidecar 的目录属于共享 capture。媒体仍在时保留，
                    // 即使账本丢失也不删除用户的再编辑设置。
                    if (references.reference(captureId) == null && published[captureId] == null) {
                        photoStore.deleteCommitted(captureId)
                        report += CaptureRecovery(
                            action = CaptureRecoveryAction.DELETED_ORPHAN_ORIGINALS,
                            captureId = captureId,
                        )
                    } else if (photoStore.sidecarCorruption(captureId)) {
                        report += CaptureRecovery(
                            action = CaptureRecoveryAction.CORRUPT_SIDECAR,
                            captureId = captureId,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure(captureId, "清理私有目录失败：${error.message}")
            }
        }

        return CaptureRecoveryReport(report)
    }

    private fun rollback(staged: File, error: Throwable) {
        try {
            photoStore.rollback(staged)
        } catch (cleanup: Throwable) {
            error.addSuppressed(cleanup)
        }
    }
}
