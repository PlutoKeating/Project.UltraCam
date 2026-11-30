package com.ultracam.app.core.storage

import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.gallery.SidecarFormatException
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.io.IOException

/**
 * 按镜头角色保存原图：`back.jpg` / `front.jpg`。
 *
 * 旧的 `primary.jpg` / `secondary.jpg` 只有在 sidecar 明确写出 lens 角色、
 * 且两张原图都在时才能迁移；其余情况一律保留原文件并返回 null，绝不猜测角色。
 */
class RoleOriginalStore(private val root: File) {

    fun directoryOf(captureId: String): File {
        return File(root, safeName(captureId)).apply { mkdirs() }
    }

    fun existingDirectoryOf(captureId: String): File = File(root, safeName(captureId))

    fun save(captureId: String, originals: RoleOriginals): File {
        val directory = directoryOf(captureId)
        File(directory, BACK_FILE).writeBytes(originals.backJpeg)
        val frontFile = File(directory, FRONT_FILE)
        val front = originals.frontJpeg
        if (front != null) {
            frontFile.writeBytes(front)
        } else if (frontFile.exists()) {
            frontFile.delete()
        }
        return directory
    }

    fun load(captureId: String): RoleOriginals? {
        val directory = existingDirectoryOf(captureId)
        val backFile = File(directory, BACK_FILE)
        if (backFile.exists()) {
            val frontFile = File(directory, FRONT_FILE)
            return RoleOriginals(backFile.readBytes(), if (frontFile.exists()) frontFile.readBytes() else null)
        }
        return migrateLegacy(directory, backFile)
    }

    private fun migrateLegacy(directory: File, backFile: File): RoleOriginals? {
        val primary = File(directory, PRIMARY_FILE)
        val secondary = File(directory, SECONDARY_FILE)
        if (!primary.exists() || !secondary.exists()) return null
        val sidecar = try {
            SidecarCodec.decode(File(directory, SIDECAR_FILE).readText())
        } catch (error: IOException) {
            return null
        } catch (error: SidecarFormatException) {
            return null
        }
        val (back, front) = when (sidecar.lensLabel) {
            "back" -> primary.readBytes() to secondary.readBytes()
            "front" -> secondary.readBytes() to primary.readBytes()
            else -> return null
        }
        backFile.writeBytes(back)
        File(directory, FRONT_FILE).writeBytes(front)
        return RoleOriginals(back, front)
    }

    fun delete(captureId: String) {
        existingDirectoryOf(captureId).deleteRecursively()
    }

    fun totalBytes(): Long = if (!root.exists()) {
        0L
    } else {
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        const val BACK_FILE = "back.jpg"
        const val FRONT_FILE = "front.jpg"
        const val PRIMARY_FILE = "primary.jpg"
        const val SECONDARY_FILE = "secondary.jpg"
        const val SIDECAR_FILE = "sidecar.json"

        /** 目录名只保留字母、数字与下划线，避免路径注入；空 ID 归入 `unknown`。 */
        fun safeName(captureId: String): String {
            val safeId = captureId.filter { it.isLetterOrDigit() || it == '_' }
            return safeId.ifEmpty { "unknown" }
        }
    }
}
