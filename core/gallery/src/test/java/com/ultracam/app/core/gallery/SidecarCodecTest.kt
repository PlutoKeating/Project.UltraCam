package com.ultracam.app.core.gallery

import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.PipCorner
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        mirrorFront = false,
        watermarkText = "UltraCam",
    )

    @Test
    fun `v2 round trip keeps mirror and watermark`() {
        val decoded = SidecarCodec.decode(SidecarCodec.encode(sidecar))
        assertEquals(CaptureSidecar.CURRENT_VERSION, decoded.version)
        assertEquals(sidecar.capturedAtMillis, decoded.capturedAtMillis)
        assertEquals(sidecar.width, decoded.width)
        assertEquals(sidecar.height, decoded.height)
        assertEquals(sidecar.hasSecondary, decoded.hasSecondary)
        assertEquals(sidecar.lensLabel, decoded.lensLabel)
        assertEquals(sidecar.mirrorFront, decoded.mirrorFront)
        assertEquals(sidecar.watermarkText, decoded.watermarkText)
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
    fun `v2 without watermark round trips as null`() {
        val withoutWatermark = sidecar.copy(watermarkText = null)
        val decoded = SidecarCodec.decode(SidecarCodec.encode(withoutWatermark))
        assertNull(decoded.watermarkText)
        assertEquals(false, decoded.mirrorFront)
    }

    @Test
    fun `v1 decode uses safe mirror and watermark defaults`() {
        val root = JSONObject(SidecarCodec.encode(sidecar))
        root.put("version", 1)
        root.remove("mirrorFront")
        root.remove("watermarkText")
        val decoded = SidecarCodec.decode(root.toString(2))
        assertEquals(1, decoded.version)
        assertTrue(decoded.mirrorFront)
        assertNull(decoded.watermarkText)
    }

    @Test
    fun `v1 keys are ignored even when present`() {
        val root = JSONObject(SidecarCodec.encode(sidecar))
        root.put("version", 1)
        root.put("mirrorFront", false)
        root.put("watermarkText", "should be ignored")
        val decoded = SidecarCodec.decode(root.toString(2))
        assertTrue(decoded.mirrorFront)
        assertNull(decoded.watermarkText)
    }

    @Test
    fun `unknown style falls back to natural`() {
        val json = SidecarCodec.encode(sidecar).replace("warm_film", "deleted_preset")
        val decoded = SidecarCodec.decode(json)
        assertEquals(StylePresets.NATURAL_ID, decoded.style.presetId)
    }

    @Test
    fun `invalid JSON fails loudly`() {
        assertThrows(SidecarFormatException::class.java) {
            SidecarCodec.decode("{ not json")
        }
    }

    @Test
    fun `future version is rejected`() {
        val json = SidecarCodec.encode(sidecar)
            .replace("\"version\": ${CaptureSidecar.CURRENT_VERSION}", "\"version\": 99")
        val error = assertThrows(SidecarFormatException::class.java) {
            SidecarCodec.decode(json)
        }
        assertTrue(error.message!!.contains("99"))
    }

    @Test
    fun `missing fields use defaults`() {
        val decoded = SidecarCodec.decode("{\"version\":1}")
        assertEquals(StylePresets.NATURAL_ID, decoded.style.presetId)
        assertEquals(CompositeLayout.DEFAULT.preset, decoded.layout.preset)
        assertTrue(decoded.mirrorFront)
        assertNull(decoded.watermarkText)
    }
}
