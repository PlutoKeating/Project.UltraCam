package com.ultracam.app.core.storage

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.provider.MediaStore
import androidx.heifwriter.HeifWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val photoLock: Mutex = Mutex(),
) {

    constructor(context: Context) : this(
        context = context,
        probe = HeifEncoderProbe(context),
        encoder = HeifWriterEncoder(),
        totalTimeoutMs = EXPORT_TIMEOUT_MS,
    )

    /** 与照片发布/启动恢复共用锁，避免恢复删除正在写入的 HEIF pending 行。 */
    constructor(context: Context, photoLock: Mutex) : this(
        context = context,
        probe = HeifEncoderProbe(context),
        encoder = HeifWriterEncoder(),
        totalTimeoutMs = EXPORT_TIMEOUT_MS,
        photoLock = photoLock,
    )

    suspend fun export(bitmap: Bitmap): Uri = photoLock.withLock {
        withContext(Dispatchers.IO) {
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
    }

    /**
     * 私有临时文件是唯一交给 writer 的输出。
     *
     * 外层 30 秒 `withTimeout` 是协作超时，用来兜底可中断的
     * start/addBitmap 等步骤；它不是 `stop` 的硬上限：AOSP `ResultWaiter`
     * 会吞掉 `InterruptedException`，所以 EOS 的真实等待上限是
     * `STOP_TIMEOUT_MS`（10 秒）加上 writer 自身收尾时间。
     */
    private suspend fun encodeToTemp(bitmap: Bitmap, output: File) {
        val completed = try {
            withTimeout(totalTimeoutMs) {
                runInterruptible(Dispatchers.IO) { encoder.encode(bitmap, output) }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw IllegalStateException("HEIF 编码超时（${totalTimeoutMs} ms）", timeout)
        }
        if (!completed) {
            throw IllegalStateException("HEIF 编码未完成：未等到 EOS")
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

        /**
         * 外层协作超时，只兜底可中断的编码步骤；不是 [HeifWriter.stop] 的硬上限。
         * `stop` 的真实等待上限是 [STOP_TIMEOUT_MS]，因为 `ResultWaiter` 会吞掉中断。
         */
        internal const val EXPORT_TIMEOUT_MS = 30_000L

        private const val TEMP_PREFIX = "ultracam_heif_"
    }
}

private const val HEIF_QUALITY = 95

internal const val HEIF_WRITER_THREAD_NAME = "UltraCamHeif"

/**
 * 进程级 writer 调度器。
 *
 * `HeifWriter.Builder` 在未传入 Handler 时会自行创建名为 `HeifEncoderThread` 的
 * HandlerThread，而 `close()` 只释放 muxer/codec、不退出 looper：每次导出都会永久
 * 多一个线程。这里改为全进程复用一个后台优先级的 HandlerThread，并显式传给 Builder。
 * 线程与进程同寿命，AppGraph 的 `HeifExporter` 是进程单例。
 */
internal object HeifWriterDispatcher {
    private val thread: HandlerThread by lazy {
        HandlerThread(HEIF_WRITER_THREAD_NAME, Process.THREAD_PRIORITY_BACKGROUND).apply {
            start()
        }
    }

    val handler: Handler by lazy { Handler(thread.looper) }
}

/** 可替换的编码阶段，便于仪器测试注入 EOS 超时、configure/write 失败。 */
internal fun interface HeifEncoder {
    /** 只有 writer 确认写入完成（EOS）时才返回 true。 */
    fun encode(bitmap: Bitmap, output: File): Boolean
}

internal class HeifWriterEncoder : HeifEncoder {

    // HeifWriter 的公开用法要求 stop 后 close()；close 继承自 @RestrictTo(LIBRARY)
    // 的 WriterBase，lint 只能按注解报 RestrictedApi，这里按公开文档局部抑制。
    @SuppressLint("RestrictedApi")
    override fun encode(bitmap: Bitmap, output: File): Boolean {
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
                .setHandler(HeifWriterDispatcher.handler)
                .build()
            try {
                writer.start()
                writer.addBitmap(source)
                // stop 在未等到 EOS 时抛 TimeoutException；不把未完成的文件当成功。
                writer.stop(HeifExporter.STOP_TIMEOUT_MS)
                return true
            } finally {
                writer.close()
            }
        } finally {
            if (source !== bitmap) source.recycle()
        }
    }
}
