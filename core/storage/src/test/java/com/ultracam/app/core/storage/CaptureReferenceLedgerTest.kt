package com.ultracam.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * captureId → 原图集合 / 媒体 URI 的引用账本。
 *
 * 这个账本是「共享原图」的唯一裁决点：另存为只增加新 captureId 到同一
 * originalSetId 的引用，不复制文件；删除时先减引用，计数归零才删原图。
 * 写入必须原子，损坏的账本必须可诊断而不是被静默清空。
 */
class CaptureReferenceLedgerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun ledger(): CaptureReferenceLedger =
        CaptureReferenceLedger(File(temp.root, CaptureReferenceLedger.FILE_NAME))

    @Test
    fun `record persists a reference and reloads it`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        CaptureReferenceLedger(file).record(
            captureId = "uc_1",
            originalSetId = "uc_1",
            mediaUri = "content://media/1",
            capturedAtMillis = 1_700_000_000_000L,
        )

        val reloaded = CaptureReferenceLedger(file).reference("uc_1")!!

        assertEquals("uc_1", reloaded.captureId)
        assertEquals("uc_1", reloaded.originalSetId)
        assertEquals("content://media/1", reloaded.mediaUri)
        assertEquals(1_700_000_000_000L, reloaded.capturedAtMillis)
    }

    @Test
    fun `record upserts a capture instead of duplicating it`() {
        val ledger = ledger()
        ledger.record("uc_1", "uc_1", null)
        ledger.record("uc_1", "uc_1", "content://media/1")

        assertEquals(1, ledger.references().size)
        assertEquals("content://media/1", ledger.reference("uc_1")?.mediaUri)
    }

    @Test
    fun `shared references count until the last one is removed`() {
        val ledger = ledger()
        ledger.record("uc_source", "uc_source", "content://media/1")
        ledger.record("uc_copy", "uc_source", "content://media/2")

        assertEquals(2, ledger.countFor("uc_source"))
        assertEquals(listOf("uc_source", "uc_copy"), ledger.referencesTo("uc_source").map { it.captureId })

        val first = ledger.remove("uc_copy")
        assertEquals("uc_copy", first.reference?.captureId)
        assertEquals(1, first.remainingForSet)
        assertEquals(1, ledger.countFor("uc_source"))

        val last = ledger.remove("uc_source")
        assertEquals(0, last.remainingForSet)
        assertTrue(ledger.references().isEmpty())
    }

    @Test
    fun `removing an unknown capture is a no-op`() {
        val ledger = ledger()
        ledger.record("uc_1", "uc_1", "content://media/1")

        val removal = ledger.remove("uc_missing")

        assertNull(removal.reference)
        assertEquals(0, removal.remainingForSet)
        assertEquals(1, ledger.references().size)
    }

    @Test
    fun `link media keeps the original set when a share is recorded first`() {
        val ledger = ledger()
        ledger.record("uc_copy", "uc_source", null)

        val linked = ledger.linkMedia("uc_copy", "content://media/2")!!

        assertEquals("uc_source", linked.originalSetId)
        assertEquals("content://media/2", linked.mediaUri)
    }

    @Test
    fun `null original set is preserved for photos without editable originals`() {
        val ledger = ledger()
        ledger.record("uc_no_originals", null, "content://media/3")

        val reloaded = ledger.reference("uc_no_originals")!!
        assertNull(reloaded.originalSetId)
        assertEquals("content://media/3", reloaded.mediaUri)
    }

    @Test
    fun `write is atomic and leaves no temporary file behind`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        val ledger = CaptureReferenceLedger(file)

        ledger.record("uc_1", "uc_1", "content://media/1")

        assertEquals(
            listOf(CaptureReferenceLedger.FILE_NAME),
            temp.root.listFiles().orEmpty().map { it.name }.filter { it.startsWith("references") },
        )
        assertTrue(file.isFile)
        assertFalse(File(temp.root, "${CaptureReferenceLedger.FILE_NAME}.tmp").exists())
    }

    @Test
    fun `existing file is replaced as a whole, never appended`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        val ledger = CaptureReferenceLedger(file)
        ledger.record("uc_1", "uc_1", "content://media/1")
        ledger.record("uc_2", "uc_2", "content://media/2")
        ledger.remove("uc_1")

        val text = file.readText()
        assertFalse("被删除的引用不得残留在文件里", text.contains("uc_1"))
        assertTrue(text.contains("uc_2"))
        assertEquals(1, CaptureReferenceLedger(file).references().size)
    }

    @Test
    fun `corrupt ledger raises a diagnosable error and leaves the file untouched`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        file.writeText("{ this is not json")
        val originalBytes = file.readBytes()

        val error = runCatching { CaptureReferenceLedger(file).references() }.exceptionOrNull()

        assertTrue("损坏账本必须显式失败，实际：$error", error is CaptureLedgerException)
        assertTrue("损坏文件必须保留供诊断", file.isFile)
        assertTrue(originalBytes.contentEquals(file.readBytes()))
    }

    @Test
    fun `newer ledger version is rejected instead of guessed`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        file.writeText("""{"version":99,"entries":[]}""")

        val error = runCatching { CaptureReferenceLedger(file).references() }.exceptionOrNull()

        assertTrue(error is CaptureLedgerException)
    }

    @Test
    fun `entries survive a reload after many records`() {
        val file = File(temp.root, CaptureReferenceLedger.FILE_NAME)
        val ledger = CaptureReferenceLedger(file)
        repeat(25) { index ->
            ledger.record("uc_$index", "set_${index / 5}", "content://media/$index")
        }

        val reloaded = CaptureReferenceLedger(file)
        assertEquals(25, reloaded.references().size)
        assertEquals(5, reloaded.countFor("set_1"))
    }
}
