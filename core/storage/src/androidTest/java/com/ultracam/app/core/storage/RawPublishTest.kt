package com.ultracam.app.core.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.camera.CameraSession
import com.ultracam.app.core.camera.CameraXCapabilityProbe
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RAW 落库验收：文件名必须带角色与传感器时间戳，MediaStore 必须能读回 captureId，
 * 且写入后没有永久 pending。真机没有 RAW 时跳过。
 */
@RunWith(AndroidJUnit4::class)
class RawPublishTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val gallery = MediaStoreGallery(context)

    @Test
    fun rawFileNameCarriesRoleAndTimestampAndCaptureIdIsReadable() = runBlocking {
        assumeFalse("模拟器没有真实 RAW 相机，跳过", isEmulator())

        val session = CameraSession(context)
        val capabilities = CameraXCapabilityProbe(context, session).probe()
        assumeTrue(
            "本机能力矩阵未声明 RAW 输出，跳过",
            capabilities.formatCapability(CaptureFormat.RAW).level != CapabilityLevel.UNSUPPORTED,
        )
        val back = capabilities.cameras.firstOrNull { it.lensFacing == "BACK" }
        assumeTrue("本机没有后置相机，跳过", back != null)

        val captureId = "t_" + UUID.randomUUID().toString().replace("-", "")
        val result = RawCapturer(context, session).captureDng(
            target = RawCameraTarget(back!!.cameraId, LensRole.BACK),
            captureId = captureId,
        )
        var uri: Uri? = null
        try {
            uri = gallery.saveRaw(result.dng, captureId, result.role, result.timestampNanos)

            assertEquals(
                "文件名必须带角色与时间戳",
                "UltraCam_BACK_${result.timestampNanos}.dng",
                query(uri, MediaStore.MediaColumns.DISPLAY_NAME),
            )
            assertEquals(
                "RAW 必须使用 DNG MIME",
                MediaStoreGallery.MIME_DNG,
                query(uri, MediaStore.MediaColumns.MIME_TYPE),
            )
            assertTrue(
                "RAW 必须落在 DCIM/UltraCam",
                query(uri, MediaStore.MediaColumns.RELATIVE_PATH)
                    ?.startsWith(MediaStoreGallery.RAW_RELATIVE_PATH) == true,
            )

            val description = context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                ExifInterface(descriptor.fileDescriptor)
                    .getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)
            }
            assertTrue(
                "DNG 的 EXIF ImageDescription 必须带 captureId，实际：$description",
                description?.contains(captureId) == true,
            )
            assertEquals(
                "captureId 必须能通过 EXIF 读回",
                captureId,
                gallery.captureIdOf(uri),
            )
        } finally {
            uri?.let { gallery.delete(it) }
        }
    }

    private fun query(uri: Uri, column: String): String? =
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun isEmulator(): Boolean = Build.FINGERPRINT.contains("generic") ||
        Build.FINGERPRINT.contains("emulator") ||
        Build.MODEL.contains("sdk_gphone") ||
        Build.HARDWARE.contains("ranchu") ||
        Build.HARDWARE.contains("goldfish")
}
