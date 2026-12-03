package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CapabilityReason
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.core.model.ImageSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityPolicyTest {

    private fun evidence(
        sdkInt: Int = 35,
        raw: Boolean = true,
        jpegR: Boolean = true,
        heifExport: Boolean = true,
        pair: Boolean = true,
        concurrentRaw: Boolean = raw,
        concurrentJpegR: Boolean = jpegR,
        queryAvailable: Boolean = false,
        jpegAccepted: Boolean? = null,
        rawAccepted: Boolean? = null,
        hdrAccepted: Boolean? = null,
        bound: Boolean = false,
    ) = CapabilityEvidence(
        sdkInt = sdkInt,
        rawSizesDeclared = raw,
        jpegRSizesDeclared = jpegR,
        heifExportAvailable = heifExport,
        concurrentPairDeclared = pair,
        backMaxJpeg = ImageSize(4000, 3000),
        frontMaxJpeg = ImageSize(3264, 2448),
        concurrentRawSizesDeclared = concurrentRaw,
        concurrentJpegRSizesDeclared = concurrentJpegR,
        sessionQueryAvailable = queryAvailable,
        concurrentJpegAccepted = jpegAccepted,
        concurrentRawAccepted = rawAccepted,
        concurrentUltraHdrAccepted = hdrAccepted,
        concurrentBindSucceeded = bound,
    )

    private data class LevelCase(
        val name: String,
        val evidence: CapabilityEvidence,
        val format: CaptureFormat,
        val expected: CapabilityLevel,
    )

    @Test
    fun `pair query verifies actual ids even when default rear differs`() {
        val verified = CapabilityPolicy.evaluate(evidence(sdkInt = 33, raw = false,
            concurrentRaw = true, rawAccepted = true, queryAvailable = true))
        assertEquals(CapabilityLevel.VERIFIED, verified.formats.getValue(CaptureFormat.RAW).level)
        val hdr = CapabilityPolicy.evaluate(evidence(sdkInt = 34, jpegR = false,
            concurrentJpegR = true, hdrAccepted = true, queryAvailable = true))
        assertEquals(CapabilityLevel.VERIFIED, hdr.formats.getValue(CaptureFormat.ULTRA_HDR).level)
    }

    @Test
    fun `format matrix follows declared verified and unsupported evidence`() {
        val cases = listOf(
            LevelCase(
                "API 33 has no JPEG_R",
                evidence(sdkInt = 33, jpegR = false),
                CaptureFormat.ULTRA_HDR,
                CapabilityLevel.UNSUPPORTED,
            ),
            LevelCase(
                "API 34 declared JPEG_R stays unverified",
                evidence(sdkInt = 34),
                CaptureFormat.ULTRA_HDR,
                CapabilityLevel.UNVERIFIED,
            ),
            LevelCase(
                "missing RAW sizes are unsupported",
                evidence(raw = false),
                CaptureFormat.RAW,
                CapabilityLevel.UNSUPPORTED,
            ),
            LevelCase(
                "front RAW missing keeps single RAW declared",
                evidence(raw = true, concurrentRaw = false),
                CaptureFormat.RAW,
                CapabilityLevel.DECLARED,
            ),
            LevelCase(
                "front JPEG_R missing keeps single HDR declared",
                evidence(jpegR = true, concurrentJpegR = false),
                CaptureFormat.ULTRA_HDR,
                CapabilityLevel.DECLARED,
            ),
            LevelCase(
                "missing HEIF encoder or decoder is unsupported",
                evidence(heifExport = false),
                CaptureFormat.HEIF,
                CapabilityLevel.UNSUPPORTED,
            ),
            LevelCase(
                "HEIF encoder and decoder are declared",
                evidence(heifExport = true),
                CaptureFormat.HEIF,
                CapabilityLevel.DECLARED,
            ),
            LevelCase(
                "API 35 accepted concurrent RAW",
                evidence(queryAvailable = true, jpegAccepted = true, rawAccepted = true, hdrAccepted = true),
                CaptureFormat.RAW,
                CapabilityLevel.VERIFIED,
            ),
            LevelCase(
                "API 35 accepted concurrent JPEG_R",
                evidence(queryAvailable = true, jpegAccepted = true, rawAccepted = true, hdrAccepted = true),
                CaptureFormat.ULTRA_HDR,
                CapabilityLevel.VERIFIED,
            ),
            LevelCase(
                "API 35 rejected concurrent RAW",
                evidence(queryAvailable = true, jpegAccepted = true, rawAccepted = false, hdrAccepted = true),
                CaptureFormat.RAW,
                CapabilityLevel.UNVERIFIED,
            ),
            LevelCase(
                "API 35 rejected concurrent JPEG_R",
                evidence(queryAvailable = true, jpegAccepted = true, rawAccepted = true, hdrAccepted = false),
                CaptureFormat.ULTRA_HDR,
                CapabilityLevel.UNVERIFIED,
            ),
            LevelCase(
                "API 34 concurrent pair keeps RAW unverified",
                evidence(sdkInt = 34),
                CaptureFormat.RAW,
                CapabilityLevel.UNVERIFIED,
            ),
            LevelCase(
                "bind failure leaves concurrent JPEG declared",
                evidence(sdkInt = 34, bound = false),
                CaptureFormat.JPEG,
                CapabilityLevel.DECLARED,
            ),
            LevelCase(
                "bind success verifies concurrent JPEG",
                evidence(sdkInt = 34, bound = true),
                CaptureFormat.JPEG,
                CapabilityLevel.VERIFIED,
            ),
            LevelCase(
                "no concurrent pair leaves RAW declared",
                evidence(pair = false),
                CaptureFormat.RAW,
                CapabilityLevel.DECLARED,
            ),
        )

        for (case in cases) {
            val actual = CapabilityPolicy.evaluate(case.evidence).formats.getValue(case.format).level
            assertEquals(case.name, case.expected, actual)
        }
    }

    @Test
    fun `unverified and unsupported entries always carry a stable reason code`() {
        val matrix = CapabilityPolicy.evaluate(evidence(sdkInt = 34))
        for ((format, capability) in matrix.formats) {
            if (capability.level != CapabilityLevel.VERIFIED) {
                assertNotNull("$format 缺少原因", capability.reason)
                assertNotNull(
                    "$format 的原因码必须可映射",
                    CapabilityReason.entries.firstOrNull { it.name == capability.reason },
                )
            }
        }
        assertEquals(
            CapabilityReason.RAW_SIZES_MISSING.name,
            CapabilityPolicy.evaluate(evidence(raw = false)).formats.getValue(CaptureFormat.RAW).reason,
        )
    }

    @Test
    fun `API 35 without a session query version keeps high formats unverified`() {
        val matrix = CapabilityPolicy.evaluate(evidence(sdkInt = 35, queryAvailable = false))

        val raw = matrix.formats.getValue(CaptureFormat.RAW)
        assertEquals(CapabilityLevel.UNVERIFIED, raw.level)
        assertEquals(CapabilityReason.QUERY_VERSION_UNAVAILABLE.name, raw.reason)

        val hdr = matrix.formats.getValue(CaptureFormat.ULTRA_HDR)
        assertEquals(CapabilityLevel.UNVERIFIED, hdr.level)
        assertEquals(CapabilityReason.QUERY_VERSION_UNAVAILABLE.name, hdr.reason)

        assertFalse(matrix.concurrentVerified)
    }

    @Test
    fun `single back RAW stays available in concurrent mode when declared`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4000, 3000),
            frontMaxJpeg = ImageSize(3264, 2448),
        )
        val declared = CameraCapabilities(
            hasBack = true,
            hasFront = true,
            concurrentPair = pair,
            supportsRealtimeEffect = true,
            supportsUltraHdr = false,
            supportsRaw = true,
            supportsHeif = true,
            cameras = emptyList(),
            formats = CapabilityPolicy.evaluate(evidence(sdkInt = 34)).formats,
        )
        assertTrue(CapabilityPolicy.allowsSingleBackFormat(declared, CaptureFormat.RAW))

        val unsupported = declared.copy(
            formats = declared.formats + (
                CaptureFormat.RAW to FormatCapability(
                    CapabilityLevel.UNSUPPORTED,
                    CapabilityReason.RAW_SIZES_MISSING.name,
                )
                ),
        )
        assertFalse(CapabilityPolicy.allowsSingleBackFormat(unsupported, CaptureFormat.RAW))

        val legacy = CameraCapabilities(
            hasBack = true,
            hasFront = false,
            concurrentPair = null,
            supportsRealtimeEffect = true,
            supportsUltraHdr = false,
            supportsRaw = true,
            supportsHeif = false,
            cameras = emptyList(),
        )
        assertTrue(CapabilityPolicy.allowsSingleBackFormat(legacy, CaptureFormat.RAW))
    }

    @Test
    fun `concurrent verification requires bind success or exact query`() {
        assertFalse(CapabilityPolicy.evaluate(evidence(sdkInt = 34)).concurrentVerified)
        assertTrue(CapabilityPolicy.evaluate(evidence(sdkInt = 34, bound = true)).concurrentVerified)
        assertTrue(
            CapabilityPolicy.evaluate(evidence(queryAvailable = true, jpegAccepted = true)).concurrentVerified,
        )
        assertFalse(
            CapabilityPolicy.evaluate(evidence(queryAvailable = true, jpegAccepted = false)).concurrentVerified,
        )
    }

    @Test
    fun `concurrent jpeg size uses the common declared size clamped to 1920x1440`() {
        assertEquals(ImageSize(1920, 1440), CapabilityPolicy.evaluate(evidence()).concurrentJpegSize)

        val smallFront = evidence().copy(frontMaxJpeg = ImageSize(1280, 960))
        assertEquals(ImageSize(1280, 960), CapabilityPolicy.evaluate(smallFront).concurrentJpegSize)

        assertNull(CapabilityPolicy.evaluate(evidence(pair = false)).concurrentJpegSize)
    }

    @Test
    fun `bind success promotes only JPEG and keeps high formats unverified`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4000, 3000),
            frontMaxJpeg = ImageSize(3264, 2448),
        )
        val capabilities = CameraCapabilities(
            hasBack = true,
            hasFront = true,
            concurrentPair = pair,
            supportsRealtimeEffect = true,
            supportsUltraHdr = true,
            supportsRaw = true,
            supportsHeif = true,
            cameras = emptyList(),
            formats = CapabilityPolicy.evaluate(evidence(sdkInt = 34)).formats,
            concurrentJpegSize = ImageSize(1920, 1440),
            concurrentVerified = false,
        )

        val promoted = CapabilityPolicy.promoteConcurrentVerified(capabilities)

        assertEquals(CapabilityLevel.VERIFIED, promoted.formats.getValue(CaptureFormat.JPEG).level)
        assertEquals(CapabilityLevel.UNVERIFIED, promoted.formats.getValue(CaptureFormat.RAW).level)
        assertEquals(CapabilityLevel.UNVERIFIED, promoted.formats.getValue(CaptureFormat.ULTRA_HDR).level)
        assertTrue(promoted.concurrentVerified)
        assertFalse(capabilities.concurrentVerified)
    }

    @Test
    fun `runtime registry only verifies the exact bound pair`() {
        ConcurrentVerificationRegistry.reset()
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4000, 3000),
            frontMaxJpeg = ImageSize(3264, 2448),
        )

        assertFalse(ConcurrentVerificationRegistry.isVerified(pair))
        ConcurrentVerificationRegistry.markVerified(pair)
        assertTrue(ConcurrentVerificationRegistry.isVerified(pair))
        assertFalse(ConcurrentVerificationRegistry.isVerified(pair.copy(frontId = "2")))
        ConcurrentVerificationRegistry.reset()
    }
}
