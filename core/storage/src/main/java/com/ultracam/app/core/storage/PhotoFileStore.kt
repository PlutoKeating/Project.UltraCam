package com.ultracam.app.core.storage

import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 照片私有产物的两阶段落盘。
 *
 * 原图与 sidecar 先写进 `root/.staging/<captureId>`，只有 MediaStore 发布成功后
 * 才原子 rename 成 `root/<captureId>`；发布失败时 [rollback] 只删除暂存目录，
 * 已经提交的数据永远不受影响。
 */
class PhotoFileStore(internal val root: File) {

    private val stagingRoot = File(root, STAGING_DIR)
    private val corruptRoot = File(root, CORRUPT_DIR)

    /** 把角色原图与 sidecar 写进暂存目录；写入中途失败会清掉本次暂存。 */
    fun stage(captureId: String, originals: RoleOriginals, sidecar: CaptureSidecar): File {
        val store = RoleOriginalStore(stagingRoot)
        val staged = store.directoryOf(captureId)
        return try {
            store.save(captureId, originals)
            File(staged, RoleOriginalStore.SIDECAR_FILE)
                .writeText(SidecarCodec.encode(sidecar))
            staged
        } catch (error: Throwable) {
            runCatching { staged.deleteRecursively() }
            throw error
        }
    }

    /**
     * 只为「另存为」的新 captureId 暂存 sidecar，不复制原图。
     *
     * 原图集合由引用账本按 originalSetId 共享；这里只把一个 capture 自己的
     * 再编辑设置落到私有目录，避免复制整份 JPEG。
     */
    fun stageMetadata(captureId: String, sidecar: CaptureSidecar): File {
        val staged = File(stagingRoot, RoleOriginalStore.safeName(captureId))
        return try {
            check(staged.mkdirs() || staged.isDirectory) { "无法创建照片暂存目录：${staged.name}" }
            File(staged, RoleOriginalStore.SIDECAR_FILE).writeText(SidecarCodec.encode(sidecar))
            staged
        } catch (error: Throwable) {
            runCatching { staged.deleteRecursively() }
            throw error
        }
    }

    /**
     * 把暂存目录搬成正式 capture 目录。
     *
     * 重复 commit 是幂等的：暂存已不存在但正式目录已存在时直接返回。
     * 暂存与正式目录都不存在说明调用方状态错误，必须显式失败而不是假装成功。
     */
    fun commit(staged: File) {
        val target = committedTarget(staged)
        if (!staged.exists()) {
            if (target.exists()) return
            throw IllegalStateException("没有可提交的照片暂存目录：${staged.name}")
        }
        if (target.exists()) {
            // 同一 captureId 的新暂存不能覆盖已经提交的原图，否则旧成片会失去可再编辑能力。
            throw IllegalStateException("照片目录已存在，拒绝覆盖：${target.name}")
        }
        target.parentFile?.mkdirs()
        move(staged, target)
        removeEmptyStagingRoot()
    }

    /** 只清理暂存目录；正式目录（已提交数据）绝不删除。 */
    fun rollback(staged: File?) {
        if (staged == null) return
        if (!isInStaging(staged)) return
        if (!staged.exists()) {
            removeEmptyStagingRoot()
            return
        }
        if (!staged.deleteRecursively()) {
            throw IllegalStateException("无法清理照片暂存目录：${staged.name}")
        }
        removeEmptyStagingRoot()
    }

    /** 已提交的 capture 目录（不含 `.staging` / `.corrupt` 等内部目录）。 */
    fun committedDirectories(): List<File> = directories(root)

    /** 崩溃后残留的暂存事务目录。 */
    fun stagingDirectories(): List<File> = directories(stagingRoot)

    fun committedDirectory(captureId: String): File =
        File(root, RoleOriginalStore.safeName(captureId))

    /**
     * 是否含有可再编辑的原图，或可迁移的 v1 单摄原图；
     * 只有 sidecar 的共享 capture 返回 false。
     */
    fun hasOriginals(directory: File): Boolean {
        val back = File(directory, RoleOriginalStore.BACK_FILE)
        if (back.isFile && back.length() > 0L) return true
        // 升级前的 primary/secondary 仍可迁移；单摄只有 primary.jpg 也必须视为有效。
        // 前置/无法判定时只是只读，绝不因为缺少 back.jpg 就被隔离。
        return LEGACY_ORIGINAL_FILES.any { name ->
            val file = File(directory, name)
            file.isFile && file.length() > 0L
        }
    }

    /** 目录里是否有任意原始图像文件（后置或前置）；用来区分损坏原图与纯 sidecar 目录。 */
    fun hasOriginalFiles(directory: File): Boolean =
        ORIGINAL_FILES.any { File(directory, it).isFile }

    /** sidecar 存在但无法解析时返回 true；不存在或可读都返回 false。 */
    fun sidecarCorruption(captureId: String): Boolean {
        val file = File(committedDirectory(captureId), RoleOriginalStore.SIDECAR_FILE)
        if (!file.isFile) return false
        return try {
            SidecarCodec.decode(file.readText())
            false
        } catch (error: Exception) {
            true
        }
    }

    fun deleteCommitted(captureId: String) {
        val directory = committedDirectory(captureId)
        if (directory.exists()) {
            check(directory.deleteRecursively()) { "无法删除照片目录：${directory.name}" }
        }
    }

    /** 把损坏的原图目录整体移入 `.corrupt`，保留字节供诊断。 */
    fun quarantineCommitted(directory: File): File {
        check(isCommitted(directory)) { "只能隔离已提交的照片目录：${directory.absolutePath}" }
        check(directory.exists()) { "照片目录不存在：${directory.name}" }
        corruptRoot.mkdirs()
        var target = File(corruptRoot, directory.name)
        if (target.exists()) {
            target = File(corruptRoot, "${directory.name}.${System.currentTimeMillis()}")
        }
        move(directory, target)
        return target
    }

    /** 读取一个 capture 自己的 sidecar；共享原图由调用方回退到原图集合目录。 */
    fun loadSidecar(captureId: String): CaptureSidecar? {
        val file = File(committedDirectory(captureId), RoleOriginalStore.SIDECAR_FILE)
        if (!file.isFile) return null
        return try {
            SidecarCodec.decode(file.readText())
        } catch (error: Throwable) {
            null
        }
    }

    private fun directories(parent: File): List<File> {
        if (!parent.isDirectory) return emptyList()
        return parent.listFiles()
            .orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name }
    }

    private fun removeEmptyStagingRoot() {
        // delete() 只会移除空目录；还有别的暂存事务时安全失败。
        if (stagingRoot.listFiles().isNullOrEmpty()) {
            stagingRoot.delete()
        }
    }

    private fun committedTarget(staged: File): File {
        check(isInStaging(staged)) {
            "只能提交暂存目录：${staged.absolutePath}"
        }
        return File(root, staged.name)
    }

    private fun isInStaging(staged: File): Boolean =
        staged.parentFile?.canonicalFile == stagingRoot.canonicalFile

    private fun isCommitted(directory: File): Boolean =
        directory.parentFile?.canonicalFile == root.canonicalFile

    private fun move(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (error: AtomicMoveNotSupportedException) {
            if (!source.renameTo(target)) {
                throw IllegalStateException("无法移动照片目录：${source.name}", error)
            }
        }
    }

    companion object {
        const val STAGING_DIR = ".staging"
        const val CORRUPT_DIR = ".corrupt"

        private val ORIGINAL_FILES = listOf(
            RoleOriginalStore.BACK_FILE,
            RoleOriginalStore.FRONT_FILE,
            RoleOriginalStore.PRIMARY_FILE,
            RoleOriginalStore.SECONDARY_FILE,
        )

        private val LEGACY_ORIGINAL_FILES = listOf(
            RoleOriginalStore.PRIMARY_FILE,
            RoleOriginalStore.SECONDARY_FILE,
        )
    }
}
