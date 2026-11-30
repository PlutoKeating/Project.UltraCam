package com.ultracam.app.core.storage

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.StyleParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeoutException

/**
 * HEIF 导出的真实设备行为：公开 HeifWriter 必须写出可解码的 HEIC、在 EOS 前失败时
 * 不得假装成功、总超时会中止、失败要清掉 pending 行与私有临时文件，且不碰已有 JPEG。
 *
 * 设备没有 HEVC 编码器或 HEIC 解码器时，只有真实编码用例会 skip；门控/失败路径用
 * 注入的假编码器覆盖，不依赖硬件。
 */
@RunWith(AndroidJUnit4::class)
class HeifExporterTest {

    private lateinit var context: Context
    private lateinit var gallery: MediaStoreGallery
    private val createdUris = mutableListOf<Uri>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        gallery = MediaStoreGallery(context)
    }

    @After
    fun tearDown() {
        createdUris.forEach { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
    }

    @Test
    fun exportProducesDecodableHeicAndPublishes() {
        val status = HeifEncoderProbe(context).status()
        assumeTrue(
            "设备/模拟器没有 HEVC 编码器或 image/heic 解码器：${status.reason}",
            status.available,
        )
        val bitmap = solidBitmap(96, 64)
        val tempBefore = heifTempFiles()
        val uri = runBlocking { HeifExporter(context).export(bitmap) }
        createdUris += uri
        bitmap.recycle()

        val row = imageRow(uri)
        assertEquals("image/heic", row[MediaStore.Images.Media.MIME_TYPE])
        assertEquals("0", row[MediaStore.Images.Media.IS_PENDING])
        assertTrue(
            "HEIC 必须发布到 Pictures/UltraCam，实际：${row[MediaStore.Images.Media.RELATIVE_PATH]}",
            row[MediaStore.Images.Media.RELATIVE_PATH]
                ?.startsWith(MediaStoreGallery.RELATIVE_PATH) == true,
        )
        assertEquals("临时文件必须在发布后删除", tempBefore, heifTempFiles())

        val decoded = ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(context.contentResolver, uri),
        )
        assertNotNull("导出的 HEIC 必须能被系统解码器读取", decoded)
        assertEquals(96, decoded.width)
        assertEquals(64, decoded.height)
        decoded.recycle()
    }

    @Test
    fun exportFailsWhenWriterStopsBeforeEosAndCleansPendingRow() {
        val exporter = fakeExporter {
            it.writeBytes(byteArrayOf(1, 2, 3))
            throw TimeoutException("timed out waiting for result")
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()

        assertTrue("EOS 前未完成必须失败，实际：$error", error is TimeoutException)
        assertEquals("失败后不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("失败后必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun exportAbortsAtCooperativeDeadlineAndCleansPendingRow() {
        val exporter = fakeExporter(totalTimeoutMs = 300L) {
            Thread.sleep(60_000L)
            true
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)
        val startedAt = System.nanoTime()

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

        assertTrue("外层协作超时必须失败，实际：$error", error is IllegalStateException)
        assertTrue("错误必须说明超时，实际：${error?.message}", error?.message?.contains("超时") == true)
        assertTrue("协作超时必须中止可中断的编码，实际耗时 ${elapsedMs}ms", elapsedMs < 5_000)
        assertEquals("超时后不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("超时后必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun exportRejectsPartialFileWhenEncoderReportsNoEos() {
        val exporter = fakeExporter {
            it.writeBytes(byteArrayOf(1, 2, 3))
            false
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()

        assertTrue("编码器未确认 EOS 时必须失败，实际：$error", error is IllegalStateException)
        assertTrue(
            "错误必须说明未等到 EOS，实际：${error?.message}",
            error?.message?.contains("EOS") == true,
        )
        assertEquals("未完成编码不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("未完成编码必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun exportDeletesPendingRowWhenConfigureFails() {
        val exporter = fakeExporter {
            throw IllegalStateException("configure failed")
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()

        assertTrue("configure 失败必须向上抛出，实际：$error", error is IllegalStateException)
        assertEquals("configure 失败后不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("configure 失败后必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun exportDeletesPendingRowWhenWritingFails() {
        val exporter = fakeExporter {
            it.writeBytes(byteArrayOf(9, 8, 7))
            throw IOException("write failed")
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()

        assertTrue("写入失败必须向上抛出，实际：$error", error is IOException)
        assertEquals("写入失败后不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("写入失败后必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun exportRejectsMissingEncoderWithoutTouchingJpeg() {
        val reason = "设备没有可用的 HEVC 编码器"
        val exporter = fakeExporter(status = HeifEncoderStatus(false, reason)) {
            error("编码器缺失时不得进入编码阶段")
        }
        val jpegUri = runBlocking {
            gallery.savePhoto(
                jpegBytes(),
                "t_" + UUID.randomUUID().toString().replace("-", ""),
                sidecar(),
            )
        }
        createdUris += jpegUri
        val jpegBefore = readBytes(jpegUri)
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val error = runCatching { runBlocking { exporter.export(bitmap) } }.exceptionOrNull()

        assertTrue("编码器缺失必须明确失败，实际：$error", error is IllegalStateException)
        assertTrue("失败原因必须可见，实际：${error?.message}", error?.message?.contains(reason) == true)
        assertEquals("编码器缺失不得创建 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("编码器缺失不得留下临时文件", tempBefore, heifTempFiles())
        assertEquals(
            "失败不得改动已有 JPEG 行",
            "0",
            imageRow(jpegUri)[MediaStore.Images.Media.IS_PENDING],
        )
        assertArrayEquals("失败不得改动已有 JPEG 字节", jpegBefore, readBytes(jpegUri))
        bitmap.recycle()
    }

    @Test
    fun exportPropagatesCancellationAndCleansPendingRow() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val exporter = fakeExporter(totalTimeoutMs = 60_000L) {
            started.complete(Unit)
            Thread.sleep(60_000L)
            true
        }
        val rowsBefore = heicRowIds()
        val tempBefore = heifTempFiles()
        val bitmap = solidBitmap(32, 32)

        val job = launch(Dispatchers.IO) { exporter.export(bitmap) }
        started.await()
        job.cancelAndJoin()

        assertTrue("取消必须继续向上传播", job.isCancelled)
        assertEquals("取消后不得留下 pending/HEIC 行", rowsBefore, heicRowIds())
        assertEquals("取消后必须删除私有临时文件", tempBefore, heifTempFiles())
        bitmap.recycle()
    }

    @Test
    fun repeatedExportsReuseOneProcessWriterThread() {
        val status = HeifEncoderProbe(context).status()
        assumeTrue(
            "设备/模拟器没有 HEVC 编码器或 image/heic 解码器：${status.reason}",
            status.available,
        )
        val writerThreadsBefore = writerThreads()
        repeat(3) {
            val bitmap = solidBitmap(48, 32)
            try {
                createdUris += runBlocking { HeifExporter(context).export(bitmap) }
            } finally {
                bitmap.recycle()
            }
        }
        val writerThreadsAfter = writerThreads()

        assertEquals(
            "重复导出必须复用一个长驻 writer 线程，实际：$writerThreadsAfter",
            1,
            writerThreadsAfter.size,
        )
        assertEquals(
            "重复导出不得替换 writer 线程",
            writerThreadsBefore.takeIf { it.isNotEmpty() } ?: writerThreadsAfter,
            writerThreadsAfter,
        )
        assertTrue(
            "HeifWriter 不得按导出创建 HeifEncoderThread：${libraryWriterThreads()}",
            libraryWriterThreads().isEmpty(),
        )
    }

    private fun writerThreads(): Set<Thread> =
        Thread.getAllStackTraces().keys
            .filter { it.name == HEIF_WRITER_THREAD_NAME }
            .toSet()

    private fun libraryWriterThreads(): List<String> =
        Thread.getAllStackTraces().keys
            .map { it.name }
            .filter { it.startsWith("HeifEncoderThread") }

    private fun fakeExporter(
        status: HeifEncoderStatus = HeifEncoderStatus(true, null),
        totalTimeoutMs: Long = 5_000L,
        encode: (File) -> Boolean = { true },
    ): HeifExporter {
        val probe = object : HeifEncoderProbe(context) {
            override fun status(): HeifEncoderStatus = status
        }
        return HeifExporter(
            context,
            probe,
            HeifEncoder { _, output -> encode(output) },
            totalTimeoutMs,
        )
    }

    private fun solidBitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 140, 220))
        }

    private fun jpegBytes(): ByteArray {
        val bitmap = solidBitmap(32, 32)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private fun sidecar(): CaptureSidecar = CaptureSidecar(
        capturedAtMillis = 1_000L,
        style = StyleParams(),
        layout = CompositeLayout(),
        width = 32,
        height = 32,
        hasSecondary = false,
        lensLabel = "back",
    )

    private fun heicRowIds(): Set<String> {
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Images.Media.MIME_TYPE} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(HeifExporter.MIME_HEIF, "${MediaStoreGallery.RELATIVE_PATH}%"),
            )
        }
        val ids = mutableSetOf<String>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            queryArgs,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) ids += cursor.getLong(idColumn).toString()
        }
        return ids
    }

    private fun imageRow(uri: Uri): Map<String, String?> {
        val id = uri.lastPathSegment?.toLongOrNull() ?: return emptyMap()
        val columns = arrayOf(
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.IS_PENDING,
            MediaStore.Images.Media.RELATIVE_PATH,
        )
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Images.Media._ID} = ?",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(id.toString()),
            )
        }
        return context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            columns,
            queryArgs,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use emptyMap()
            columns.associateWith { name ->
                val index = cursor.getColumnIndexOrThrow(name)
                if (cursor.isNull(index)) null else cursor.getString(index)
            }
        } ?: emptyMap()
    }

    private fun readBytes(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun heifTempFiles(): Set<String> =
        context.cacheDir.listFiles()
            ?.filter { it.name.startsWith("ultracam_heif_") }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
}
