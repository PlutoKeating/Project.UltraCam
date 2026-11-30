package com.ultracam.app.core.storage

import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.VideoPlaybackInspector
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class LedgerState { PARTIAL, READY, PUBLISHED, CORRUPT }

data class LedgerEntry(
    val captureId: String,
    val file: String,
    val capturedAtMillis: Long,
    val hasAudio: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val publishedUri: String? = null,
    val state: LedgerState = LedgerState.PARTIAL,
)

data class StoredRecording(
    val captureId: String,
    val file: File?,
    val capturedAtMillis: Long,
    val hasAudio: Boolean,
    val width: Int,
    val height: Int,
    val publishedUri: String?,
    val state: LedgerState,
)

sealed interface Promotion {
    data class Ready(val file: File, val width: Int, val height: Int) : Promotion
    data class Corrupt(val file: File) : Promotion
}

/**
 * 录像文件的私有事务存储：`partial/` → `ready/` → MediaStore，`corrupt/` 隔离不可播放的输出。
 *
 * 所有状态变更都落在同目录原子 rename 与临时文件原子替换的账本里，进程重启后按账本幂等恢复。
 */
class CaptureFileStore(
    private val root: File,
    private val inspector: VideoPlaybackInspector,
) {
    private val lock = Any()
    private val partialDir = File(root, "partial")
    private val readyDir = File(root, "ready")
    private val corruptDir = File(root, "corrupt")
    private val ledgerFile = File(root, "ledger.json")

    fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording = synchronized(lock) {
        val captureId = "uc_" + UUID.randomUUID().toString().replace("-", "")
        ensureDir(partialDir)
        val file = File(partialDir, "$captureId.mp4")
        val entry = LedgerEntry(
            captureId = captureId,
            file = relative(file),
            capturedAtMillis = capturedAtMillis,
            hasAudio = hasAudio,
            state = LedgerState.PARTIAL,
        )
        mutate { it + entry }
        check(file.createNewFile()) { "partial 文件已存在: ${file.name}" }
        PartialRecording(captureId, file)
    }

    fun finalizeReady(file: File): File = synchronized(lock) {
        val entry = entryOf(file)
        val target = File(readyDir, "${entry.captureId}.mp4")
        check(entry.state == LedgerState.PARTIAL || (entry.state == LedgerState.READY && target.exists())) {
            "录像 ${entry.captureId} 处于 ${entry.state}，不能 finalize"
        }
        ensureDir(readyDir)
        if (file.absolutePath != target.absolutePath && file.exists()) {
            check(file.renameTo(target)) { "无法原子移动到 ready: ${file.name}" }
        }
        check(target.exists()) { "ready 文件缺失: ${target.name}" }
        update(entry.captureId) { it.copy(file = relative(target), state = LedgerState.READY) }
        target
    }

    fun markPublished(file: File, metadata: RecordingMetadata, publishedUri: String) = synchronized(lock) {
        val entry = entryOf(file)
        update(entry.captureId) {
            it.copy(
                file = relative(file),
                width = metadata.width,
                height = metadata.height,
                publishedUri = publishedUri,
                state = LedgerState.PUBLISHED,
            )
        }
    }

    fun markPublishFailed(file: File) = synchronized(lock) {
        val entry = entryOf(file)
        update(entry.captureId) { it.copy(state = LedgerState.READY) }
    }

    /** 账本已写入但文件尚未创建就崩溃：保留记录并如实报 CORRUPT，不静默丢弃。 */
    fun markMissing(file: File) = synchronized(lock) {
        val entry = entryOf(file)
        update(entry.captureId) { it.copy(file = "", state = LedgerState.CORRUPT) }
    }

    /**
     * 账本路径已不存在时按规范目标补齐 rename 之后未落盘的账本。
     * 返回 null 表示确实没有可恢复文件；调用方再走 markMissing。
     */
    fun reconcileMissing(file: File): StoredRecording? = synchronized(lock) {
        val entry = entryOf(file)
        val ready = File(readyDir, "${entry.captureId}.mp4")
        val corrupt = File(corruptDir, "${entry.captureId}.mp4")
        val reconciled = when {
            ready.exists() -> entry.copy(file = relative(ready), state = LedgerState.READY)
            corrupt.exists() -> entry.copy(file = relative(corrupt), state = LedgerState.CORRUPT)
            else -> return@synchronized null
        }
        update(entry.captureId) { reconciled }
        descriptors().first { it.captureId == entry.captureId }
    }

    fun quarantine(file: File): File = synchronized(lock) {
        val entry = entryOf(file)
        val target = File(corruptDir, "${entry.captureId}.mp4")
        ensureDir(corruptDir)
        if (file.absolutePath != target.absolutePath && file.exists()) {
            check(file.renameTo(target)) { "无法原子移动到 corrupt: ${file.name}" }
        }
        check(target.exists()) { "corrupt 文件缺失: ${target.name}" }
        update(entry.captureId) { it.copy(file = relative(target), state = LedgerState.CORRUPT) }
        target
    }

    /** 检查器裁决：可播放则提升到 ready 并记下真实尺寸，否则隔离到 corrupt。 */
    fun inspectAndPromote(file: File): Promotion = synchronized(lock) {
        val entry = entryOf(file)
        check(entry.state == LedgerState.PARTIAL || entry.state == LedgerState.READY) {
            "录像 ${entry.captureId} 处于 ${entry.state}，不能提升"
        }
        val info = inspector.inspect(file)
        if (info == null) {
            Promotion.Corrupt(quarantine(file))
        } else {
            val ready = finalizeReady(file)
            update(entry.captureId) { it.copy(width = info.width, height = info.height) }
            Promotion.Ready(ready, info.width, info.height)
        }
    }

    fun descriptors(): List<StoredRecording> = synchronized(lock) {
        readLedger().map { entry ->
            StoredRecording(
                captureId = entry.captureId,
                file = entry.file.takeIf { it.isNotEmpty() }?.let { File(root, it) },
                capturedAtMillis = entry.capturedAtMillis,
                hasAudio = entry.hasAudio,
                width = entry.width,
                height = entry.height,
                publishedUri = entry.publishedUri,
                state = entry.state,
            )
        }
    }

    private fun entryOf(file: File): LedgerEntry {
        val captureId = file.name.substringBeforeLast('.')
        return readLedger().firstOrNull { it.captureId == captureId }
            ?: throw IllegalArgumentException("未知录像文件: ${file.name}")
    }

    private fun relative(file: File): String = file.toRelativeString(root)

    private fun ensureDir(dir: File) {
        if (!dir.exists()) check(dir.mkdirs()) { "无法创建目录: $dir" }
    }

    private fun readLedger(): List<LedgerEntry> {
        if (!ledgerFile.exists()) return emptyList()
        val entries = JSONObject(ledgerFile.readText()).optJSONArray(KEY_ENTRIES) ?: return emptyList()
        return (0 until entries.length()).map { index ->
            val obj = entries.getJSONObject(index)
            val uri = obj.optString(KEY_PUBLISHED_URI, "")
            LedgerEntry(
                captureId = obj.getString(KEY_CAPTURE_ID),
                file = obj.optString(KEY_FILE, ""),
                capturedAtMillis = obj.optLong(KEY_CAPTURED_AT, 0L),
                hasAudio = obj.optBoolean(KEY_HAS_AUDIO, false),
                width = obj.optInt(KEY_WIDTH, 0),
                height = obj.optInt(KEY_HEIGHT, 0),
                publishedUri = uri.ifEmpty { null },
                state = LedgerState.valueOf(obj.optString(KEY_STATE, LedgerState.PARTIAL.name)),
            )
        }
    }

    private fun mutate(transform: (List<LedgerEntry>) -> List<LedgerEntry>) {
        val array = JSONArray()
        transform(readLedger()).forEach { entry ->
            array.put(
                JSONObject().apply {
                    put(KEY_CAPTURE_ID, entry.captureId)
                    put(KEY_FILE, entry.file)
                    put(KEY_CAPTURED_AT, entry.capturedAtMillis)
                    put(KEY_HAS_AUDIO, entry.hasAudio)
                    put(KEY_WIDTH, entry.width)
                    put(KEY_HEIGHT, entry.height)
                    put(KEY_PUBLISHED_URI, entry.publishedUri ?: JSONObject.NULL)
                    put(KEY_STATE, entry.state.name)
                },
            )
        }
        val tmp = File(root, "$LEDGER_NAME.tmp")
        tmp.writeText(JSONObject().put(KEY_VERSION, 1).put(KEY_ENTRIES, array).toString())
        check(tmp.renameTo(ledgerFile)) { "无法原子替换发布账本" }
    }

    private fun update(captureId: String, transform: (LedgerEntry) -> LedgerEntry) {
        mutate { entries -> entries.map { if (it.captureId == captureId) transform(it) else it } }
    }

    private companion object {
        const val LEDGER_NAME = "ledger.json"
        const val KEY_VERSION = "version"
        const val KEY_ENTRIES = "entries"
        const val KEY_CAPTURE_ID = "captureId"
        const val KEY_FILE = "file"
        const val KEY_CAPTURED_AT = "capturedAtMillis"
        const val KEY_HAS_AUDIO = "hasAudio"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_PUBLISHED_URI = "publishedUri"
        const val KEY_STATE = "state"
    }
}
