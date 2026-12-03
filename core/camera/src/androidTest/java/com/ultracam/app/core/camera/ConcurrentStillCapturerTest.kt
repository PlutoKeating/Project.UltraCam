package com.ultracam.app.core.camera

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.LensRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConcurrentStillCapturerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun bothDngsCarryTheirOwnCaptureId() = runBlocking {
        val frames = capture(ConcurrentStillFormat.RAW, CaptureFormat.RAW)
        for ((role, frame) in frames) frame.bytes.inputStream().use {
            assertEquals("UltraCam RAW captureId=test_$role", ExifInterface(it).getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION))
        }
    }

    @Test fun bothJpegROriginalsDecodeWithGainmaps() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        if (Build.VERSION.SDK_INT >= 34) {
            for (frame in capture(ConcurrentStillFormat.JPEG_R, CaptureFormat.ULTRA_HDR).values) {
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(frame.bytes, 0, frame.bytes.size))
                try { assertTrue(bitmap.hasGainmap()) } finally { bitmap.recycle() }
            }
        }
    }

    private suspend fun capture(format: ConcurrentStillFormat, capability: CaptureFormat): Map<LensRole, ConcurrentStillFrame> {
        val caps = CameraXCapabilityProbe(context, CameraSession(context)).probe()
        check(caps.probeError == null) { caps.probeError.orEmpty() }
        assumeTrue("No confirmed pair for $format", caps.formatCapability(capability).level == CapabilityLevel.VERIFIED)
        val pair = checkNotNull(caps.concurrentPair)
        val ids = LensRole.entries.associateWith { "test_$it" }
        val result = ConcurrentStillCapturer(context).capture(pair, format, ids)
        assertTrue(result.failures.toString(), result.failures.isEmpty())
        assertEquals(ids.keys, result.submittedRoles)
        assertEquals(ids.keys, result.frames.keys)
        for ((role, frame) in result.frames) {
            assertEquals(role, frame.role)
            assertEquals(if (role == LensRole.BACK) pair.backId else pair.frontId, frame.cameraId)
            assertTrue(frame.timestampNanos > 0 && frame.size.isValid)
        }
        return result.frames
    }
}
