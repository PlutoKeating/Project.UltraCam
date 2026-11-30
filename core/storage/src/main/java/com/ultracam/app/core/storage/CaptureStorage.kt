package com.ultracam.app.core.storage

import android.content.Context
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 原图、sidecar 与引用账本的私有存储。
 *
 * 放在 `filesDir/captures/`：不进相册（不污染用户视野），但也不随成片一起被
 * 系统清理，保证「再编辑」永远有原片可用。共享原图由
 * [CaptureReferenceLedger] 记录 `captureId → originalSetId`，另存为只增加引用，
 * 删除时引用计数归零才删除原图目录。
 *
 * [photoMutex] 与 [CapturePersistenceService] 共用：引用变更、发布事务与启动
 * 恢复必须串行，否则恢复可能在 `deleteReference` 减计数的间隙把仍在相册里的
 * 源照片原图当成孤儿删除。
 */
class CaptureStorage internal constructor(private val root: File) {

    constructor(context: Context) : this(File(context.filesDir, CAPTURES_DIR))

    private val store = RoleOriginalStore(root)

    /** 照片发布事务与相册再编辑共用同一份 `captures/`，避免原图写进两个根。 */
    val photoStore = PhotoFileStore(root)

    /** captureId → 原图集合 / 媒体 URI 的引用账本。 */
    val references = CaptureReferenceLedger(File(root, CaptureReferenceLedger.FILE_NAME))

    /** 照片发布、另存为、删除引用与启动恢复共享的互斥锁。 */
    val photoMutex = Mutex()

    private val idLock = Any()
    private var lastStamp: String? = null
    private var stampCounter = 0
    private val issuedIds = mutableSetOf<String>()

    /**
     * 生成 captureId；同一毫秒内重复调用或与已有目录冲突时追加序号。
     *
     * 时间戳本身不保证唯一，而 captureId 是原图目录与发布事务的主键。
     * 快门路径只使用进程内计数 / 已发放集合与目录存在性判重，**不读取引用账本**：
     * 账本 JSON 解析属于启动恢复，不能挂在每次快门上。
     */
    fun newCaptureId(): String = synchronized(idLock) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        if (stamp == lastStamp) stampCounter += 1 else {
            lastStamp = stamp
            stampCounter = 0
        }
        var candidate = idFor(stamp, stampCounter)
        while (issuedIds.contains(candidate) || photoStore.committedDirectory(candidate).exists()) {
            stampCounter += 1
            candidate = idFor(stamp, stampCounter)
        }
        issuedIds += candidate
        candidate
    }

    private fun idFor(stamp: String, counter: Int): String =
        if (counter == 0) "uc_$stamp" else "uc_${stamp}_$counter"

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
     * 源照片可能来自升级前数据或账本丢失，账本里还没有它自己的引用。这里先
     * 补登「源集合 → 源集合」，否则删除新副本时会把仍在相册里的源照片原图
     * 当成零引用孤儿删掉。先登记再发布；发布失败由服务移除新引用。
     */
    suspend fun saveAsNewReference(newCaptureId: String, originalSetId: String) = photoMutex.withLock {
        // 源 capture 自己可能也是共享副本；解析到真正的原图集合。
        val set = references.reference(originalSetId)?.originalSetId ?: originalSetId
        require(newCaptureId != set) { "另存为必须使用新的 captureId" }
        check(store.load(set) != null) { "原图集合不存在：$set" }
        if (references.reference(set) == null) {
            references.record(
                captureId = set,
                originalSetId = set,
                mediaUri = null,
            )
        }
        references.record(
            captureId = newCaptureId,
            originalSetId = set,
            mediaUri = null,
        )
    }

    /**
     * 删除一张照片的引用；原图集合的引用计数归零才删除私有原图。
     *
     * 与发布/恢复共用 [photoMutex]。源照片的引用由 [saveAsNewReference] 或启动
     * 恢复先行登记，因此删除副本不会把仍在相册里的源照片原图当成孤儿。
     */
    suspend fun deleteReference(captureId: String) = photoMutex.withLock {
        val removal = references.remove(captureId)
        val reference = removal.reference
        if (reference == null) {
            // 升级前的照片没有账本记录；只有确实没有其他引用指向这个目录时才删。
            if (references.referencesTo(captureId).isEmpty()) {
                photoStore.deleteCommitted(captureId)
            }
            return@withLock
        }
        val set = reference.originalSetId
        if (set == null) {
            photoStore.deleteCommitted(captureId)
            return@withLock
        }
        // 共享 capture 自己只有一个 sidecar 目录；原图集合可能仍被其他 capture 引用。
        if (set != captureId) photoStore.deleteCommitted(captureId)
        if (removal.remainingForSet == 0) photoStore.deleteCommitted(set)
    }

    fun totalBytes(): Long = store.totalBytes()

    companion object {
        const val CAPTURES_DIR = "captures"
    }
}
