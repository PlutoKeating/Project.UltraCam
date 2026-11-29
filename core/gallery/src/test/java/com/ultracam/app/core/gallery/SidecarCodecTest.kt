package com.ultracam.app.core.gallery

import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.PipCorner
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SidecarCodecTest {

    private val sidecar = CaptureSidecar(
        capturedAtMillis = 1_700_000_000_000L,
        style = StyleParams(
            presetId = StylePresets.WARM_FILM.id,
            intensity = 0.62f,
            tone = 0.2f,
            warmth = -0.1f,
            grain = 0.3f,
            texture = TextureChoice.FILM,
            lutId = "abc123",
            lutStrength = 0.8f,
        ),
        layout = CompositeLayout(
            preset = LayoutPreset.LEFT_RIGHT,
            secondaryScale = 0.42f,
            corner = PipCorner.TOP_LEFT,
            primaryIsBack = false,
        ),
        width = 1920,
        height = 1440,
        hasSecondary = true,
        lensLabel = "front",
    )

    @Test
    fun `编码后可以原样解回`() {
        val decoded = SidecarCodec.decode(SidecarCodec.encode(sidecar))
        assertEquals(sidecar.capturedAtMillis, decoded.capturedAtMillis)
        assertEquals(sidecar.width, decoded.width)
        assertEquals(sidecar.height, decoded.height)
        assertEquals(sidecar.hasSecondary, decoded.hasSecondary)
        assertEquals(sidecar.lensLabel, decoded.lensLabel)
        assertEquals(sidecar.style.presetId, decoded.style.presetId)
        assertEquals(sidecar.style.intensity, decoded.style.intensity, 0.0001f)
        assertEquals(sidecar.style.texture, decoded.style.texture)
        assertEquals(sidecar.style.lutId, decoded.style.lutId)
        assertEquals(sidecar.layout.preset, decoded.layout.preset)
        assertEquals(sidecar.layout.corner, decoded.layout.corner)
        assertEquals(sidecar.layout.primaryIsBack, decoded.layout.primaryIsBack)
        assertEquals(sidecar.layout.secondaryScale, decoded.layout.secondaryScale, 0.0001f)
    }

    @Test
    fun `未知风格回落到原色`() {
        val json = SidecarCodec.encode(sidecar).replace("warm_film", "deleted_preset")
        val decoded = SidecarCodec.decode(json)
        assertEquals(StylePresets.NATURAL_ID, decoded.style.presetId)
    }

    @Test
    fun `非法 JSON 明确报错`() {
        assertThrows(SidecarFormatException::class.java) {
            SidecarCodec.decode("{ not json")
        }
    }

    @Test
    fun `版本过新时拒绝解析`() {
        val json = SidecarCodec.encode(sidecar).replace("\"version\": 1", "\"version\": 99")
        val error = assertThrows(SidecarFormatException::class.java) {
            SidecarCodec.decode(json)
        }
        assertTrue(error.message!!.contains("99"))
    }

    @Test
    fun `缺失字段按默认值处理`() {
        val decoded = SidecarCodec.decode("{\"version\":1}")
        assertEquals(StylePresets.NATURAL_ID, decoded.style.presetId)
        assertEquals(CompositeLayout.DEFAULT.preset, decoded.layout.preset)
    }
}
