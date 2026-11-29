package com.ultracam.app

import android.content.Context
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraSession
import com.ultracam.app.core.camera.CameraXCapabilityProbe
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.FileStyleRepository
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.style.StyleRepository

/**
 * 显式依赖图。单模块应用只有十来个单例，手写比引入注解处理器更透明：
 * 构建脚本里少一个 KSP 环节，出问题也更容易定位。
 */
class AppGraph(context: Context) {

    private val appContext: Context = context.applicationContext

    val settings = AppSettings(appContext)
    val session = CameraSession(appContext)
    val probe: CameraCapabilityProbe = CameraXCapabilityProbe(appContext, session)
    val styleRepository: StyleRepository = FileStyleRepository(appContext)
    val captureStorage = CaptureStorage(appContext)
    val gallery = MediaStoreGallery(appContext)
    val pipeline = ImagePipeline(styleRepository)
    val heifExporter = HeifExporter(appContext)
    val controller = CameraController(appContext, session)
    val watchdog = SessionWatchdog()
    val rawCapturer = RawCapturer(appContext, session)
}
