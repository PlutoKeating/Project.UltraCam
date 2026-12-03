package com.ultracam.app.core.storage

import java.io.File
import com.ultracam.app.core.style.CubeParser
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.core.model.StyleParams
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * LUT 预加载契约：解析与读取必须落在注入的 IO dispatcher 上，
 * 结果进入有界 LRU（最多 4 个），缺失/损坏的文件按「无 LUT」跳过。
 */
class FileStyleRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val io = TestIoDispatcher()

    @After
    fun tearDown() {
        io.close()
    }

    @Test
    fun styleSelectionCanReadTheIndexWhileBackgroundCubeReadIsPaused() = runBlocking {
        val root = temp.newFolder("luts")
        writeCube(root, "a")
        File(root, "index.json").writeText("""[{"id":"a","displayName":"Film"}]""")
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val repo = FileStyleRepository(root, io.dispatcher, readCube = { file ->
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS)) { "Style selection blocked on cube I/O" }
            file.readText()
        })
        val work = async(start = CoroutineStart.UNDISPATCHED) { repo.preload(setOf("a")) }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            val entry = StyleStripEntries.build(repo).single { it.nameEn == "Film" }
            assertEquals("a", StyleStripEntries.paramsFor(entry.id, StyleParams()).lutId)
            // 即使索引快照已经可用，大文件读取本身也不可占用提交/删除的锁。
            repo.deleteImported("b")
        } finally {
            finish.countDown()
        }
        assertEquals(setOf("a"), work.await().keys)
    }

    @Test
    fun reimportAndDeletePublishIndexAndFileTogether() = runBlocking {
        val root = temp.newFolder("luts")
        val repo = FileStyleRepository(root, io.dispatcher)
        fun source(name: String) = object : CubeSource {
            override val displayName = name
            override suspend fun readText() = cubeText("a")
        }
        assertTrue(repo.importedLuts().isEmpty())
        val first = repo.importCube(source("first"))
        val renamed = repo.importCube(source("renamed"))
        assertEquals(first.id, renamed.id)
        assertEquals(listOf(renamed), repo.importedLuts())
        val reopened = FileStyleRepository(root, io.dispatcher)
        assertEquals(listOf(renamed), reopened.importedLuts())
        assertNotNull(reopened.lut(renamed.id))
        repo.deleteImported(renamed.id)
        assertTrue(repo.importedLuts().isEmpty())
        assertTrue(FileStyleRepository(root, io.dispatcher).importedLuts().isEmpty())
        assertNull(repo.lut(renamed.id))
    }

    @Test
    fun deleteWhileParsingCannotRepublishDeletedLut() = runBlocking {
        val root = temp.newFolder("luts")
        writeCube(root, "a")
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val repo = FileStyleRepository(root, io.dispatcher, parse = { text, id ->
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS))
            CubeParser.parse(text, id)
        })
        val work = async(start = CoroutineStart.UNDISPATCHED) { repo.preload(setOf("a")) }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            repo.deleteImported("a")
        } finally {
            finish.countDown()
        }
        assertTrue(work.await().isEmpty())
        assertNull(repo.lut("a"))
    }

    @Test
    fun cancellationDuringFirstParseSkipsTheRestOfTheBatch() = runBlocking {
        val root = temp.newFolder("luts")
        listOf("a", "b").forEach { writeCube(root, it) }
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val parsed = mutableListOf<String>()
        val repo = FileStyleRepository(root, io.dispatcher, parse = { text, id ->
            parsed += id
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS))
            CubeParser.parse(text, id)
        })
        val work = async(start = CoroutineStart.UNDISPATCHED) { repo.preload(setOf("a", "b")) }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            work.cancel()
        } finally {
            finish.countDown()
        }
        work.join()
        assertEquals(listOf("a"), parsed)
    }

    @Test
    fun preloadReadsAndParsesOnInjectedDispatcher() {
        val root = temp.newFolder("luts")
        writeCube(root, "alpha")
        writeCube(root, "beta")
        val callerThread = Thread.currentThread().name
        val repository = FileStyleRepository(root, io.dispatcher)

        val loaded = runBlocking { repository.preload(setOf("alpha", "beta")) }

        assertEquals(setOf("alpha", "beta"), loaded.keys)
        assertEquals("alpha", loaded.getValue("alpha").id)
        assertEquals(33, loaded.getValue("alpha").size)
        assertEquals(1f, loaded.getValue("alpha").sample(1f, 1f, 1f)[0], 0.0001f)
        assertEquals("lut-io", io.executedOn)
        assertNotEquals(callerThread, io.executedOn)
    }

    @Test
    fun preloadFillsBoundedLruCache() {
        val root = temp.newFolder("luts")
        val ids = (1..6).map { "lut$it" }
        ids.forEach { writeCube(root, it) }
        val repository = FileStyleRepository(root, io.dispatcher)

        val loaded = runBlocking { repository.preload(ids.toSet()) }
        assertEquals(ids.toSet(), loaded.keys)

        // 删除磁盘文件后仍能返回的，只能是留在 LRU 里的那些项：上限 4。
        root.listFiles { file -> file.extension == "cube" }?.forEach { it.delete() }
        val cached = ids.count { id -> repository.lut(id) != null }

        assertEquals(4, cached)
    }

    @Test
    fun preloadSkipsMissingAndCorruptFiles() {
        val root = temp.newFolder("luts")
        writeCube(root, "ok")
        File(root, "broken.cube").writeText("LUT_3D_SIZE 32\n")
        val repository = FileStyleRepository(root, io.dispatcher)

        val loaded = runBlocking { repository.preload(setOf("ok", "broken", "missing", "")) }

        assertEquals(setOf("ok"), loaded.keys)
        assertNotNull(loaded["ok"])
        assertNull(repository.lut("broken"))
    }

    @Test
    fun preloadEmptySetDoesNotDispatch() {
        val root = temp.newFolder("luts")
        val repository = FileStyleRepository(root, io.dispatcher)

        val loaded = runBlocking { repository.preload(emptySet()) }

        assertTrue(loaded.isEmpty())
        assertNull(io.executedOn)
    }

    private fun writeCube(root: File, id: String) {
        File(root, "$id.cube").writeText(cubeText(id))
    }

    /** 33³ 恒等 LUT 是 CubeParser 接受的最小尺寸。 */
    private fun cubeText(title: String): String = buildString {
        append("TITLE \"").append(title).append("\"\n")
        append("LUT_3D_SIZE 33\n")
        for (b in 0 until 33) {
            for (g in 0 until 33) {
                for (r in 0 until 33) {
                    append(r / 32f).append(' ')
                    append(g / 32f).append(' ')
                    append(b / 32f).append('\n')
                }
            }
        }
    }

    /**
     * 在真实的单线程执行器上记录「块到底跑在哪个线程」：
     * 只有 [FileStyleRepository.preload] 真的切到注入的 dispatcher，记录才非空。
     */
    private class TestIoDispatcher : AutoCloseable {
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "lut-io")
        }
        private val delegate: CoroutineDispatcher = executor.asCoroutineDispatcher()

        @Volatile
        var executedOn: String? = null

        val dispatcher: CoroutineDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                delegate.dispatch(context) {
                    executedOn = Thread.currentThread().name
                    block.run()
                }
            }
        }

        override fun close() {
            executor.shutdownNow()
        }
    }
}
