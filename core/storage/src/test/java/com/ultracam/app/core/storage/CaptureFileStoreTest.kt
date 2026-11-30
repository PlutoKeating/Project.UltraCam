package com.ultracam.app.core.storage

import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.VideoPlaybackInfo
import com.ultracam.app.core.model.VideoPlaybackInspector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CaptureFileStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeInspector(private val result: VideoPlaybackInfo?) : VideoPlaybackInspector {
        var inspected: File? = null

        override fun inspect(file: File): VideoPlaybackInfo? {
            inspected = file
            return result
        }
    }

    @Test
    fun `newPartial records ledger and finalizeReady renames atomically`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))

        val partial = store.newPartial(1_000L, hasAudio = true)
        assertEquals("partial", partial.file.parentFile?.name)
        assertTrue(partial.file.exists())
        assertEquals("${partial.captureId}.mp4", partial.file.name)

        val before = store.descriptors().single()
        assertEquals(partial.captureId, before.captureId)
        assertEquals(1_000L, before.capturedAtMillis)
        assertTrue(before.hasAudio)
        assertEquals(LedgerState.PARTIAL, before.state)

        val ready = store.finalizeReady(partial.file)
        assertFalse(partial.file.exists())
        assertTrue(ready.exists())
        assertEquals("ready", ready.parentFile?.name)

        val after = store.descriptors().single()
        assertEquals(LedgerState.READY, after.state)
        assertEquals(ready.absolutePath, after.file?.absolutePath)
        assertEquals(1, store.descriptors().size)

        assertEquals(ready.absolutePath, store.finalizeReady(partial.file).absolutePath)
        assertEquals(1, store.descriptors().size)
    }

    @Test
    fun `markPublished fills dimensions and uri into ledger`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))
        val partial = store.newPartial(2_000L, hasAudio = false)
        val ready = store.finalizeReady(partial.file)

        store.markPublished(
            ready,
            RecordingMetadata(partial.captureId, 2_000L, 1920, 1080, false),
            "content://media/external/video/media/7",
        )

        val saved = store.descriptors().single()
        assertEquals(LedgerState.PUBLISHED, saved.state)
        assertEquals("content://media/external/video/media/7", saved.publishedUri)
        assertEquals(1920, saved.width)
        assertEquals(1080, saved.height)
        assertEquals(1, store.descriptors().size)
    }

    @Test
    fun `markPublishFailed keeps ready file and ledger ready`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))
        val partial = store.newPartial(3_000L, hasAudio = true)
        val ready = store.finalizeReady(partial.file)

        store.markPublishFailed(ready)

        assertTrue(ready.exists())
        val saved = store.descriptors().single()
        assertEquals(LedgerState.READY, saved.state)
        assertNull(saved.publishedUri)
    }

    @Test
    fun `corrupt partial is quarantined without deletion`() {
        val root = tmp.newFolder("store")
        val inspector = FakeInspector(null)
        val store = CaptureFileStore(root, inspector)
        val partial = store.newPartial(4_000L, hasAudio = true)
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        partial.file.writeBytes(bytes)

        val promotion = store.inspectAndPromote(partial.file)

        assertTrue(promotion is Promotion.Corrupt)
        val corruptFile = (promotion as Promotion.Corrupt).file
        assertEquals("corrupt", corruptFile.parentFile?.name)
        assertTrue(corruptFile.exists())
        assertArrayEquals(bytes, corruptFile.readBytes())
        assertFalse(partial.file.exists())

        val saved = store.descriptors().single()
        assertEquals(LedgerState.CORRUPT, saved.state)
        assertEquals(corruptFile.absolutePath, saved.file?.absolutePath)
        assertEquals(partial.file.absolutePath, inspector.inspected?.absolutePath)
    }

    @Test
    fun `playable partial is promoted to ready with real dimensions`() {
        val root = tmp.newFolder("store")
        val inspector = FakeInspector(VideoPlaybackInfo(1280, 720))
        val store = CaptureFileStore(root, inspector)
        val partial = store.newPartial(5_000L, hasAudio = false)
        partial.file.writeBytes(byteArrayOf(9, 8, 7, 6))

        val promotion = store.inspectAndPromote(partial.file)

        assertTrue(promotion is Promotion.Ready)
        val ready = promotion as Promotion.Ready
        assertEquals(1280, ready.width)
        assertEquals(720, ready.height)
        assertEquals("ready", ready.file.parentFile?.name)
        assertTrue(ready.file.exists())
        assertFalse(partial.file.exists())

        val saved = store.descriptors().single()
        assertEquals(LedgerState.READY, saved.state)
        assertEquals(1280, saved.width)
        assertEquals(720, saved.height)
        assertEquals(partial.file.absolutePath, inspector.inspected?.absolutePath)
    }

    @Test
    fun `recovery scan is idempotent across store reopen`() {
        val root = tmp.newFolder("store")
        val firstStore = CaptureFileStore(root, FakeInspector(null))
        val partial = firstStore.newPartial(6_000L, hasAudio = true)
        partial.file.writeBytes(byteArrayOf(4, 2))
        firstStore.inspectAndPromote(partial.file)

        val first = firstStore.descriptors()
        assertEquals(first, firstStore.descriptors())

        val reopened = CaptureFileStore(root, FakeInspector(null))
        assertEquals(first, reopened.descriptors())
        assertEquals(1, reopened.descriptors().size)
    }

    @Test
    fun `missing partial is reported corrupt without silent ledger drop`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))
        val partial = store.newPartial(9_000L, hasAudio = true)
        assertTrue(partial.file.delete())

        store.markMissing(partial.file)

        val saved = store.descriptors().single()
        assertEquals(LedgerState.CORRUPT, saved.state)
        assertNull(saved.file)
        assertEquals(partial.captureId, saved.captureId)
    }

    @Test
    fun `stale partial ledger is reconciled from ready target after crash window`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))
        val partial = store.newPartial(10_000L, hasAudio = true)
        partial.file.writeBytes(byteArrayOf(1, 2, 3))
        val ready = File(File(root, "ready"), partial.file.name)
        assertTrue(ready.parentFile.mkdirs())
        assertTrue(partial.file.renameTo(ready))

        val saved = store.reconcileMissing(partial.file)

        assertNotNull(saved)
        assertEquals(partial.captureId, saved!!.captureId)
        assertEquals(ready.absolutePath, saved.file?.absolutePath)
        assertEquals(LedgerState.READY, saved.state)
        assertEquals(saved, store.descriptors().single())
    }

    @Test
    fun `stale partial ledger is reconciled from corrupt target after crash window`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))
        val partial = store.newPartial(11_000L, hasAudio = false)
        partial.file.writeBytes(byteArrayOf(4, 5, 6))
        val corrupt = File(File(root, "corrupt"), partial.file.name)
        assertTrue(corrupt.parentFile.mkdirs())
        assertTrue(partial.file.renameTo(corrupt))

        val saved = store.reconcileMissing(partial.file)

        assertNotNull(saved)
        assertEquals(corrupt.absolutePath, saved!!.file?.absolutePath)
        assertEquals(LedgerState.CORRUPT, saved.state)
        assertArrayEquals(byteArrayOf(4, 5, 6), saved.file!!.readBytes())
        assertEquals(saved, store.descriptors().single())
    }

    @Test
    fun `each partial gets a unique deterministic file name`() {
        val root = tmp.newFolder("store")
        val store = CaptureFileStore(root, FakeInspector(null))

        val a = store.newPartial(7_000L, hasAudio = true)
        val b = store.newPartial(8_000L, hasAudio = false)

        assertNotEquals(a.captureId, b.captureId)
        assertEquals("${a.captureId}.mp4", a.file.name)
        assertEquals("${b.captureId}.mp4", b.file.name)
        assertEquals(2, store.descriptors().size)
    }
}
