package com.ultracam.app.core.storage

import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 照片私有产物的两阶段落盘：先写 `.staging/<captureId>`，MediaStore 发布成功后才
 * rename 成正式目录。commit 幂等，rollback 只碰暂存目录，绝不删除已经提交的数据。
 */
class PhotoFileStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val back = byteArrayOf(0xFF.toByte(), 0x00, 0x00)
    private val front = byteArrayOf(0x00, 0x00, 0xFF.toByte())

    private fun sidecar(): CaptureSidecar = CaptureSidecar(
        capturedAtMillis = 1_700_000_000_000L,
        style = StyleParams(),
        layout = CompositeLayout.DEFAULT,
        width = 1920,
        height = 1440,
        hasSecondary = true,
        lensLabel = "back",
    )

    @Test
    fun `stage writes role originals and sidecar under staging only`() {
        val store = PhotoFileStore(temp.root)

        val staged = store.stage("uc_1", RoleOriginals(back, front), sidecar())

        assertEquals(PhotoFileStore.STAGING_DIR, staged.parentFile?.name)
        assertEquals("uc_1", staged.name)
        assertArrayEquals(back, File(staged, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(staged, RoleOriginalStore.FRONT_FILE).readBytes())
        assertEquals(
            sidecar(),
            SidecarCodec.decode(File(staged, RoleOriginalStore.SIDECAR_FILE).readText()),
        )
        assertFalse(
            "发布前不得出现正式 capture 目录",
            File(temp.root, "uc_1").exists(),
        )
    }

    @Test
    fun `stage without front original does not leave a front file`() {
        val store = PhotoFileStore(temp.root)

        val staged = store.stage("uc_back_only", RoleOriginals(back, null), sidecar())

        assertFalse(File(staged, RoleOriginalStore.FRONT_FILE).exists())
        assertArrayEquals(back, File(staged, RoleOriginalStore.BACK_FILE).readBytes())
    }

    @Test
    fun `commit renames staged originals into the capture directory`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stage("uc_2", RoleOriginals(back, front), sidecar())

        store.commit(staged)

        val committed = File(temp.root, "uc_2")
        assertTrue(committed.isDirectory)
        assertArrayEquals(back, File(committed, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(committed, RoleOriginalStore.FRONT_FILE).readBytes())
        assertTrue(File(committed, RoleOriginalStore.SIDECAR_FILE).isFile)
        assertFalse("commit 后暂存目录必须消失", staged.exists())
    }

    @Test
    fun `committed data is readable through the role store`() {
        val store = PhotoFileStore(temp.root)
        store.commit(store.stage("uc_read", RoleOriginals(back, front), sidecar()))

        val loaded = RoleOriginalStore(temp.root).load("uc_read")!!

        assertArrayEquals(back, loaded.backJpeg)
        assertArrayEquals(front, loaded.frontJpeg)
    }

    @Test
    fun `rollback deletes staged directory and never commits it`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stage("uc_3", RoleOriginals(back, null), sidecar())

        store.rollback(staged)

        assertFalse(staged.exists())
        assertFalse(File(temp.root, "uc_3").exists())
        assertFalse(
            "空的暂存根也不该留下",
            File(temp.root, PhotoFileStore.STAGING_DIR).exists(),
        )
    }

    @Test
    fun `rollback after commit keeps published originals`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stage("uc_4", RoleOriginals(back, front), sidecar())
        store.commit(staged)

        store.rollback(staged)

        val committed = File(temp.root, "uc_4")
        assertArrayEquals(back, File(committed, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(committed, RoleOriginalStore.FRONT_FILE).readBytes())
    }

    @Test
    fun `rollback ignores a committed directory passed by mistake`() {
        val store = PhotoFileStore(temp.root)
        store.commit(store.stage("uc_5", RoleOriginals(back, null), sidecar()))
        val committed = File(temp.root, "uc_5")

        store.rollback(committed)

        assertTrue("rollback 只能删除暂存目录", committed.isDirectory)
        assertTrue(File(committed, RoleOriginalStore.BACK_FILE).exists())
    }

    @Test
    fun `commit is idempotent for the same staged photo`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stage("uc_6", RoleOriginals(back, front), sidecar())

        store.commit(staged)
        store.commit(staged)

        val committed = File(temp.root, "uc_6")
        assertArrayEquals(back, File(committed, RoleOriginalStore.BACK_FILE).readBytes())
        assertArrayEquals(front, File(committed, RoleOriginalStore.FRONT_FILE).readBytes())
        assertFalse(File(temp.root, PhotoFileStore.STAGING_DIR).listFiles().orEmpty().any { it.name == "uc_6" })
    }

    @Test
    fun `commit refuses to overwrite an existing capture directory`() {
        val store = PhotoFileStore(temp.root)
        store.commit(store.stage("uc_collision", RoleOriginals(back, null), sidecar()))
        val second = store.stage("uc_collision", RoleOriginals(front, null), sidecar())

        val error = runCatching { store.commit(second) }.exceptionOrNull()

        assertTrue("同一 captureId 不得覆盖已提交原图", error is IllegalStateException)
        assertArrayEquals(
            back,
            File(File(temp.root, "uc_collision"), RoleOriginalStore.BACK_FILE).readBytes(),
        )
        assertTrue("冲突的暂存由调用方回滚", second.exists())
    }

    @Test
    fun `commit without staged or committed data fails loudly`() {
        val store = PhotoFileStore(temp.root)
        val missing = File(File(temp.root, PhotoFileStore.STAGING_DIR), "uc_missing")

        val error = runCatching { store.commit(missing) }.exceptionOrNull()

        assertTrue("不存在的暂存目录不能被当成成功", error is IllegalStateException)
    }

    @Test
    fun `rollback accepts null for a transaction that never staged`() {
        PhotoFileStore(temp.root).rollback(null)
    }

    @Test
    fun `commit prunes the empty staging root`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stage("uc_prune", RoleOriginals(back, null), sidecar())

        store.commit(staged)

        assertFalse(
            "提交后空的暂存根也必须消失",
            File(temp.root, PhotoFileStore.STAGING_DIR).exists(),
        )
    }

    @Test
    fun `stage metadata writes only the sidecar for a shared capture`() {
        val store = PhotoFileStore(temp.root)

        val staged = store.stageMetadata("uc_copy", sidecar())

        assertEquals(PhotoFileStore.STAGING_DIR, staged.parentFile?.name)
        assertTrue(File(staged, RoleOriginalStore.SIDECAR_FILE).isFile)
        assertFalse(File(staged, RoleOriginalStore.BACK_FILE).exists())
        assertFalse("共享原图不得复制到新 capture 目录", File(temp.root, "uc_copy").exists())
    }

    @Test
    fun `commit metadata creates a metadata only capture directory`() {
        val store = PhotoFileStore(temp.root)
        val staged = store.stageMetadata("uc_copy", sidecar())

        store.commit(staged)

        val committed = File(temp.root, "uc_copy")
        assertTrue(committed.isDirectory)
        assertTrue(File(committed, RoleOriginalStore.SIDECAR_FILE).isFile)
        assertFalse(store.hasOriginals(committed))
        assertFalse(File(temp.root, PhotoFileStore.STAGING_DIR).exists())
    }

    @Test
    fun `scan exposes committed and staging directories without internal folders`() {
        val store = PhotoFileStore(temp.root)
        store.commit(store.stage("uc_a", RoleOriginals(back, null), sidecar()))
        store.stage("uc_b", RoleOriginals(front, null), sidecar())
        File(temp.root, PhotoFileStore.CORRUPT_DIR).mkdirs()

        assertEquals(listOf("uc_a"), store.committedDirectories().map { it.name })
        assertEquals(listOf("uc_b"), store.stagingDirectories().map { it.name })
        assertTrue(store.hasOriginals(File(temp.root, "uc_a")))
    }

    @Test
    fun `delete committed removes only the requested capture`() {
        val store = PhotoFileStore(temp.root)
        store.commit(store.stage("uc_keep", RoleOriginals(back, null), sidecar()))
        store.commit(store.stage("uc_drop", RoleOriginals(front, null), sidecar()))

        store.deleteCommitted("uc_drop")

        assertFalse(File(temp.root, "uc_drop").exists())
        assertTrue(File(File(temp.root, "uc_keep"), RoleOriginalStore.BACK_FILE).isFile)
    }

    @Test
    fun `primary only legacy directory counts as an original set`() {
        val store = PhotoFileStore(temp.root)
        val directory = File(temp.root, "legacy_primary").apply { mkdirs() }
        File(directory, RoleOriginalStore.PRIMARY_FILE).writeBytes(back)

        assertTrue("单摄 legacy 只有 primary.jpg，也必须视为可保留原图", store.hasOriginals(directory))
        assertFalse("纯 sidecar 目录仍然不是原图集合", store.hasOriginals(File(temp.root, "metadata").apply { mkdirs() }))
    }

    @Test
    fun `quarantine moves a corrupt capture set under corrupt preserving bytes`() {
        val store = PhotoFileStore(temp.root)
        val committed = File(temp.root, "uc_broken").apply { mkdirs() }
        File(committed, RoleOriginalStore.BACK_FILE).writeBytes(byteArrayOf(1, 2, 3))

        val quarantined = store.quarantineCommitted(committed)

        assertFalse("原目录必须移走", committed.exists())
        assertEquals(PhotoFileStore.CORRUPT_DIR, quarantined.parentFile?.name)
        assertTrue(quarantined.name.startsWith("uc_broken"))
        assertArrayEquals(
            byteArrayOf(1, 2, 3),
            File(quarantined, RoleOriginalStore.BACK_FILE).readBytes(),
        )
    }
}
