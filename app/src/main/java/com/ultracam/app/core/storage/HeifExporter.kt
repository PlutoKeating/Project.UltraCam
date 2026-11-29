package com.ultracam.app.core.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * HEIF 导出。
 *
 * 平台没有公开的 HEIF 编码 API（`HeifWriter` 是系统接口，第三方应用不可用），
 * 因此走「HEVC 编码 + MediaMuxer(MUXER_OUTPUT_HEIF)」这条路：把成片作为单帧
 * 送进硬件编码器，再封装成 .heic。
 *
 * 该路径依赖设备的 HEVC 编码器，失败时抛异常由调用方提示，JPEG 成片不受影响。
 */
class HeifExporter(private val context: Context) {

    suspend fun export(bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = "UltraCam_${timestamp()}.heic"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, MIME_HEIF)
            put(MediaStore.Images.Media.RELATIVE_PATH, MediaStoreGallery.RELATIVE_PATH)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法在相册中创建 HEIF 条目")
        try {
            resolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                encodeHeif(bitmap, descriptor.fileDescriptor)
            } ?: throw IllegalStateException("无法打开 HEIF 目标文件")
            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, publish, null, null)
            uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    private fun encodeHeif(bitmap: Bitmap, fileDescriptor: java.io.FileDescriptor) {
        // 编码器对宽高有对齐要求，先把画面裁到偶数尺寸。
        val width = bitmap.width - (bitmap.width % 2)
        val height = bitmap.height - (bitmap.height % 2)
        val format = MediaFormat.createVideoFormat(MIME_HEVC, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            )
            setInteger(
                MediaFormat.KEY_BIT_RATE,
                (width.toLong() * height * BITS_PER_PIXEL).toInt(),
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, 1)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MIME_HEVC)
        val muxer = MediaMuxer(fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF)
        var trackIndex = -1
        var muxerStarted = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            queueFrame(codec, pixels, width, height)

            val info = MediaCodec.BufferInfo()
            var sawOutput = false
            while (true) {
                val outputIndex = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                when {
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (sawOutput) break
                    }

                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }

                    outputIndex >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            info.size = 0
                        }
                        if (info.size > 0 && muxerStarted) {
                            val buffer: ByteBuffer = codec.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("HEVC 编码器没有给出输出缓冲")
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, buffer, info)
                            sawOutput = true
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun queueFrame(codec: MediaCodec, pixels: IntArray, width: Int, height: Int) {
        val inputIndex = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
        if (inputIndex < 0) throw IllegalStateException("HEVC 编码器没有空闲输入口")
        val image = codec.getInputImage(inputIndex)
            ?: throw IllegalStateException("HEVC 编码器不支持 YUV 输入")

        val lumaPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        for (row in 0 until height) {
            val rowBase = row * lumaPlane.rowStride
            for (col in 0 until width) {
                val pixel = pixels[row * width + col]
                lumaPlane.buffer.put(rowBase + col * lumaPlane.pixelStride, luma(pixel).toByte())
            }
        }
        var row = 0
        while (row < height) {
            var col = 0
            while (col < width) {
                val pixel = pixels[row * width + col]
                val (u, v) = chroma(pixel)
                val uIndex = (row / 2) * uPlane.rowStride + (col / 2) * uPlane.pixelStride
                val vIndex = (row / 2) * vPlane.rowStride + (col / 2) * vPlane.pixelStride
                uPlane.buffer.put(uIndex, u.toByte())
                vPlane.buffer.put(vIndex, v.toByte())
                col += 2
            }
            row += 2
        }

        codec.queueInputBuffer(
            inputIndex,
            0,
            width * height * 3 / 2,
            0,
            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
        )
    }

    private fun luma(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
    }

    private fun chroma(pixel: Int): Pair<Int, Int> {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
        val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
        return u.coerceIn(0, 255) to v.coerceIn(0, 255)
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        private const val MIME_HEVC = MediaFormat.MIMETYPE_VIDEO_HEVC
        private const val MUXER_OUTPUT_HEIF = MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF
        private const val DEQUEUE_TIMEOUT_US = 10_000L
        private const val BITS_PER_PIXEL = 2.0
        const val MIME_HEIF = "image/heic"
    }
}
