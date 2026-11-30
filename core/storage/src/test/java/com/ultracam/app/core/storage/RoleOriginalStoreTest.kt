package com.ultracam.app.core.storage

import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** RED 是后置原图，BLUE 是前置原图；迁移绝不能把两者猜反。 */
class RoleOriginalStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val red = byteArrayOf(0xFF.toByte(), 0x00, 0x00)
    private val blue = byteArrayOf(0x00, 0x00, 0xFF.toByte())

    private fun legacySidecar(lensLabel: String): String = SidecarCodec.encode(
        CaptureSidecar(
            version = 1,
            capturedAtMillis = 1_700_000_000_000L,
            style = StyleParams(),
            layout = CompositeLayout.DEFAULT,
            width = 1920,
            height = 1440,
            hasSecondary = true,
            lensLabel = lensLabel,
        ),
    )

    private fun legacyDir(captureId: String): File = File(temp.root, captureId).apply { mkdirs() }

    @Test
    fun `new capture writes role keyed files and reads them back`() {
        val store = RoleOriginalStore(temp.root)
        val directory = store.save("new", RoleOriginals(red, blue))

        assertArrayEquals(red, File(directory, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(blue, File(directory, RoleOriginalStore.FRONT_FILE).readBytes())
        val loaded = store.load("new")!!
        assertArrayEquals(red, loaded.backJpeg)
        assertArrayEquals(blue, loaded.frontJpeg)
    }

    @Test
    fun `back only capture leaves no front file`() {
        val store = RoleOriginalStore(temp.root)
        val directory = store.save("backOnly", RoleOriginals(red, null))

        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
        val loaded = store.load("backOnly")!!
        assertArrayEquals(red, loaded.backJpeg)
        assertNull(loaded.frontJpeg)
    }

    @Test
    fun `legacy front label migrates primary to front and secondary to back`() {
        val directory = legacyDir("legacyFront")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SECONDARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("front"))

        val loaded = RoleOriginalStore(temp.root).load("legacyFront")!!

        assertArrayEquals(red, loaded.backJpeg)
        assertArrayEquals(blue, loaded.frontJpeg)
        assertArrayEquals(red, File(directory, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(blue, File(directory, RoleOriginalStore.FRONT_FILE).readBytes())
    }

    @Test
    fun `legacy back label migrates primary to back and secondary to front`() {
        val directory = legacyDir("legacyBack")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SECONDARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("back"))

        val loaded = RoleOriginalStore(temp.root).load("legacyBack")!!

        assertArrayEquals(red, loaded.backJpeg)
        assertArrayEquals(blue, loaded.frontJpeg)
    }

    @Test
    fun `legacy with missing secondary is not migrated`() {
        val directory = legacyDir("noSecondary")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("front"))

        assertNull(RoleOriginalStore(temp.root).load("noSecondary"))
        assertFalse(File(directory, RoleOriginalStore.BACK_FILE).exists())
        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
        assertTrue(File(directory, RoleOriginalStore.PRIMARY_FILE).exists())
    }

    @Test
    fun `legacy with corrupt sidecar is not migrated`() {
        val directory = legacyDir("corruptSidecar")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SECONDARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText("{ not json")

        assertNull(RoleOriginalStore(temp.root).load("corruptSidecar"))
        assertFalse(File(directory, RoleOriginalStore.BACK_FILE).exists())
        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
        assertArrayEquals(red, File(directory, RoleOriginalStore.PRIMARY_FILE).readBytes())
    }

    @Test
    fun `legacy with unknown lens is not guessed`() {
        val directory = legacyDir("unknownLens")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SECONDARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("unknown"))

        assertNull(RoleOriginalStore(temp.root).load("unknownLens"))
        assertFalse(File(directory, RoleOriginalStore.BACK_FILE).exists())
        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
    }

    @Test
    fun `saved back only original stays unmirrored after front primary swap`() {
        val store = RoleOriginalStore(temp.root)
        store.save("backOnlyReedit", RoleOriginals(red, null))
        val loaded = store.load("backOnlyReedit")!!

        val (primary, secondary) = loaded.ordered(primaryIsBack = false)
        val (primaryMirrored, _) = loaded.mirrorFlags(primaryIsBack = false, mirrorFront = true)

        assertArrayEquals(red, primary)
        assertNull(secondary)
        assertFalse("saved back bytes must not be mirrored on re-edit", primaryMirrored)
    }

    @Test
    fun `primary only back legacy migrates to a back original without a front`() {
        val directory = legacyDir("legacyBackOnly")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("back"))

        val loaded = RoleOriginalStore(temp.root).load("legacyBackOnly")!!

        assertArrayEquals(red, loaded.backJpeg)
        assertNull(loaded.frontJpeg)
        assertArrayEquals(red, File(directory, RoleOriginalStore.BACK_FILE).readBytes())
        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
    }

    @Test
    fun `primary only front legacy stays read only and untouched`() {
        val directory = legacyDir("legacyFrontOnly")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(blue)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText(legacySidecar("front"))

        assertNull(RoleOriginalStore(temp.root).load("legacyFrontOnly"))
        assertArrayEquals(blue, File(directory, RoleOriginalStore.PRIMARY_FILE).readBytes())
        assertFalse(File(directory, RoleOriginalStore.BACK_FILE).exists())
        assertFalse(File(directory, RoleOriginalStore.FRONT_FILE).exists())
    }

    @Test
    fun `primary only legacy without a usable sidecar stays read only and untouched`() {
        val directory = legacyDir("legacyNoSidecar")
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(red)
        File(directory, RoleOriginalStore.SIDECAR_FILE).writeText("{ not json")

        assertNull(RoleOriginalStore(temp.root).load("legacyNoSidecar"))
        assertArrayEquals(red, File(directory, RoleOriginalStore.PRIMARY_FILE).readBytes())
        assertFalse(File(directory, RoleOriginalStore.BACK_FILE).exists())
    }

    @Test
    fun `delete removes the capture directory`() {
        val store = RoleOriginalStore(temp.root)
        val directory = store.save("toDelete", RoleOriginals(red, null))
        store.delete("toDelete")

        assertFalse(directory.exists())
        assertEquals(0L, store.totalBytes())
    }
}
