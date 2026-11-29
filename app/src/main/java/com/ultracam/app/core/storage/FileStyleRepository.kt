package com.ultracam.app.core.storage

import android.content.Context
import android.net.Uri
import com.ultracam.app.core.style.CubeFormatException
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.CubeParser
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * .cube 落地实现：文件存在 `filesDir/luts/`，索引存在 `filesDir/luts/index.json`。
 *
 * 解析结果按最近使用缓存 4 个（65³ 的 LUT 约占 3 MB），避免每次切换风格都重新解析。
 */
class FileStyleRepository(private val context: Context) : StyleRepository {

    private val directory: File by lazy { File(context.filesDir, "luts").apply { mkdirs() } }
    private val indexFile: File by lazy { File(directory, "index.json") }
    private val mutex = Mutex()

    private val cache = object : LinkedHashMap<String, CubeLut>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CubeLut>): Boolean =
            size > CACHE_SIZE
    }

    override fun presets(): List<StylePreset> = StylePresets.ALL

    override fun lut(id: String?): CubeLut? {
        if (id.isNullOrEmpty()) return null
        synchronized(cache) {
            cache[id]?.let { return it }
        }
        val file = File(directory, "$id.cube")
        if (!file.exists()) return null
        val parsed = try {
            CubeParser.parse(file.readText(), id = id)
        } catch (error: Throwable) {
            return null
        }
        synchronized(cache) { cache[id] = parsed }
        return parsed
    }

    override fun importedLuts(): List<LutEntry> = readIndex()

    override suspend fun importCube(source: CubeSource): LutEntry = withContext(Dispatchers.IO) {
        val text = source.readText()
        val id = stableId(text)
        mutex.withLock {
            // 先解析再落盘：格式不对的文件绝不进入资源目录。
            val lut = CubeParser.parse(text, id = id)
            val target = File(directory, "$id.cube")
            target.writeText(text)
            val entry = LutEntry(
                id = id,
                displayName = source.displayName.substringAfterLast('/').ifEmpty { "LUT" },
                size = lut.size,
                importedAtMillis = System.currentTimeMillis(),
            )
            val entries = readIndex().filterNot { it.id == id } + entry
            writeIndex(entries)
            synchronized(cache) { cache[id] = lut }
            entry
        }
    }

    override fun deleteImported(id: String) {
        File(directory, "$id.cube").delete()
        synchronized(cache) { cache.remove(id) }
        writeIndex(readIndex().filterNot { it.id == id })
    }

    fun readUri(uri: Uri): String = context.contentResolver.openInputStream(uri)?.use {
        it.reader().readText()
    } ?: throw IllegalArgumentException("无法读取所选文件")

    fun cubeSourceOf(uri: Uri, displayName: String): CubeSource = object : CubeSource {
        override val displayName: String = displayName
        override suspend fun readText(): String = withContext(Dispatchers.IO) { readUri(uri) }
    }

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
        } catch (error: Throwable) {
            emptyList()
        }
    }

    private fun writeIndex(entries: List<LutEntry>) {
        val array = JSONArray()
        for (entry in entries.sortedByDescending { it.importedAtMillis }) {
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
    }

    private fun stableId(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.take(6).joinToString("") { byte -> "%02x".format(byte) }
    }

    companion object {
        private const val CACHE_SIZE = 4

        fun ensureReadable(text: String): CubeLut = CubeParser.parse(text)

        fun validateExtension(displayName: String) {
            if (!displayName.lowercase().endsWith(".cube")) {
                throw CubeFormatException("请选择 .cube 文件")
            }
        }
    }
}
