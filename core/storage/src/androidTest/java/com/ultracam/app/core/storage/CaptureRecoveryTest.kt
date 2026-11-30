package com.ultracam.app.core.storage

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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * 启动恢复与共享原图。
 *
 * 覆盖 staging / pending / published / ledger 各阶段的崩溃窗口：已发布补提交
 * 并补账本，未发布回滚，pending 只删 UltraCam 行，损坏原图移入 `.corrupt`，
 * 共享原图引用计数归零前不删除。恢复必须幂等。
 */
@RunWith(AndroidJUnit4::class)
class CaptureRecoveryTest {

    private lateinit var context: Context
    private lateinit var root: File
    private lateinit var recordingsRoot: File
    private lateinit var gallery: MediaStoreGallery
    private lateinit var storage: CaptureStorage
    private lateinit var service: CapturePersistenceService
    private val createdUris = mutableListOf<Uri>()

    private val back = byteArrayOf(0xFF.toByte(), 0x00, 0x00)
    private val front = byteArrayOf(0x00, 0x00, 0xFF.toByte())

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val token = UUID.randomUUID().toString().replace("-", "")
        root = File(context.filesDir, "capture_recovery_$token")
        recordingsRoot = File(context.cacheDir, "recovery_recordings_$token")
        root.deleteRecursively()
        recordingsRoot.deleteRecursively()
        gallery = MediaStoreGallery(context)
        storage = CaptureStorage(root)
        service = CapturePersistenceService(
            fileStore = CaptureFileStore(recordingsRoot, NoInspector),
            gallery = gallery,
            photoStore = storage.photoStore,
            references = storage.references,
        )
    }

    @After
    fun tearDown() {
        createdUris.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
        root.deleteRecursively()
        recordingsRoot.deleteRecursively()
    }

    private fun newId(): String = "t_" + UUID.randomUUID().toString().replace("-", "")

    private fun sidecar(capturedAt: Long = 1_700_000_000_000L, lens: String = "back"): CaptureSidecar =
        CaptureSidecar(
            capturedAtMillis = capturedAt,
            style = StyleParams(),
            layout = CompositeLayout.DEFAULT,
            width = 1920,
            height = 1440,
            hasSecondary = true,
            lensLabel = lens,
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

    private fun publish(id: String): Uri = runBlocking {
        gallery.savePhoto(jpegBytes(), id, sidecar())
    }.also { createdUris += it }

    private fun commitOriginals(
        captureId: String,
        originals: RoleOriginals = RoleOriginals(back, front),
        sidecar: CaptureSidecar = sidecar(),
    ) {
        storage.photoStore.commit(storage.photoStore.stage(captureId, originals, sidecar))
    }

    private fun insertPending(relativePath: String, name: String, mime: String): Uri {
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(
                    MediaStore.Images.ImageColumns.DESCRIPTION,
                    "${MediaStoreGallery.CAPTURE_ID_PREFIX}pending_test",
                )
            },
        )
        assertNotNull("无法创建测试 pending 行", uri)
        return uri!!
    }

    private fun rowExists(uri: Uri): Boolean {
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return context.contentResolver
            .query(uri, arrayOf(MediaStore.Images.Media._ID), args, null)
            ?.use { it.count > 0 } ?: false
    }

    private object NoInspector : VideoPlaybackInspector {
        override fun inspect(file: File): VideoPlaybackInfo? = null
    }

    @Test
    fun publishedPhotoWithStagedOriginalsIsCommittedAndLedgerRepaired() = runBlocking {
        val id = newId()
        val uri = publish(id)
        val staged = storage.photoStore.stage(id, RoleOriginals(back, front), sidecar())

        val report = service.recoverCaptures()

        assertEquals(1, report.count(CaptureRecoveryAction.COMMITTED_STAGING))
        assertFalse("提交后不得留下暂存目录", staged.exists())
        val committed = File(root, id)
        assertArrayEquals(back, File(committed, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(committed, RoleOriginalStore.FRONT_FILE).readBytes())
        val reference = storage.references.reference(id)!!
        assertEquals(id, reference.originalSetId)
        assertEquals(uri.toString(), reference.mediaUri)
        assertFalse(File(root, PhotoFileStore.STAGING_DIR).exists())

        val second = service.recoverCaptures()
        assertTrue("重复恢复必须幂等且无新动作，实际：${second.entries}", second.isEmpty)
        assertTrue(File(committed, RoleOriginalStore.BACK_FILE).isFile)
    }

    @Test
    fun stagedTransactionWithoutPublishedPhotoIsRolledBack() = runBlocking {
        val id = newId()
        storage.photoStore.stage(id, RoleOriginals(back, null), sidecar())

        val report = service.recoverCaptures()

        assertEquals(1, report.count(CaptureRecoveryAction.ROLLED_BACK_STAGING))
        assertFalse(File(root, id).exists())
        assertFalse(File(root, PhotoFileStore.STAGING_DIR).exists())
        assertNull(storage.references.reference(id))
        assertTrue(service.recoverCaptures().isEmpty)
    }

    @Test
    fun pendingUltraCamRowsAreDeletedButForeignDirectoriesAreUntouched() = runBlocking {
        val token = newId()
        val picture = insertPending(
            MediaStoreGallery.RELATIVE_PATH,
            "UltraCam_pending_$token.jpg",
            "image/jpeg",
        )
        val raw = insertPending(
            MediaStoreGallery.RAW_RELATIVE_PATH,
            "UltraCam_pending_$token.dng",
            MediaStoreGallery.MIME_DNG,
        )
        val foreign = insertPending(
            "Pictures/OtherUltraCamTest",
            "keep_$token.jpg",
            "image/jpeg",
        )
        try {
            val report = service.recoverCaptures()

            assertEquals(2, report.count(CaptureRecoveryAction.DELETED_PENDING_MEDIA))
            assertFalse(rowExists(picture))
            assertFalse(rowExists(raw))
            assertTrue("不得删除其他目录的媒体", rowExists(foreign))
        } finally {
            context.contentResolver.delete(foreign, null, null)
        }
    }

    @Test
    fun publishedPhotoWithoutLedgerIsRepaired() = runBlocking {
        val id = newId()
        val uri = publish(id)
        commitOriginals(id, RoleOriginals(back, null))

        val report = service.recoverCaptures()

        assertEquals(1, report.count(CaptureRecoveryAction.REPAIRED_LEDGER))
        val reference = storage.references.reference(id)!!
        assertEquals(id, reference.originalSetId)
        assertEquals(uri.toString(), reference.mediaUri)
        assertTrue(File(File(root, id), RoleOriginalStore.BACK_FILE).isFile)
        assertTrue(service.recoverCaptures().isEmpty)
    }

    @Test
    fun sharedOriginalsSurviveUntilTheLastReferenceIsDeleted() = runBlocking {
        val set = "set_${newId()}"
        val copyOne = "copy1_${newId()}"
        val copyTwo = "copy2_${newId()}"
        commitOriginals(set)
        storage.references.record(set, set, "content://fake/$set")
        storage.saveAsNewReference(copyOne, set)
        storage.saveAsNewReference(copyTwo, set)

        assertArrayEquals(
            "共享 capture 必须能读到同一份原图",
            back,
            storage.loadOriginals(copyOne)!!.backJpeg,
        )
        assertEquals(3, storage.references.countFor(set))

        storage.deleteReference(copyOne)
        assertTrue("删除一张共享照片不得破坏另一张的原图", File(root, set).isDirectory)
        assertEquals(2, storage.references.countFor(set))

        storage.deleteReference(set)
        assertTrue("源照片删除后，仍有共享引用时必须保留原图", File(root, set).isDirectory)

        storage.deleteReference(copyTwo)
        assertFalse("最后一条引用删除后才清理原图", File(root, set).exists())
        assertEquals(0, storage.references.countFor(set))
    }

    @Test
    fun recoveryDropsReferencesWhoseMediaIsGoneAndReclaimsOriginals() = runBlocking {
        val set = "set_${newId()}"
        val copyOne = "copy1_${newId()}"
        val copyTwo = "copy2_${newId()}"
        commitOriginals(set)
        storage.references.record(copyOne, set, "content://fake/one")
        storage.references.record(copyTwo, set, "content://fake/two")

        val report = service.recoverCaptures()

        assertEquals(1, report.count(CaptureRecoveryAction.DROPPED_REFERENCE))
        assertEquals(1, report.count(CaptureRecoveryAction.DELETED_ORPHAN_ORIGINALS))
        assertTrue(storage.references.references().isEmpty())
        assertFalse(File(root, set).exists())
        assertTrue("第二次恢复不得再改任何东西", service.recoverCaptures().isEmpty)
    }

    @Test
    fun corruptOriginalsAreQuarantinedNotDeleted() = runBlocking {
        val id = newId()
        val directory = File(root, id).apply { mkdirs() }
        File(directory, RoleOriginalStore.BACK_FILE).writeBytes(ByteArray(0))
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText("{}")
        storage.references.record(id, id, "content://fake/corrupt")

        val report = service.recoverCaptures()

        assertEquals(1, report.count(CaptureRecoveryAction.QUARANTINED_ORIGINALS))
        assertFalse(directory.exists())
        val corruptRoot = File(root, PhotoFileStore.CORRUPT_DIR)
        val quarantined = corruptRoot.listFiles().orEmpty().single()
        assertTrue(quarantined.name.startsWith(id))
        assertTrue("损坏文件必须保留供诊断", File(quarantined, RoleOriginalStore.BACK_FILE).isFile)
        assertNull(storage.references.reference(id))
        assertTrue(service.recoverCaptures().isEmpty)
    }

    @Test
    fun saveAsNewSharesOriginalsAndKeepsItsOwnSidecar() = runBlocking {
        val set = "set_${newId()}"
        val copyId = "copy_${newId()}"
        commitOriginals(set)
        storage.references.record(set, set, "content://fake/source")
        storage.saveAsNewReference(copyId, set)
        val copySidecar = sidecar(capturedAt = 1_800_000_000_000L)

        val uri = service.saveAsNew(jpegBytes(), copyId, copySidecar, set)
        createdUris += uri

        val reference = storage.references.reference(copyId)!!
        assertEquals(set, reference.originalSetId)
        assertEquals(uri.toString(), reference.mediaUri)
        val metadata = File(root, copyId)
        assertTrue(File(metadata, RoleOriginalStore.SIDECAR_FILE).isFile)
        assertFalse("另存为不得复制原图", File(metadata, RoleOriginalStore.BACK_FILE).exists())
        assertArrayEquals(back, storage.loadOriginals(copyId)!!.backJpeg)
        assertEquals(copySidecar, storage.loadSidecar(copyId))

        gallery.delete(uri)
        storage.deleteReference(copyId)
        assertTrue("删除另存的照片不得删除仍被源照片使用的原图", File(root, set).isDirectory)
        assertFalse(metadata.exists())
        storage.deleteReference(set)
        assertFalse(File(root, set).exists())
    }

    @Test
    fun newCaptureIdNeverRepeatsWithinTheSameMillisecond() = runBlocking {
        val ids = List(8) { storage.newCaptureId() }

        assertEquals("captureId 是原图目录主键，不能重复", 8, ids.toSet().size)
    }

    @Test
    fun galleryItemsAndPublishedScanExposeCaptureId() = runBlocking {
        val id = newId()
        val uri = publish(id)
        storage.references.record(id, id, uri.toString())

        val item = gallery.items(
            limit = 400,
            knownCaptureIds = mapOf(uri.toString() to id),
        ).firstOrNull { it.uri == uri }
        assertNotNull("相册列表必须能给出 captureId 以便删除时减引用", item)
        assertEquals(id, item!!.captureId)
        assertEquals("EXIF 关联也必须可读", id, gallery.captureIdOf(uri))
        assertTrue(
            gallery.publishedPhotos().any { it.captureId == id && it.uri == uri },
        )
    }
}
