package com.ultracam.app.core.camera

import android.content.Context
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机 RAW 验收。
 *
 * 模拟器没有可用的 RAW_SENSOR 输出，能力矩阵也只能读到声明，因此这里用
 * [assumeTrue]/[assumeFalse] 跳过并在测试报告中留下 skip 记录；模拟器结果
 * 不代表真机 HAL 结论。
 */
@RunWith(AndroidJUnit4::class)
class RawCapturerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun realBackCameraBindsByIdAndPairsTheImageProxyTimestamp() = runBlocking {
        assumeFalse("模拟器没有真实 RAW 相机，跳过", isEmulator())

        val session = CameraSession(context)
        val capabilities = CameraXCapabilityProbe(context, session).probe()
        assumeTrue(
            "本机能力矩阵未声明 RAW 输出，跳过",
            capabilities.formatCapability(CaptureFormat.RAW).level != CapabilityLevel.UNSUPPORTED,
        )
        val back = capabilities.cameras.firstOrNull { it.lensFacing == "BACK" }
        assumeTrue("本机没有后置相机，跳过", back != null)

        val capturer = RawCapturer(context, session)
        var observed: Pair<Long, Long>? = null
        capturer.framePairObserver = { imageTimestamp, resultTimestamp ->
            observed = imageTimestamp to resultTimestamp
        }
        val result = try {
            capturer.captureDng(RawCameraTarget(back!!.cameraId, LensRole.BACK))
        } finally {
            capturer.framePairObserver = null
        }

        assertEquals("DNG 必须绑定真实后置相机 ID", back!!.cameraId, result.cameraId)
        assertEquals(LensRole.BACK, result.role)
        assertEquals("尺寸必须来自实际 ImageProxy", result.size.isValid, true)
        assertTrue("传感器时间戳必须为正", result.timestampNanos > 0)
        assertTrue("必须拍到非空 DNG", result.dng.size > 1_024)

        val paired = observed
        assertNotNull("必须观察到 ImageProxy 与 TotalCaptureResult 的配对", paired)
        assertEquals("ImageProxy 时间戳必须精确等于 SENSOR_TIMESTAMP", paired!!.first, paired!!.second)

        assertTrue("DNG 必须是 TIFF 容器", isTiff(result.dng))
        val file = File(context.cacheDir, "raw_pairing_${result.timestampNanos}.dng")
        try {
            file.writeBytes(result.dng)
            val exif = ExifInterface(file)
            // ExifInterface 走 TIFF/DNG 解析；能读回图像尺寸即可证明容器可被真实读取器打开。
            val width = exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH)
            val length = exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH)
            assertTrue(
                "DNG 必须可被 ExifInterface 读取，width=$width length=$length",
                width != null && length != null,
            )
            assertEquals(
                "DNG 的 ImageDescription 必须可读回",
                "UltraCam RAW",
                exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION),
            )
        } finally {
            file.delete()
        }
    }

    private fun isTiff(dng: ByteArray): Boolean {
        if (dng.size < 4) return false
        val littleEndian = dng[0] == 0x49.toByte() && dng[1] == 0x49.toByte()
        val bigEndian = dng[0] == 0x4D.toByte() && dng[1] == 0x4D.toByte()
        return (littleEndian || bigEndian) && dng[2] == 0x2A.toByte() && dng[3] == 0x00.toByte()
    }

    private fun isEmulator(): Boolean = Build.FINGERPRINT.contains("generic") ||
        Build.FINGERPRINT.contains("emulator") ||
        Build.MODEL.contains("sdk_gphone") ||
        Build.HARDWARE.contains("ranchu") ||
        Build.HARDWARE.contains("goldfish")
}
