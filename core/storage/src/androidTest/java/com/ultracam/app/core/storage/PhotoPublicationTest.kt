package com.ultracam.app.core.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.VideoPlaybackInfo
import com.ultracam.app.core.model.VideoPlaybackInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 照片发布事务：私有原图/sidecar 先写 `.staging`，发布成功后 commit；
 * insert / write / EXIF / publish 任一步失败都必须回滚暂存目录并删除 pending 行。
 * publish 的 `IS_PENDING=0` update 影响 0 行按失败处理。
 */
@RunWith(AndroidJUnit4::class)
class PhotoPublicationTest {

    private lateinit var context: Context
    private lateinit var capturesRoot: File
    private val createdUris = mutableListOf<Uri>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        capturesRoot = File(context.filesDir, "photo_publication_test")
        capturesRoot.deleteRecursively()
    }

    @After
    fun tearDown() {
        createdUris.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
        capturesRoot.deleteRecursively()
    }

    private fun newId(): String = "t_" + UUID.randomUUID().toString().replace("-", "")

    private val back = byteArrayOf(0xFF.toByte(), 0x00, 0x00)
    private val front = byteArrayOf(0x00, 0x00, 0xFF.toByte())

    private fun sidecar(): CaptureSidecar = CaptureSidecar(
        capturedAtMillis = 1_700_000_000_000L,
        style = StyleParams(),
        layout = CompositeLayout.DEFAULT,
        width = 1920,
        height = 1440,
        hasSecondary = true,
        lensLabel = "back",
    )

    private fun jpegBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        return try {
            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                .toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private object NoInspector : VideoPlaybackInspector {
        override fun inspect(file: File): VideoPlaybackInfo? = null
    }

    private fun service(
        rows: PhotoRowStore,
        publisher: PhotoPublisher? = null,
    ): CapturePersistenceService {
        val gallery = MediaStoreGallery(context, rows)
        return CapturePersistenceService(
            fileStore = CaptureFileStore(File(context.filesDir, "photo_test_recordings"), NoInspector),
            gallery = gallery,
            photoStore = PhotoFileStore(capturesRoot),
            references = CaptureReferenceLedger(
                File(capturesRoot, CaptureReferenceLedger.FILE_NAME),
            ),
            photoLock = Mutex(),
            publisher = publisher ?: gallery,
        )
    }

    private fun assertNoTransactionArtifacts(id: String, rows: FakePhotoRows) {
        assertFalse(
            "失败后不得留下暂存目录",
            File(File(capturesRoot, PhotoFileStore.STAGING_DIR), id).exists(),
        )
        assertFalse("失败后不得留下正式 capture 目录", File(capturesRoot, id).exists())
        assertTrue("失败后不得留下 pending 行", rows.pending.isEmpty())
    }

    @Test
    fun insertFailureRollsBackStagingWithoutPendingRow() = runBlocking {
        val rows = FakePhotoRows().apply { failInsert = true }
        val id = newId()

        val error = runCatching {
            service(rows).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertNotNull(error)
        assertNoTransactionArtifacts(id, rows)
        assertTrue(rows.captureIds.isEmpty())
    }

    @Test
    fun writeFailureDeletesPendingRowAndRollsBackStaging() = runBlocking {
        val rows = FakePhotoRows().apply { failWrite = true }
        val id = newId()

        val error = runCatching {
            service(rows).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertNotNull(error)
        assertNoTransactionArtifacts(id, rows)
    }

    @Test
    fun exifFailureDeletesPendingRowAndRollsBackStaging() = runBlocking {
        val rows = FakePhotoRows().apply { failExif = true }
        val id = newId()

        val error = runCatching {
            service(rows).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertNotNull(error)
        assertNoTransactionArtifacts(id, rows)
        assertTrue("EXIF 失败时不得发布", rows.published.isEmpty())
    }

    @Test
    fun zeroRowPublishIsFailureAndRollsBack() = runBlocking {
        val rows = FakePhotoRows().apply { publishRows = 0 }
        val id = newId()

        val error = runCatching {
            service(rows).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertNotNull("publish update 0 行必须视为失败", error)
        assertNoTransactionArtifacts(id, rows)
        assertTrue("未发布成功的照片不得出现在已发布集合", rows.published.isEmpty())
    }

    @Test
    fun publisherFailureRollsBackStaging() = runBlocking {
        val rows = FakePhotoRows()
        val id = newId()
        val publisher = object : PhotoPublisher {
            override suspend fun publish(
                jpeg: ByteArray,
                captureId: String,
                sidecar: CaptureSidecar,
                requireCaptureId: Boolean,
            ): Uri {
                throw IOException("publish failed")
            }
        }

        val error = runCatching {
            service(rows, publisher).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertNotNull(error)
        assertNoTransactionArtifacts(id, rows)
    }

    @Test
    fun cancellationRollsBackStagingAndPropagates() = runBlocking {
        val rows = FakePhotoRows()
        val id = newId()
        val publisher = object : PhotoPublisher {
            override suspend fun publish(
                jpeg: ByteArray,
                captureId: String,
                sidecar: CaptureSidecar,
                requireCaptureId: Boolean,
            ): Uri {
                throw CancellationException("cancelled")
            }
        }

        val error = runCatching {
            service(rows, publisher).savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, front))
        }.exceptionOrNull()

        assertTrue("取消必须继续向上传播，实际：$error", error is CancellationException)
        assertNoTransactionArtifacts(id, rows)
    }

    @Test
    fun successfulPublishCommitsRoleOriginalsAndSidecar() = runBlocking {
        val rows = FakePhotoRows()
        val id = newId()

        val uri = service(rows).savePhoto(
            jpegBytes(),
            id,
            sidecar(),
            RoleOriginals(back, front),
        )

        assertTrue(rows.published.contains(uri))
        assertTrue(rows.pending.isEmpty())
        assertEquals(id, rows.captureIds[uri])
        val committed = File(capturesRoot, id)
        assertArrayEquals(back, File(committed, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(committed, RoleOriginalStore.FRONT_FILE).readBytes())
        assertTrue(File(committed, RoleOriginalStore.SIDECAR_FILE).isFile)
        assertFalse(File(File(capturesRoot, PhotoFileStore.STAGING_DIR), id).exists())
    }

    @Test
    fun originalsWithoutEditableCaptureIdDoNotCreatePrivateFiles() = runBlocking {
        val rows = FakePhotoRows().apply { failExif = true }
        val id = newId()

        val uri = service(rows).savePhoto(jpegBytes(), id, sidecar(), originals = null)

        assertTrue("不需要再编辑时 EXIF 失败不应丢掉照片", rows.published.contains(uri))
        assertTrue(rows.pending.isEmpty())
        assertFalse(File(capturesRoot, id).exists())
    }

    @Test
    fun noOriginalsPathUsesTheInjectedPublisher() = runBlocking {
        val rows = FakePhotoRows()
        val gallery = MediaStoreGallery(context, rows)
        val publisher = RecordingPublisher(gallery)
        val service = CapturePersistenceService(
            fileStore = CaptureFileStore(File(context.filesDir, "photo_test_recordings"), NoInspector),
            gallery = gallery,
            photoStore = PhotoFileStore(capturesRoot),
            references = CaptureReferenceLedger(
                File(capturesRoot, CaptureReferenceLedger.FILE_NAME),
            ),
            photoLock = Mutex(),
            publisher = publisher,
        )

        service.savePhoto(jpegBytes(), newId(), sidecar(), originals = null)

        assertTrue("无原图路径也必须走注入的发布端口", publisher.calls == 1)
    }

    @Test
    fun commitFailureDeletesPublishedRowAndPreservesOlderCommittedOriginals() = runBlocking {
        val rows = FakePhotoRows()
        val id = newId()
        val service = service(rows)
        val oldUri = service.savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(back, null))
        assertEquals(1, rows.published.size)

        val error = runCatching {
            // 同一 captureId 的第二笔事务：发布成功后 commit 必须拒绝覆盖旧原图。
            service.savePhoto(jpegBytes(), id, sidecar(), RoleOriginals(front, null))
        }.exceptionOrNull()

        assertNotNull("覆盖已提交原图必须显式失败", error)
        assertEquals("新发布的行必须随事务失败删除", setOf(oldUri), rows.published)
        assertTrue("失败后不得留下第二行", rows.pending.isEmpty())
        assertArrayEquals(
            "旧照片的原图绝不能被新事务破坏",
            back,
            File(File(capturesRoot, id), RoleOriginalStore.BACK_FILE).readBytes(),
        )
        assertFalse(
            "失败事务的暂存目录必须清理",
            File(File(capturesRoot, PhotoFileStore.STAGING_DIR), id).exists(),
        )
    }

    @Test
    fun realExifFailureReportsActionableLocalMessage() = runBlocking {
        val gallery = MediaStoreGallery(context)

        val error = runCatching {
            gallery.savePhoto(byteArrayOf(1, 2, 3), newId(), sidecar(), requireCaptureId = true)
        }.exceptionOrNull()

        val message = error?.message.orEmpty()
        assertTrue("EXIF 失败应给出本地可操作提示，实际：$message", message.contains("拍照编号"))
        assertFalse("不得直接把第三方库原文抛给界面", message.contains("Invalid image"))
    }

    @Test
    fun realMediaStoreLinksCaptureIdAndPublishes() = runBlocking {
        val gallery = MediaStoreGallery(context)
        val id = newId()

        val uri = gallery.savePhoto(jpegBytes(), id, sidecar())

        createdUris += uri
        assertEquals(id, gallery.captureIdOf(uri))
        assertEquals("0", queryImage(uri, MediaStore.Images.Media.IS_PENDING))
        assertEquals(
            MediaStoreGallery.RELATIVE_PATH,
            queryImage(uri, MediaStore.Images.Media.RELATIVE_PATH)?.trimEnd('/'),
        )
    }

    @Test
    fun realExifFailureDeletesPendingRow() = runBlocking {
        val gallery = MediaStoreGallery(context)
        val pendingBefore = pendingImageIds()

        val error = runCatching {
            gallery.savePhoto(byteArrayOf(1, 2, 3), newId(), sidecar(), requireCaptureId = true)
        }.exceptionOrNull()

        assertNotNull("无效 JPEG 写 EXIF 必须失败", error)
        assertEquals("EXIF 失败后不得留下 pending 行", pendingBefore, pendingImageIds())
    }

    private fun queryImage(uri: Uri, column: String): String? =
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun pendingImageIds(): Set<String> {
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND " +
                    "${MediaStore.MediaColumns.IS_PENDING} = 1",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf("${MediaStoreGallery.RELATIVE_PATH}%"),
            )
        }
        val ids = mutableSetOf<String>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            queryArgs,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) ids += cursor.getLong(0).toString()
        }
        return ids
    }

    /** 计数发布端口，验证无原图路径没有绕过注入的 publisher。 */
    private class RecordingPublisher(private val delegate: PhotoPublisher) : PhotoPublisher {
        var calls = 0
        override suspend fun publish(
            jpeg: ByteArray,
            captureId: String,
            sidecar: CaptureSidecar,
            requireCaptureId: Boolean,
        ): Uri {
            calls += 1
            return delegate.publish(jpeg, captureId, sidecar, requireCaptureId)
        }
    }

    /** 记录 MediaStore 单条图片行的全部关键阶段，用来注入失败并断言无残留。 */
    private class FakePhotoRows : PhotoRowStore {
        val pending = mutableSetOf<Uri>()
        val published = mutableSetOf<Uri>()
        val captureIds = mutableMapOf<Uri, String>()
        private val bytes = mutableMapOf<Uri, ByteArray>()
        private var nextId = 1

        var failInsert = false
        var failWrite = false
        var failExif = false
        var publishRows = 1

        override fun insert(values: ContentValues): Uri? {
            if (failInsert) return null
            val uri = Uri.parse("content://ultracam.test/photo/${nextId++}")
            pending += uri
            return uri
        }

        override fun write(uri: Uri, jpeg: ByteArray) {
            if (failWrite) throw IOException("write failed")
            check(uri in pending) { "只能写 pending 行" }
            bytes[uri] = jpeg
        }

        override fun writeCaptureId(uri: Uri, captureId: String) {
            if (failExif) throw IOException("exif failed")
            check(uri in pending) { "只能给 pending 行写 captureId" }
            captureIds[uri] = captureId
        }

        override fun publish(uri: Uri): Int {
            if (publishRows == 0) return 0
            pending -= uri
            published += uri
            return publishRows
        }

        override fun delete(uri: Uri): Int {
            val existed = uri in pending || uri in published
            pending -= uri
            published -= uri
            captureIds -= uri
            bytes -= uri
            return if (existed) 1 else 0
        }
    }
}
