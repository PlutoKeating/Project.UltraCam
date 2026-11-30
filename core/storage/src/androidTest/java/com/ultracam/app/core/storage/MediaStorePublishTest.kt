package com.ultracam.app.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecoveryState
import com.ultracam.app.core.model.VideoPlaybackInfo
import com.ultracam.app.core.model.VideoPlaybackInspector
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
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
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaStorePublishTest {

    private lateinit var context: Context
    private lateinit var gallery: MediaStoreGallery
    private val createdNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        gallery = MediaStoreGallery(context)
    }

    @After
    fun tearDown() {
        createdNames.forEach { name ->
            context.contentResolver.delete(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(name),
            )
        }
    }

    private fun newId(): String = "t_" + UUID.randomUUID().toString().replace("-", "")

    private fun sourceFile(id: String): File =
        File(context.cacheDir, "src_$id.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }

    private fun queryRows(name: String): List<Pair<Uri, Int>> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.IS_PENDING,
        )
        val rows = mutableListOf<Pair<Uri, Int>>()
        val queryArgs = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME}=?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(name))
        }
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            queryArgs,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val pendingColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.IS_PENDING)
            while (cursor.moveToNext()) {
                rows += Uri.withAppendedPath(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idColumn).toString(),
                ) to cursor.getInt(pendingColumn)
            }
        }
        return rows
    }

    @Test
    fun saveVideoPublishesOnceWithDeterministicName() {
        val id = newId()
        val name = "UltraCam_$id.mp4"
        createdNames += name
        val file = sourceFile(id)
        runBlocking {
            val uri = gallery.saveVideo(file, RecordingMetadata(id, 1_000L, 640, 480, false))

            val rows = queryRows(name)
            assertEquals(1, rows.size)
            assertEquals(0, rows.single().second)
            assertEquals(uri.toString(), rows.single().first.toString())
        }
        file.delete()
    }

    @Test
    fun saveVideoRetryReturnsSameUriWithoutDuplicateRow() {
        val id = newId()
        val name = "UltraCam_$id.mp4"
        createdNames += name
        val file = sourceFile(id)
        val metadata = RecordingMetadata(id, 2_000L, 1280, 720, true)
        runBlocking {
            val first = gallery.saveVideo(file, metadata)
            val second = gallery.saveVideo(file, metadata)

            assertEquals(first.toString(), second.toString())
            assertEquals(1, queryRows(name).size)
        }
        file.delete()
    }

    @Test
    fun saveVideoFailureDeletesPendingRow() {
        val id = newId()
        val name = "UltraCam_$id.mp4"
        createdNames += name
        val missing = File(context.cacheDir, "missing_$id.mp4")
        assertFalse(missing.exists())
        runBlocking {
            val error = runCatching {
                gallery.saveVideo(missing, RecordingMetadata(id, 3_000L, 640, 480, false))
            }.exceptionOrNull()

            assertNotNull(error)
            assertTrue(queryRows(name).isEmpty())
        }
    }

    @Test
    fun saveVideoClearsLeftoverPendingBeforeRetry() {
        val id = newId()
        val name = "UltraCam_$id.mp4"
        createdNames += name
        val stale = context.contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStoreGallery.VIDEO_RELATIVE_PATH,
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )
        assertNotNull(stale)
        assertEquals(1, queryRows(name).single().second)
        val file = sourceFile(id)
        runBlocking {
            val uri = gallery.saveVideo(file, RecordingMetadata(id, 4_000L, 640, 480, false))

            val rows = queryRows(name)
            assertEquals(1, rows.size)
            assertEquals(0, rows.single().second)
            assertFalse(stale.toString() == uri.toString())
        }
        file.delete()
    }

    @Test
    fun saveHdrOriginalPublishesExactBytesWithoutEditableCaptureId() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 7, 8, 9)
        runBlocking {
            val uri = gallery.saveHdrOriginal(bytes, 6_000L, LensRole.BACK)
            try {
                val name = queryImage(uri, MediaStore.MediaColumns.DISPLAY_NAME)
                assertTrue(
                    "HDR 原片必须用独立文件名后缀，实际：$name",
                    name?.startsWith("UltraCam_") == true &&
                        name.endsWith("_BACK${MediaStoreGallery.HDR_SUFFIX}.jpg"),
                )
                assertEquals("image/jpeg", queryImage(uri, MediaStore.MediaColumns.MIME_TYPE))
                assertTrue(
                    "HDR 原片必须落在 Pictures/UltraCam",
                    queryImage(uri, MediaStore.MediaColumns.RELATIVE_PATH)
                        ?.startsWith(MediaStoreGallery.RELATIVE_PATH) == true,
                )
                assertEquals("0", queryImage(uri, MediaStore.MediaColumns.IS_PENDING))
                val stored = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                assertArrayEquals("HDR 原片字节必须原样写入，不能被 EXIF 重写", bytes, stored)
                assertNull(
                    "HDR 原片不得挂可再编辑的 captureId，sidecar 只关联 SDR 处理版",
                    gallery.captureIdOf(uri),
                )
            } finally {
                gallery.delete(uri)
            }
        }
    }

    @Test
    fun saveHdrOriginalRetryReturnsSameUriWithoutDuplicateRow() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 4, 5, 6)
        val capturedAt = 7_000L
        val name = MediaStoreGallery.hdrDisplayName(capturedAt, LensRole.BACK)
        runBlocking {
            val first = gallery.saveHdrOriginal(bytes, capturedAt, LensRole.BACK)
            try {
                val second = gallery.saveHdrOriginal(bytes, capturedAt, LensRole.BACK)
                assertEquals("同一路原片重试必须复用同一个 URI", first, second)
                assertEquals(
                    "顺序拍摄第二路失败后的重试不得重复发布主画面原片",
                    1,
                    countImageRows(name),
                )
            } finally {
                gallery.delete(first)
            }
        }
    }

    private fun queryImage(uri: Uri, column: String): String? =
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun countImageRows(name: String): Int {
        val queryArgs = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            )
            putStringArray(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(name),
            )
        }
        return context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            queryArgs,
            null,
        )?.use { it.count } ?: 0
    }

    @Test
    fun recoverReconcilesStalePartialAndPublishes() {
        val id = newId()
        val root = File(context.filesDir, "recovery_$id")
        root.deleteRecursively()
        val inspector = object : VideoPlaybackInspector {
            override fun inspect(file: File): VideoPlaybackInfo = VideoPlaybackInfo(640, 480)
        }
        val partial = runBlocking {
            CaptureFileStore(root, inspector).newPartial(5_000L, hasAudio = false)
        }
        val name = "UltraCam_${partial.captureId}.mp4"
        createdNames += name
        partial.file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val readyDir = File(root, "ready")
        assertTrue(readyDir.exists() || readyDir.mkdirs())
        val ready = File(readyDir, "${partial.captureId}.mp4")
        assertTrue(partial.file.renameTo(ready))

        val restartedStore = CaptureFileStore(root, inspector)
        val photoStore = PhotoFileStore(File(context.cacheDir, "photo_store_$id"))
        val service = CapturePersistenceService(
            restartedStore,
            gallery,
            photoStore,
            references = CaptureReferenceLedger(
                File(photoStore.root, CaptureReferenceLedger.FILE_NAME),
            ),
            photoLock = Mutex(),
        )
        val recoveries = runBlocking { service.recover() }

        assertEquals(1, recoveries.size)
        val recovery = recoveries.single()
        assertEquals(partial.captureId, recovery.captureId)
        assertEquals(RecoveryState.PUBLISHED, recovery.state)
        assertEquals(ready.absolutePath, recovery.file?.absolutePath)
        assertEquals(1, queryRows(name).size)
        assertEquals(0, queryRows(name).single().second)
        with(restartedStore.descriptors().single()) {
            assertEquals(partial.captureId, captureId)
            assertEquals(LedgerState.PUBLISHED, state)
            assertEquals(ready.absolutePath, file?.absolutePath)
        }
        root.deleteRecursively()
    }
}
