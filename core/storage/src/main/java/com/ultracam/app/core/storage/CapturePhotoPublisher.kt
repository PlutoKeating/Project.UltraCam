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
    suspend fun publish(jpeg: ByteArray, captureId: String, sidecar: CaptureSidecar): Uri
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
}
