package com.ultracam.app.core.storage

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 一条照片引用：`captureId` 指向可再编辑的原图集合与对应的媒体行。
 *
 * `originalSetId` 为 null 表示拍摄时没有保留原图；多个 captureId 可以指向
 * 同一个 originalSetId（另存为复用原图，不复制文件）。
 */
data class CaptureReference(
    val captureId: String,
    val originalSetId: String?,
    val mediaUri: String?,
    val capturedAtMillis: Long,
)

/** 一次删除的结果：被移除的引用，以及同一原图集合剩下的引用数。 */
data class ReferenceRemoval(
    val reference: CaptureReference?,
    val remainingForSet: Int,
)

/** 引用账本损坏；调用方必须保留文件供诊断，不能静默清空引用。 */
class CaptureLedgerException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * `filesDir/captures/references.json` 的原子读写。
 *
 * 账本是「另存为共享原图」与「删除最后一张才删原图」的唯一裁决点：
 * - 每次写入先写 `references.json.tmp`，再原子替换正式文件；
 * - 读取到无法解析或版本更新的账本时抛 [CaptureLedgerException]，
 *   不猜测、不丢引用；
 * - 所有读写都在同一把锁内完成，避免并发删除把引用计数减错。
 */
class CaptureReferenceLedger(private val file: File) {

    private val lock = Any()

    fun references(): List<CaptureReference> = synchronized(lock) { read() }

    fun reference(captureId: String): CaptureReference? = synchronized(lock) {
        read().firstOrNull { it.captureId == captureId }
    }

    fun referencesTo(originalSetId: String): List<CaptureReference> = synchronized(lock) {
        read().filter { it.originalSetId == originalSetId }
    }

    fun countFor(originalSetId: String): Int = synchronized(lock) {
        read().count { it.originalSetId == originalSetId }
    }

    /**
     * 写入或更新一条引用。
     *
     * 已存在时保留原来的 [CaptureReference.capturedAtMillis]（调用方传 0 时），
     * 这样先登记共享引用、发布成功后再补媒体 URI 不会丢失拍摄时间。
     */
    fun record(
        captureId: String,
        originalSetId: String?,
        mediaUri: String?,
        capturedAtMillis: Long = 0L,
    ): CaptureReference = synchronized(lock) {
        val entries = read().toMutableList()
        val index = entries.indexOfFirst { it.captureId == captureId }
        val existing = entries.getOrNull(index)
        val entry = CaptureReference(
            captureId = captureId,
            originalSetId = originalSetId,
            mediaUri = mediaUri,
            capturedAtMillis = capturedAtMillis.takeIf { it > 0L }
                ?: existing?.capturedAtMillis
                ?: 0L,
        )
        if (index >= 0) entries[index] = entry else entries += entry
        write(entries)
        entry
    }

    /** 只更新媒体 URI，保留原有原图集合；没有这条引用时返回 null。 */
    fun linkMedia(captureId: String, mediaUri: String): CaptureReference? = synchronized(lock) {
        val entries = read().toMutableList()
        val index = entries.indexOfFirst { it.captureId == captureId }
        if (index < 0) return@synchronized null
        val updated = entries[index].copy(mediaUri = mediaUri)
        entries[index] = updated
        write(entries)
        updated
    }

    /**
     * 删除一条引用并返回同一原图集合剩余的引用数。
     *
     * 删除与计数在同一把锁内完成，调用方可以在计数为 0 时安全删除原图目录。
     */
    fun remove(captureId: String): ReferenceRemoval = synchronized(lock) {
        val entries = read().toMutableList()
        val index = entries.indexOfFirst { it.captureId == captureId }
        if (index < 0) return@synchronized ReferenceRemoval(null, 0)
        val removed = entries.removeAt(index)
        write(entries)
        val remaining = removed.originalSetId?.let { set ->
            entries.count { it.originalSetId == set }
        } ?: 0
        ReferenceRemoval(removed, remaining)
    }

    fun exists(): Boolean = file.exists()

    /**
     * 把无法解析的账本改名保留，返回新路径。
     *
     * 只在恢复流程确认账本损坏后调用；正常情况下账本永远原地原子替换。
     */
    fun quarantineCorrupt(): File? = synchronized(lock) {
        if (!file.exists()) return@synchronized null
        var target = File(file.parentFile, "${file.name}.corrupt")
        if (target.exists()) {
            target = File(file.parentFile, "${file.name}.corrupt.${System.currentTimeMillis()}")
        }
        check(file.renameTo(target)) { "无法隔离损坏的原图引用账本：${file.name}" }
        target
    }

    private fun read(): List<CaptureReference> {
        if (!file.exists()) return emptyList()
        val text = try {
            file.readText()
        } catch (error: IOException) {
            throw CaptureLedgerException("无法读取原图引用账本：${file.name}", error)
        }
        val root = try {
            JSONObject(text)
        } catch (error: JSONException) {
            throw CaptureLedgerException("原图引用账本不是合法 JSON：${file.name}", error)
        }
        val version = root.optInt(KEY_VERSION, 0)
        if (version <= 0 || version > VERSION) {
            throw CaptureLedgerException("不支持的引用账本版本：$version")
        }
        val array = root.optJSONArray(KEY_ENTRIES) ?: JSONArray()
        val entries = ArrayList<CaptureReference>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val captureId = item.optString(KEY_CAPTURE_ID, "")
            if (captureId.isEmpty()) continue
            entries += CaptureReference(
                captureId = captureId,
                originalSetId = item.optionalString(KEY_ORIGINAL_SET_ID),
                mediaUri = item.optionalString(KEY_MEDIA_URI),
                capturedAtMillis = item.optLong(KEY_CAPTURED_AT, 0L),
            )
        }
        return entries
    }

    private fun write(entries: List<CaptureReference>) {
        file.parentFile?.mkdirs()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put(KEY_CAPTURE_ID, entry.captureId)
                    put(KEY_ORIGINAL_SET_ID, entry.originalSetId ?: JSONObject.NULL)
                    put(KEY_MEDIA_URI, entry.mediaUri ?: JSONObject.NULL)
                    put(KEY_CAPTURED_AT, entry.capturedAtMillis)
                },
            )
        }
        val payload = JSONObject()
            .put(KEY_VERSION, VERSION)
            .put(KEY_ENTRIES, array)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(payload.toString())
        replace(tmp, file)
    }

    private fun replace(source: File, target: File) {
        try {
            java.nio.file.Files.move(
                source.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (error: java.nio.file.AtomicMoveNotSupportedException) {
            if (!source.renameTo(target)) {
                throw IOException("无法原子替换原图引用账本：${target.name}", error)
            }
        }
    }

    private fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").ifEmpty { null }
    }

    companion object {
        const val FILE_NAME = "references.json"
        private const val VERSION = 1

        private const val KEY_VERSION = "version"
        private const val KEY_ENTRIES = "entries"
        private const val KEY_CAPTURE_ID = "captureId"
        private const val KEY_ORIGINAL_SET_ID = "originalSetId"
        private const val KEY_MEDIA_URI = "mediaUri"
        private const val KEY_CAPTURED_AT = "capturedAtMillis"
    }
}
