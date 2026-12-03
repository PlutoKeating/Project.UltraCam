package com.ultracam.app

import android.content.Context
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraHandoff
import com.ultracam.app.core.camera.ConcurrentStillCapturer
import com.ultracam.app.core.camera.CameraSession
import com.ultracam.app.core.camera.CameraXCapabilityProbe
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingServiceLocator
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.RecordingWakeLock
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.RecordingRecovery
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureFileStore
import com.ultracam.app.core.storage.CapturePersistenceService
import com.ultracam.app.core.storage.CaptureRecoveryReport
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.FileStyleRepository
import com.ultracam.app.core.storage.HeifEncoderProbe
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.VideoRecoveryInspector
import com.ultracam.app.core.style.StyleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * 多模块应用的组装层：只创建进程级单例，并把它们注入各 feature 的 ViewModel。
 * 手写依赖图不引入注解处理器，模块边界与对象生命周期都保持显式。
 */
class AppGraph(context: Context) {

    private val appContext: Context = context.applicationContext

    val settings = AppSettings(appContext)
    val session = CameraSession(appContext)
    private val heifEncoderProbe = HeifEncoderProbe(appContext)
    val probe: CameraCapabilityProbe = CameraXCapabilityProbe(
        appContext,
        session,
        heifExportAvailable = { heifEncoderProbe.status().available },
    )
    val styleRepository: StyleRepository = FileStyleRepository(appContext)
    val captureStorage = CaptureStorage(appContext)
    val gallery = MediaStoreGallery(appContext, captureStorage.photoMutex)
    val gainmapInspector = AndroidGainmapInspector()
    val pipeline = ImagePipeline(styleRepository, gainmapInspector)
    val heifExporter = HeifExporter(appContext, captureStorage.photoMutex)
    val controller = CameraController(appContext, session)
    val cameraHandoff = CameraHandoff(session, controller)
    val concurrentStill = ConcurrentStillCapturer(appContext)
    val watchdog = SessionWatchdog()
    val rawCapturer = RawCapturer(appContext, session)

    val videoInspector = VideoRecoveryInspector(appContext)
    val notificationFactory = AppRecordingNotificationFactory(appContext)
    val recordingPersistence = CapturePersistenceService(
        CaptureFileStore(File(appContext.filesDir, "recordings"), videoInspector),
        gallery,
        captureStorage.photoStore,
        references = captureStorage.references,
        photoLock = captureStorage.photoMutex,
    )
    val recordingCoordinator = RecordingSessionCoordinator(
        controller = controller,
        persistence = recordingPersistence,
        notifications = notificationFactory,
        wakeLock = RecordingWakeLock(appContext),
        inspector = videoInspector,
    )
    val recordingLocator: RecordingServiceLocator =
        RecordingServiceLocatorImpl(recordingCoordinator, notificationFactory)

    private val mutableRecoveries = MutableStateFlow(emptyList<RecordingRecovery>())
    val recordingRecoveries: StateFlow<List<RecordingRecovery>> = mutableRecoveries.asStateFlow()

    private val mutableCaptureRecovery = MutableStateFlow(CaptureRecoveryReport())
    val captureRecovery: StateFlow<CaptureRecoveryReport> = mutableCaptureRecovery.asStateFlow()

    fun submitRecoveries(results: List<RecordingRecovery>) {
        mutableRecoveries.value = results
    }

    fun submitCaptureRecovery(report: CaptureRecoveryReport) {
        mutableCaptureRecovery.value = report
    }
}
