package com.ultracam.app.core.storage

import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.gallery.SidecarFormatException
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.io.IOException

/**
 * 按镜头角色保存原图：`back.jpg` / `front.jpg`。
 *
 * 旧的 `primary.jpg` / `secondary.jpg` 只有在 sidecar 能明确判定角色时才迁移；
 * v1 单摄只写 `primary.jpg`，`lensLabel=="back"` 时迁移成后置原图；前置或无法
 * 判定时保留原文件只读，绝不猜测角色，也绝不让恢复把它当损坏原图隔离。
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
        if (!primary.isFile) return null
        val sidecar = try {
            SidecarCodec.decode(File(directory, SIDECAR_FILE).readText())
        } catch (error: IOException) {
            return null
        } catch (error: SidecarFormatException) {
            return null
        }
        if (secondary.isFile) {
            // 空 primary 说明 legacy 写入中断；保留原文件只读，不伪造一张空 back。
            if (primary.length() == 0L) return null
            val (back, front) = when (sidecar.lensLabel) {
                "back" -> primary.readBytes() to secondary.readBytes()
                "front" -> secondary.readBytes() to primary.readBytes()
                else -> return null
            }
            backFile.writeBytes(back)
            File(directory, FRONT_FILE).writeBytes(front)
            return RoleOriginals(back, front)
        }
        // v1 单摄只写 primary.jpg。只有 sidecar 明确是后置时才迁移；
        // 前置/无法判定时保留原文件只读，绝不猜测角色或隔离。
        if (sidecar.lensLabel != "back") return null
        val back = primary.readBytes()
        if (back.isEmpty()) return null
        backFile.writeBytes(back)
        return RoleOriginals(back, null)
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
