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
class PhotoFileStore(private val root: File) {

    private val stagingRoot = File(root, STAGING_DIR)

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

    private fun move(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (error: AtomicMoveNotSupportedException) {
            if (!source.renameTo(target)) {
                throw IllegalStateException("无法提交照片暂存目录：${source.name}", error)
            }
        }
    }

    companion object {
        const val STAGING_DIR = ".staging"
    }
}
