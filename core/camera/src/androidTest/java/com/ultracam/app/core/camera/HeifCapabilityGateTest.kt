package com.ultracam.app.core.camera

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** HEIF 能力必须消费真实编码器+解码器门控，而不是只看 HEVC 编码器。 */
@RunWith(AndroidJUnit4::class)
class HeifCapabilityGateTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun heifCapabilityFollowsInjectedEncoderDecoderGate() {
        val disabled = probe(gate = false)
        assertFalse("门控失败时不得声称支持 HEIF", disabled.supportsHeif)
        assertEquals(
            CapabilityLevel.UNSUPPORTED,
            disabled.formatCapability(CaptureFormat.HEIF).level,
        )

        val enabled = probe(gate = true)
        assertTrue("门控成功时 HEIF 应处于已声明级别", enabled.supportsHeif)
        assertEquals(
            CapabilityLevel.DECLARED,
            enabled.formatCapability(CaptureFormat.HEIF).level,
        )
    }

    private fun probe(gate: Boolean) = runBlocking {
        CameraXCapabilityProbe(
            context,
            CameraSession(context),
            heifExportAvailable = { gate },
        ).probe()
    }
}
