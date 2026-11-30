package com.ultracam.app.core.storage

import android.net.Uri
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.RoleOriginals

/**
 * 照片发布端口。
 *
 * 实现方负责把处理后的 JPEG 写进系统相册；失败时必须删除自己创建的 pending 行，
 * 不能把半成品留给相册扫描。
 */
interface PhotoPublisher {
    /**
     * 发布处理后的照片。
     *
     * [requireCaptureId] 为 true 时必须把 captureId 写进 EXIF 并严格校验发布行数；
     * 为 false 时 captureId 只是可选关联，写不进去也不应丢掉成片。
     */
    suspend fun publish(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        requireCaptureId: Boolean = true,
    ): Uri
}

/**
 * 照片落盘端口：把成片发布与「保留可再编辑原图」放在同一个事务里。
 *
 * feature 只依赖这个接口，不需要看到 core:storage 的录像实现所继承的 core:camera 类型。
 */
interface PhotoPersistence {
    suspend fun savePhoto(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originals: RoleOriginals?,
    ): Uri

    /**
     * 另存为：把新 captureId 引用到同一份原图集合，只写新的 sidecar，不复制原图。
     */
    suspend fun saveAsNew(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        originalSetId: String,
    ): Uri
}
