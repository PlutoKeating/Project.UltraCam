package com.ultracam.app.core.storage

import android.content.Context
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 原图、sidecar 与引用账本的私有存储。
 *
 * 放在 `filesDir/captures/`：不进相册（不污染用户视野），但也不随成片一起被
 * 系统清理，保证「再编辑」永远有原片可用。共享原图由
 * [CaptureReferenceLedger] 记录 `captureId → originalSetId`，另存为只增加引用，
 * 删除时引用计数归零才删除原图目录。
 */
class CaptureStorage internal constructor(private val root: File) {

    constructor(context: Context) : this(File(context.filesDir, CAPTURES_DIR))

    private val store = RoleOriginalStore(root)

    /** 照片发布事务与相册再编辑共用同一份 `captures/`，避免原图写进两个根。 */
    val photoStore = PhotoFileStore(root)

    /** captureId → 原图集合 / 媒体 URI 的引用账本。 */
    val references = CaptureReferenceLedger(File(root, CaptureReferenceLedger.FILE_NAME))

    private val idLock = Any()
    private var lastStamp: String? = null
    private var stampCounter = 0

    /**
     * 生成 captureId；同一毫秒内重复调用或与已有目录/引用冲突时追加序号。
     *
     * 时间戳本身不保证唯一，而 captureId 是原图目录与发布事务的主键，
     * 冲突会触发「拒绝覆盖已提交原图」并丢掉刚拍的照片。
     */
    fun newCaptureId(): String = synchronized(idLock) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        if (stamp == lastStamp) stampCounter += 1 else {
            lastStamp = stamp
            stampCounter = 0
        }
        var candidate = if (stampCounter == 0) "uc_$stamp" else "uc_${stamp}_$stampCounter"
        while (photoStore.committedDirectory(candidate).exists() || referenced(candidate)) {
            stampCounter += 1
            candidate = "uc_${stamp}_$stampCounter"
        }
        candidate
    }

    /** 账本损坏时按目录是否存在判重；启动恢复会隔离并重建账本。 */
    private fun referenced(captureId: String): Boolean = try {
        references.reference(captureId) != null
    } catch (error: CaptureLedgerException) {
        false
    }

    /** 一个 capture 实际使用的原图集合；没有引用记录时回退到同名目录（升级前数据）。 */
    fun originalSetOf(captureId: String): String? = try {
        references.reference(captureId)?.originalSetId
    } catch (error: CaptureLedgerException) {
        // 账本损坏时启动恢复会隔离并重建；界面读取先退回同名目录，避免详情页直接崩溃。
        null
    }

    fun loadOriginals(captureId: String): RoleOriginals? =
        store.load(originalSetOf(captureId) ?: captureId)

    fun loadSidecar(captureId: String): CaptureSidecar? {
        photoStore.loadSidecar(captureId)?.let { return it }
        val set = originalSetOf(captureId) ?: captureId
        if (set == captureId) return null
        return photoStore.loadSidecar(set)
    }

    /**
     * 另存为：把新 captureId 引用到同一份原图集合，不复制文件。
     *
     * 先登记引用再发布成片：发布失败时服务会移除这条引用；即使进程在两步之间
     * 崩溃，恢复扫描也只会丢弃没有媒体行的引用，不会删除仍被源照片使用的原图。
     */
    fun saveAsNewReference(newCaptureId: String, originalSetId: String) {
        require(newCaptureId != originalSetId) { "另存为必须使用新的 captureId" }
        check(store.load(originalSetId) != null) { "原图集合不存在：$originalSetId" }
        references.record(
            captureId = newCaptureId,
            originalSetId = originalSetId,
            mediaUri = null,
        )
    }

    /**
     * 删除一张照片的引用；原图集合的引用计数归零才删除私有原图。
     *
     * 先删 MediaStore 行还是先减引用都可以：恢复扫描会把「账本有、媒体没了」
     * 的引用清掉，也会把「媒体在、账本没补上」的引用补回来。
     */
    fun deleteReference(captureId: String) {
        synchronized(idLock) {
            val removal = references.remove(captureId)
            val reference = removal.reference
            if (reference == null) {
                // 升级前的照片没有账本记录；只有确实没有其他引用指向这个目录时才删。
                if (references.referencesTo(captureId).isEmpty()) {
                    photoStore.deleteCommitted(captureId)
                }
                return
            }
            val set = reference.originalSetId
            if (set == null) {
                photoStore.deleteCommitted(captureId)
                return
            }
            // 共享 capture 自己只有一个 sidecar 目录；原图集合可能仍被其他 capture 引用。
            if (set != captureId) photoStore.deleteCommitted(captureId)
            if (removal.remainingForSet == 0) photoStore.deleteCommitted(set)
        }
    }

    fun totalBytes(): Long = store.totalBytes()

    companion object {
        const val CAPTURES_DIR = "captures"
    }
}
