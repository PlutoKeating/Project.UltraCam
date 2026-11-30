package com.ultracam.app.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RED/BLUE 哨兵：后置原图永远是 RED，前置原图永远是 BLUE。 */
class RoleOriginalsTest {

    private val red = byteArrayOf(0xFF.toByte(), 0x00, 0x00)
    private val blue = byteArrayOf(0x00, 0x00, 0xFF.toByte())

    @Test
    fun `back primary keeps role input order`() {
        val (primary, secondary) = RoleOriginals(red, blue).ordered(primaryIsBack = true)
        assertArrayEquals(red, primary)
        assertArrayEquals(blue, secondary)
    }

    @Test
    fun `front primary swaps role input order`() {
        val (primary, secondary) = RoleOriginals(red, blue).ordered(primaryIsBack = false)
        assertArrayEquals(blue, primary)
        assertArrayEquals(red, secondary)
    }

    @Test
    fun `double swap returns to the original roles`() {
        val originals = RoleOriginals(red, blue)
        val swapped = originals.ordered(primaryIsBack = false)
        val restored = RoleOriginals(backJpeg = swapped.second!!, frontJpeg = swapped.first)
        assertArrayEquals(originals.backJpeg, restored.backJpeg)
        assertArrayEquals(originals.frontJpeg, restored.frontJpeg)
        val (primary, secondary) = restored.ordered(primaryIsBack = true)
        assertArrayEquals(red, primary)
        assertArrayEquals(blue, secondary)
    }

    @Test
    fun `back is never mirrored under either primary role`() {
        for (primaryIsBack in listOf(true, false)) {
            val (primaryMirrored, secondaryMirrored) = RoleOriginals.mirrorFlags(primaryIsBack, true)
            val backMirrored = if (primaryIsBack) primaryMirrored else secondaryMirrored
            assertFalse("back must never mirror, primaryIsBack=$primaryIsBack", backMirrored)
        }
    }

    @Test
    fun `front mirrors only when the original capture mirrored it`() {
        assertFalse(RoleOriginals.mirrorFlags(primaryIsBack = true, mirrorFront = false).second)
        assertTrue(RoleOriginals.mirrorFlags(primaryIsBack = false, mirrorFront = true).first)
        assertFalse(RoleOriginals.mirrorFlags(primaryIsBack = false, mirrorFront = false).first)
    }

    @Test
    fun `absent front keeps back as the only usable primary`() {
        val (primary, secondary) = RoleOriginals(red, null).ordered(primaryIsBack = false)
        assertArrayEquals(red, primary)
        assertNull(secondary)
    }

    @Test
    fun `effective primary falls back to back only when front is absent`() {
        assertFalse(RoleOriginals(red, blue).effectivePrimaryIsBack(false))
        assertTrue(RoleOriginals(red, null).effectivePrimaryIsBack(false))
        assertTrue(RoleOriginals(red, null).effectivePrimaryIsBack(true))
    }

    @Test
    fun `front primary with missing front emits an unmirrored back`() {
        val originals = RoleOriginals(red, null)
        val (primary, secondary) = originals.ordered(primaryIsBack = false)
        val (primaryMirrored, _) = originals.mirrorFlags(
            primaryIsBack = false,
            mirrorFront = true,
        )

        assertArrayEquals(red, primary)
        assertNull(secondary)
        assertFalse("the only back original must never be mirrored", primaryMirrored)
    }
}
