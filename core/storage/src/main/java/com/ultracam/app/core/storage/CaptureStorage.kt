package com.ultracam.app.core.storage

import android.content.Context
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.gallery.SidecarCodec
import com.ultracam.app.core.model.RoleOriginals
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 原图与 sidecar 的私有存储。
 *
 * 放在 `filesDir/captures/<captureId>/`：不进相册（不污染用户视野），
 * 但也不随成片一起被系统清理，保证「再编辑」永远有原片可用。
 */
class CaptureStorage(context: Context) {

    private val root = File(context.filesDir, "captures")
    private val store = RoleOriginalStore(root)

    /** 照片发布事务与相册再编辑共用同一份 `captures/`，避免原图写进两个根。 */
    val photoStore = PhotoFileStore(root)

    fun newCaptureId(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return "uc_$stamp"
    }

    fun saveOriginals(captureId: String, originals: RoleOriginals): File = store.save(captureId, originals)

    fun saveSidecar(captureId: String, sidecar: CaptureSidecar) {
        File(store.directoryOf(captureId), RoleOriginalStore.SIDECAR_FILE).writeText(SidecarCodec.encode(sidecar))
    }

    fun loadOriginals(captureId: String): RoleOriginals? = store.load(captureId)

    fun loadSidecar(captureId: String): CaptureSidecar? {
        val file = File(store.directoryOf(captureId), RoleOriginalStore.SIDECAR_FILE)
        if (!file.exists()) return null
        return try {
            SidecarCodec.decode(file.readText())
        } catch (error: Throwable) {
            null
        }
    }

    fun delete(captureId: String) = store.delete(captureId)

    fun totalBytes(): Long = store.totalBytes()
}
