package com.ultracam.app.core.storage

import android.content.Context
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.gallery.SidecarCodec
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CaptureOriginals(
    val primaryJpeg: ByteArray,
    val secondaryJpeg: ByteArray?,
)

/**
 * 原图与 sidecar 的私有存储。
 *
 * 放在 `filesDir/captures/<captureId>/`：不进相册（不污染用户视野），
 * 但也不随成片一起被系统清理，保证「再编辑」永远有原片可用。
 */
class CaptureStorage(context: Context) {

    private val root = File(context.filesDir, "captures")

    fun newCaptureId(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return "uc_$stamp"
    }

    fun saveOriginals(captureId: String, primary: ByteArray, secondary: ByteArray?): File {
        val directory = directoryOf(captureId)
        File(directory, PRIMARY_FILE).writeBytes(primary)
        val secondaryFile = File(directory, SECONDARY_FILE)
        if (secondary != null) {
            secondaryFile.writeBytes(secondary)
        } else if (secondaryFile.exists()) {
            secondaryFile.delete()
        }
        return directory
    }

    fun saveSidecar(captureId: String, sidecar: CaptureSidecar) {
        File(directoryOf(captureId), SIDECAR_FILE).writeText(SidecarCodec.encode(sidecar))
    }

    fun loadOriginals(captureId: String): CaptureOriginals? {
        val directory = directoryOf(captureId)
        val primaryFile = File(directory, PRIMARY_FILE)
        if (!primaryFile.exists()) return null
        val secondaryFile = File(directory, SECONDARY_FILE)
        return CaptureOriginals(
            primaryJpeg = primaryFile.readBytes(),
            secondaryJpeg = if (secondaryFile.exists()) secondaryFile.readBytes() else null,
        )
    }

    fun loadSidecar(captureId: String): CaptureSidecar? {
        val file = File(directoryOf(captureId), SIDECAR_FILE)
        if (!file.exists()) return null
        return try {
            SidecarCodec.decode(file.readText())
        } catch (error: Throwable) {
            null
        }
    }

    fun delete(captureId: String) {
        directoryOf(captureId).deleteRecursively()
    }

    fun totalBytes(): Long = if (!root.exists()) {
        0L
    } else {
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun directoryOf(captureId: String): File {
        val safeId = captureId.filter { it.isLetterOrDigit() || it == '_' }
        return File(root, safeId.ifEmpty { "unknown" }).apply { mkdirs() }
    }

    companion object {
        private const val PRIMARY_FILE = "primary.jpg"
        private const val SECONDARY_FILE = "secondary.jpg"
        private const val SIDECAR_FILE = "sidecar.json"
    }
}
