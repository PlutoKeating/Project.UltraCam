package com.ultracam.app.core.storage

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.heifwriter.HeifWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * HEIF 导出。
 *
 * 使用公开的 [HeifWriter]（`androidx.heifwriter`）把成片编码成单帧 HEIC，先写到
 * 应用私有缓存目录，再复制到 MediaStore 的 pending 行并原子发布。公开 writer 负责
 * 编码器的 EOS 等待与关闭；本类额外提供编码器/解码器门控、总超时，以及异常安全
 * 的临时文件与 pending 行清理。
 *
 * 导出失败只影响本次 HEIF：已经发布的 JPEG 不受影响。
 */
class HeifExporter internal constructor(
    private val context: Context,
    private val probe: HeifEncoderProbe,
    private val encoder: HeifEncoder,
    private val totalTimeoutMs: Long,
) {

    constructor(context: Context) : this(
        context = context,
        probe = HeifEncoderProbe(context),
        encoder = HeifWriterEncoder(),
        totalTimeoutMs = EXPORT_TIMEOUT_MS,
    )

    suspend fun export(bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val temp = File(context.cacheDir, "$TEMP_PREFIX${UUID.randomUUID()}.heic")
        var pendingUri: Uri? = null
        var published = false
        try {
            val status = probe.status()
            if (!status.available) {
                throw IllegalStateException("HEIF 导出不可用：${status.reason ?: "未知原因"}")
            }
            val displayName = "UltraCam_${timestamp()}.heic"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, MIME_HEIF)
                put(MediaStore.Images.Media.RELATIVE_PATH, MediaStoreGallery.RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法在相册中创建 HEIF 条目")
            pendingUri = uri

            encodeToTemp(bitmap, temp)

            val stream = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法打开 HEIF 目标文件")
            stream.use { output ->
                temp.inputStream().use { input -> input.copyTo(output) }
            }

            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            val updated = resolver.update(uri, publish, null, null)
            if (updated != 1) {
                throw IllegalStateException("HEIF 发布未生效：update 影响了 $updated 行")
            }
            published = true
            uri
        } finally {
            temp.delete()
            if (!published) {
                pendingUri?.let { uri ->
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
    }

    /**
     * 私有临时文件是唯一交给 writer 的输出；总超时覆盖 start/addBitmap/stop 全流程。
     * 公开 writer 的 `stop(STOP_TIMEOUT_MS)` 自带 10 秒等待上限，这里的更外层超时
     * 负责兜住 start/addBitmap 等其余阻塞步骤。
     */
    private suspend fun encodeToTemp(bitmap: Bitmap, output: File) {
        try {
            withTimeout(totalTimeoutMs) {
                runInterruptible(Dispatchers.IO) { encoder.encode(bitmap, output) }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw IllegalStateException("HEIF 编码超时（${totalTimeoutMs} ms）", timeout)
        }
        if (!output.isFile || output.length() == 0L) {
            throw IllegalStateException("HEIF 编码器没有生成有效文件")
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        const val MIME_HEIF = "image/heic"

        /**
         * 传给 [HeifWriter.stop] 的等待上限。
         *
         * API Javadoc 写的是 microsec，但 AOSP `WriterBase.ResultWaiter` 实际用
         * `System.currentTimeMillis()` 与 `Object.wait(ms)`，所以这里按毫秒传 10 秒。
         */
        internal const val STOP_TIMEOUT_MS = 10_000L

        /** 整个编码阶段的总预算，必须大于 [STOP_TIMEOUT_MS]。 */
        internal const val EXPORT_TIMEOUT_MS = 30_000L

        private const val TEMP_PREFIX = "ultracam_heif_"
    }
}

private const val HEIF_QUALITY = 95

/** 可替换的编码阶段，便于仪器测试注入 EOS 超时、configure/write 失败。 */
internal fun interface HeifEncoder {
    fun encode(bitmap: Bitmap, output: File)
}

internal class HeifWriterEncoder : HeifEncoder {

    // HeifWriter 的公开用法要求 stop 后 close()；close 继承自 @RestrictTo(LIBRARY)
    // 的 WriterBase，lint 只能按注解报 RestrictedApi，这里按公开文档局部抑制。
    @SuppressLint("RestrictedApi")
    override fun encode(bitmap: Bitmap, output: File) {
        // 编码器对宽高有对齐要求，先把画面裁到偶数尺寸。
        val width = bitmap.width - (bitmap.width % 2)
        val height = bitmap.height - (bitmap.height % 2)
        if (width <= 0 || height <= 0) {
            throw IllegalArgumentException("HEIF 导出尺寸无效：${bitmap.width} × ${bitmap.height}")
        }
        val source = if (width == bitmap.width && height == bitmap.height) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, 0, 0, width, height)
        }
        try {
            val writer = HeifWriter.Builder(
                output.absolutePath,
                width,
                height,
                HeifWriter.INPUT_MODE_BITMAP,
            )
                .setQuality(HEIF_QUALITY)
                .build()
            try {
                writer.start()
                writer.addBitmap(source)
                // stop 在未等到 EOS 时抛 TimeoutException；不把未完成的文件当成功。
                writer.stop(HeifExporter.STOP_TIMEOUT_MS)
            } finally {
                writer.close()
            }
        } finally {
            if (source !== bitmap) source.recycle()
        }
    }
}
