package com.ultracam.app.core.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.CubeFormatException
import com.ultracam.app.core.style.CubeParser
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * .cube 落地实现：文件存在 [root]（生产为 `filesDir/luts`），索引存在 `root/index.json`。
 *
 * 解析结果按最近使用缓存 4 个（65³ 的 LUT 约占 3 MB），避免每次切换风格都重新解析。
 * 读取与解析只允许走注入的 [ioDispatcher]；同步的 [lut] 只给已经在 IO/Default 上的调用方用。
 */
class FileStyleRepository internal constructor(
    root: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val resolver: ContentResolver? = null,
    private val parse: (String, String) -> CubeLut = CubeParser::parse,
    private val readCube: (File) -> String = { it.readText() },
) : StyleRepository {

    /** Android 生产构造：资产目录固定为应用私有的 `filesDir/luts`。 */
    constructor(context: Context) : this(
        File(context.filesDir, "luts"),
        Dispatchers.IO,
        context.contentResolver,
    )

    private val directory: File = root
    private val indexFile: File by lazy { File(directory, "index.json") }
    private val assetLock = Any()
    private val index = AtomicReference<List<LutEntry>?>(null)

    private val cache = object : LinkedHashMap<String, CubeLut>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CubeLut>): Boolean =
            size > CACHE_SIZE
    }

    override fun presets(): List<StylePreset> = StylePresets.ALL

    override fun lut(id: String?): CubeLut? {
        if (id.isNullOrEmpty()) return null
        return readLut(id)
    }

    override suspend fun preload(ids: Set<String>): Map<String, CubeLut> {
        val targets = ids.filter { it.isNotEmpty() }
        if (targets.isEmpty()) return emptyMap()
        return withContext(ioDispatcher) {
            targets.mapNotNull { id ->
                ensureActive()
                readLut(id)?.let { id to it }
            }.toMap()
        }
    }

    override fun importedLuts(): List<LutEntry> {
        index.get()?.let { return it }
        // 首次从盘上读取。并行的冷读不能覆盖导入/删除已经发布的快照。
        index.compareAndSet(null, readIndex())
        return index.get()!!
    }

    override suspend fun importCube(source: CubeSource): LutEntry = withContext(ioDispatcher) {
        val text = source.readText()
        val id = stableId(text)
        val lut = parse(text, id)
        ensureActive()
        importedLuts()
        directory.mkdirs()
        val staged = File.createTempFile("import-", ".tmp", directory)
        try {
            staged.writeText(text)
            ensureActive()
            synchronized(assetLock) {
                // 读者不持锁；原子替换让读者始终拿到完整的旧文件或新文件。
                Files.move(staged.toPath(), File(directory, "$id.cube").toPath(), ATOMIC_MOVE)
                val entry = LutEntry(
                    id = id,
                    displayName = source.displayName.substringAfterLast('/').ifEmpty { "LUT" },
                    size = lut.size,
                    importedAtMillis = System.currentTimeMillis(),
                )
                writeIndex(index.get()!!.filterNot { it.id == id } + entry)
                cache[id] = lut
                entry
            }
        } finally {
            staged.delete()
        }
    }

    override fun deleteImported(id: String) {
        importedLuts()
        synchronized(assetLock) {
            val file = File(directory, "$id.cube")
            if (file.exists() && !file.delete()) throw IOException("无法删除 LUT: $id")
            cache.remove(id)
            writeIndex(index.get()!!.filterNot { it.id == id })
        }
    }

    fun readUri(uri: Uri): String = openStream(uri)?.use {
        it.reader().readText()
    } ?: throw IllegalArgumentException("无法读取所选文件")

    fun cubeSourceOf(uri: Uri, displayName: String): CubeSource = object : CubeSource {
        override val displayName: String = displayName
        override suspend fun readText(): String = withContext(ioDispatcher) { readUri(uri) }
    }

    /** 命中 LRU 直接返回；否则在调用方线程读盘并解析。 */
    private fun readLut(id: String): CubeLut? {
        synchronized(assetLock) { cache[id]?.let { return it } }
        val file = File(directory, "$id.cube")
        val parsed = try {
            if (!file.isFile) return null
            parse(readCube(file), id)
        } catch (error: IOException) {
            return null
        } catch (error: CubeFormatException) {
            return null
        }
        // ID 按内容生成。同 ID 再导入仍是同一份数据；已删除的文件不可重新进入缓存。
        return synchronized(assetLock) {
            if (file.isFile) cache.getOrPut(id) { parsed } else null
        }
    }

    private fun openStream(uri: Uri): java.io.InputStream? = resolver?.openInputStream(uri)

    private fun readIndex(): List<LutEntry> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val array = JSONArray(indexFile.readText())
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id").ifEmpty { return@mapNotNull null }
                LutEntry(
                    id = id,
                    displayName = item.optString("displayName", id),
                    size = item.optInt("size", 33),
                    importedAtMillis = item.optLong("importedAtMillis", 0L),
                )
            }
        } catch (error: IOException) {
            emptyList()
        } catch (error: JSONException) {
            emptyList()
        }
    }

    private fun writeIndex(entries: List<LutEntry>) {
        directory.mkdirs()
        val array = JSONArray()
        val sorted = entries.sortedByDescending { it.importedAtMillis }
        for (entry in sorted) {
            array.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("displayName", entry.displayName)
                    put("size", entry.size)
                    put("importedAtMillis", entry.importedAtMillis)
                },
            )
        }
        indexFile.writeText(array.toString(2))
        index.set(sorted)
    }

    private fun stableId(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.take(6).joinToString("") { byte -> "%02x".format(byte) }
    }

    companion object {
        private const val CACHE_SIZE = 4
    }
}
