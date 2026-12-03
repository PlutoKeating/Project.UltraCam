package com.ultracam.app.core.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.cameraId
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.ConcurrentCamera.SingleCameraConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.core.UseCaseGroup
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraIds
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.CaptureResolution
import com.ultracam.app.core.model.CaptureResolutionPolicy
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Shot
import java.io.File
import java.util.concurrent.Executor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class FlashSetting { AUTO, ON, OFF }

internal fun recordingQualitySelector(): QualitySelector = QualitySelector.from(
    Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD),
)

internal class CurrentRecording<T> {
    private var generation = 0L
    var current: T? = null
        private set

    fun reserve(): Long = ++generation

    fun attach(token: Long, value: T): Boolean {
        if (token != generation) return false
        current = value
        return true
    }

    fun clear(token: Long): Boolean {
        if (token != generation) return false
        generation++
        current = null
        return true
    }

    fun current(token: Long): T? = current.takeIf { token == generation }

    fun requestStop(token: Long, stop: (T) -> Unit): Boolean {
        val active = current(token) ?: return false
        stop(active)
        return true
    }

    fun invalidate(): T? {
        generation++
        return current.also { current = null }
    }
}

data class DualVideoProcessingFailure(
    val sessionId: Long,
    val cause: Throwable,
)

internal class DualVideoFailureState {
    private val mutableFailure = MutableStateFlow<DualVideoProcessingFailure?>(null)
    val failure: StateFlow<DualVideoProcessingFailure?> = mutableFailure.asStateFlow()
    private var sessionId = 0L

    @Synchronized
    fun beginSession(): Long = ++sessionId

    @Synchronized
    fun invalidateSession() {
        sessionId++
    }

    @Synchronized
    fun report(sourceSessionId: Long, cause: Throwable): DualVideoProcessingFailure? {
        if (sourceSessionId != sessionId) return null
        return DualVideoProcessingFailure(sourceSessionId, cause).also { mutableFailure.value = it }
    }

    @Synchronized
    fun acknowledge(expected: DualVideoProcessingFailure): Boolean {
        if (mutableFailure.value !== expected) return false
        mutableFailure.value = null
        return true
    }
}

enum class PreviewSlot { MAIN, PIP, COMPOSITE }

interface CameraPreviewHost {
    fun previewView(slot: PreviewSlot): PreviewView
}

class CaptureFailure(
    message: String,
    cause: Throwable? = null,
    val recoverable: Boolean = false,
) : Exception(message, cause)

/**
 * CameraX 会话编排：单摄 / 双摄并发 / 顺序拍摄 / 合成录制。
 *
 * 约定：
 * - 所有 bind/unbind 都在主线程；
 * - 拍照回调里的字节拷贝放到 IO；
 * - 双摄绑定失败一律抛 [CaptureFailure]，由上层按降级阶梯处理，绝不静默降级。
 */
class CameraController(
    private val context: Context,
    private val session: CameraSession,
    captureDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : RecordingCameraPort {

    private val captureExecutor = captureDispatcher.asExecutor()
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)
    private val manualController = ManualController(context)

    private var provider: ProcessCameraProvider? = null
    private var concurrentCamera: ConcurrentCamera? = null
    private var boundIds: CameraIds? = null
    var activeCamera: Camera? = null
        private set

    private var mainCapture: ImageCapture? = null
    private var pipCapture: ImageCapture? = null
    private var mainRole: LensRole = LensRole.BACK
    private var pipRole: LensRole = LensRole.FRONT
    private var boundMode: CaptureMode = CaptureMode.SINGLE_BACK

    private var videoCapture: VideoCapture<Recorder>? = null
    private var dualVideo: DualVideoProcessor? = null
    private val recordings = CurrentRecording<Recording>()
    private val dualVideoFailures = DualVideoFailureState()
    val videoProcessingFailure: StateFlow<DualVideoProcessingFailure?> = dualVideoFailures.failure

    fun acknowledgeVideoProcessingFailure(failure: DualVideoProcessingFailure): Boolean =
        dualVideoFailures.acknowledge(failure)

    /**
     * 并发会话真实绑定成功后的验证回调。默认登记进程级验证事实，
     * 让能力探测把 DECLARED 提升为 VERIFIED；调用方可覆盖为额外 UI 更新。
     */
    var onConcurrentVerified: (ConcurrentPair) -> Unit = {
        ConcurrentVerificationRegistry.markVerified(it)
    }

    // 稳定的 Preview：页面 detach 只替换 SurfaceProvider，绝不 unbind/rebind。
    private var mainPreview: Preview? = null
    private var pipPreview: Preview? = null
    private var videoPreview: Preview? = null
    private val attachedViews = mutableMapOf<PreviewSlot, PreviewView>()

    val mode: CaptureMode get() = boundMode
    val primaryRole: LensRole get() = mainRole

    /**
     * 本会话真正绑定的物理相机。并发时按探测出的真实 camera ID 返回前后两台，
     * 单摄时返回当前 Camera；看门狗必须观察这里而不是并发适配器 Camera。
     */
    @OptIn(ExperimentalCamera2Interop::class)
    val activeCameraInfos: List<CameraInfo>
        get() {
            val ids = boundIds
            if (ids != null && boundMode == CaptureMode.CONCURRENT) {
                return listOfNotNull(infoForId(ids.backId), infoForId(ids.frontId))
            }
            return activeCamera?.cameraInfo?.let(::listOf) ?: emptyList()
        }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun infoForId(id: String): CameraInfo? = provider?.availableCameraInfos
        ?.firstOrNull { info ->
            try {
                info.cameraId == id
            } catch (throwable: Throwable) {
                false
            }
        }
        .also { info ->
            if (info == null) {
                Log.w(
                    TAG,
                    "按 cameraId 未找到物理相机：$id（可用 ${provider?.availableCameraInfos?.size ?: 0}）",
                )
            }
        }

    // ---------------------------------------------------------------- 照片

    suspend fun openPhoto(
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        mode: CaptureMode,
        pair: ConcurrentPair?,
        layout: CompositeLayout,
        capabilities: CameraCapabilities,
        ultraHdr: Boolean = false,
    ): CaptureMode = session.withLease {
        releaseLocked()
        val cameraProvider = session.provider()
        provider = cameraProvider
        cameraProvider.unbindAll()
        // 尺寸与画幅由策略统一裁决：并发等比例收进 1920×1440，单摄/顺序取传感器上限。
        val resolution = photoResolution(mode, pair, capabilities)

        when (mode) {
            CaptureMode.CONCURRENT -> {
                if (pair == null) {
                    throw CaptureFailure("本机没有可用的前后并发行，无法开启双摄", recoverable = true)
                }
                bindConcurrent(cameraProvider, owner, host, pair, layout, resolution)
                boundMode = CaptureMode.CONCURRENT
            }

            CaptureMode.SEQUENTIAL -> {
                bindSingle(cameraProvider, owner, host, primaryRoleOf(layout), resolution, ultraHdr)
                boundMode = CaptureMode.SEQUENTIAL
            }

            CaptureMode.SINGLE_BACK -> {
                bindSingle(cameraProvider, owner, host, LensRole.BACK, resolution, ultraHdr)
                boundMode = CaptureMode.SINGLE_BACK
            }
        }
        boundMode
    }

    /**
     * 顺序拍摄翻转镜头：解绑重挂，保留当前取景布局。
     *
     * `ultraHdr` 必须与会话的 HDR 决策保持一致；否则翻转/恢复取景后第二路会退回
     * 普通 JPEG，而 [CaptureViewModel] 仍以为整个会话都是 HDR。
     */
    suspend fun bindLens(
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        role: LensRole,
        capabilities: CameraCapabilities,
        ultraHdr: Boolean = false,
    ) = session.withLease {
        val cameraProvider = provider ?: session.provider().also { provider = it }
        cameraProvider.unbindAll()
        // 顺序拍摄的每一路都按各自传感器上限申请，不沿用上一路的尺寸。
        val resolution = photoResolution(CaptureMode.SEQUENTIAL, null, capabilities)
        bindSingle(cameraProvider, owner, host, role, resolution, ultraHdr)
    }

    private fun bindSingle(
        cameraProvider: ProcessCameraProvider,
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        role: LensRole,
        resolution: CaptureResolution,
        ultraHdr: Boolean = false,
    ) {
        val preview = Preview.Builder()
            .setTargetRotation(Surface.ROTATION_0)
            .build()
        val captureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector(resolution, role))
            .setTargetRotation(Surface.ROTATION_0)
        if (ultraHdr) {
            // JPEG_R：保留相机原生 HDR 增益图。这一档不做应用侧调色，否则增益图会丢。
            captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
        }
        val capture = captureBuilder.build()
        mainPreview = preview
        attachPreviewSurface(PreviewSlot.MAIN, host.previewView(PreviewSlot.MAIN))
        val group = UseCaseGroup.Builder()
            .addUseCase(preview)
            .addUseCase(capture)
            .build()
        activeCamera = cameraProvider.bindToLifecycle(owner, selectorFor(role), group)
        mainCapture = capture
        pipCapture = null
        mainRole = role
    }

    private fun bindConcurrent(
        cameraProvider: ProcessCameraProvider,
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        pair: ConcurrentPair,
        layout: CompositeLayout,
        resolution: CaptureResolution,
    ) {
        val primary = if (layout.primaryIsBack) LensRole.BACK else LensRole.FRONT
        val secondary = if (layout.primaryIsBack) LensRole.FRONT else LensRole.BACK
        val primaryId = if (primary == LensRole.BACK) pair.backId else pair.frontId
        val secondaryId = if (secondary == LensRole.BACK) pair.backId else pair.frontId

        val mainPreview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        val pipPreview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        val mainShot = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector(resolution, primary))
            .setTargetRotation(Surface.ROTATION_0)
            .build()
        val pipShot = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector(resolution, secondary))
            .setTargetRotation(Surface.ROTATION_0)
            .build()

        this.mainPreview = mainPreview
        this.pipPreview = pipPreview
        attachPreviewSurface(PreviewSlot.MAIN, host.previewView(PreviewSlot.MAIN))
        attachPreviewSurface(PreviewSlot.PIP, host.previewView(PreviewSlot.PIP))

        val mainGroup = UseCaseGroup.Builder()
            .addUseCase(mainPreview)
            .addUseCase(mainShot)
            .build()
        val pipGroup = UseCaseGroup.Builder()
            .addUseCase(pipPreview)
            .addUseCase(pipShot)
            .build()

        val configs = listOf(
            SingleCameraConfig(selectorForId(primaryId), mainGroup, owner),
            SingleCameraConfig(selectorForId(secondaryId), pipGroup, owner),
        )
        concurrentCamera = try {
            cameraProvider.bindToLifecycle(configs)
        } catch (error: IllegalArgumentException) {
            throw CaptureFailure(
                "本机拒绝了前后摄并发绑定：${error.message}",
                error,
                recoverable = true,
            )
        } catch (error: UnsupportedOperationException) {
            throw CaptureFailure(
                "相机正被其他应用占用，暂时无法开启双摄：${error.message}",
                error,
                recoverable = true,
            )
        }
        boundIds = cameraIdsFor(pair)
        activeCamera = concurrentCamera?.cameras?.firstOrNull()
        mainCapture = mainShot
        pipCapture = pipShot
        mainRole = primary
        pipRole = secondary
        onConcurrentVerified(pair)
    }

    /** 两路各自独立成功/失败：一路失败不取消另一路，成功帧一律交由汇总器保留。 */
    suspend fun captureBoth(flash: FlashSetting): CapturePairResult {
        val main = mainCapture ?: throw CaptureFailure("相机尚未就绪", recoverable = true)
        val pip = pipCapture ?: throw CaptureFailure("副摄尚未就绪", recoverable = true)
        applyFlash(main, flash)
        applyFlash(pip, flash)
        val (primary, secondary) = supervisorScope {
            val primaryDeferred = async { legOf(main, mainRole) }
            val secondaryDeferred = async { legOf(pip, pipRole) }
            primaryDeferred.await() to secondaryDeferred.await()
        }
        return CaptureResultAggregator.aggregate(primary, secondary)
    }

    private suspend fun legOf(capture: ImageCapture, role: LensRole): Result<Shot> = try {
        Result.success(take(capture, role))
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

    suspend fun captureOne(flash: FlashSetting): Shot {
        val capture = mainCapture ?: throw CaptureFailure("相机尚未就绪", recoverable = true)
        applyFlash(capture, flash)
        return take(capture, mainRole)
    }

    private suspend fun take(capture: ImageCapture, role: LensRole): Shot = take(role, capture::takePicture)

    internal suspend fun take(
        role: LensRole,
        takePicture: (Executor, ImageCapture.OnImageCapturedCallback) -> Unit,
    ): Shot {
        try {
            return withTimeoutOrNull(CAPTURE_TIMEOUT_MS) {
                awaitCaptureShot(role, captureExecutor, takePicture)
            } ?: throw CaptureFailure("拍照超时", recoverable = true)
        } catch (error: CaptureFailure) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw CaptureFailure("拍照失败：${error.message}", error, recoverable = true)
        }
    }

    // ---------------------------------------------------------------- 视频

    /** Bind fixed physical lens slots; the shared effect lays them out before Preview/Recorder diverge. */
    override suspend fun openVideo(
        owner: androidx.lifecycle.LifecycleOwner,
        pair: ConcurrentPair?,
        layout: CompositeLayout,
    ): Boolean = session.withLease {
        releaseLocked()
        val videoSessionId = dualVideoFailures.beginSession()
        val cameraProvider = session.provider()
        provider = cameraProvider
        cameraProvider.unbindAll()

        val recorder = Recorder.Builder()
            .setQualitySelector(recordingQualitySelector())
            .build()
        val video = VideoCapture.withOutput(recorder)
        val preview = Preview.Builder()
            .setTargetRotation(Surface.ROTATION_0)
            .build()
        videoPreview = preview
        applyAttachedSurface(PreviewSlot.COMPOSITE)
        videoCapture = video

        if (pair == null) {
            val singleGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(video)
                .build()
            activeCamera = cameraProvider.bindToLifecycle(
                owner,
                selectorFor(LensRole.BACK),
                singleGroup,
            )
            boundMode = CaptureMode.SINGLE_BACK
            mainRole = LensRole.BACK
            return@withLease false
        }

        val ids = cameraIdsFor(pair)
        video.targetRotation = Surface.ROTATION_0
        val processor = DualVideoProcessor(layout) { error ->
            dualVideoFailures.report(videoSessionId, error)
        }
        val group = UseCaseGroup.Builder()
            .addUseCase(preview)
            .addUseCase(video)
            .addEffect(DualVideoEffect(processor))
            .build()
        val configs = listOf(
            SingleCameraConfig(
                selectorForId(ids.backId),
                group,
                videoSlot(back = true),
                owner,
            ),
            SingleCameraConfig(
                selectorForId(ids.frontId),
                group,
                videoSlot(back = false),
                owner,
            ),
        )
        dualVideo = processor
        try {
            concurrentCamera = cameraProvider.bindToLifecycle(configs)
            // A provider that silently skips this effect would record the squeezed atlas.
            if (withTimeoutOrNull(5_000L) { processor.awaitWiring(); true } != true) {
                throw CaptureFailure("双摄视频合成 Surface 未就绪", recoverable = true)
            }
        } catch (error: Exception) {
            releaseLocked()
            if (error is CancellationException || error is CaptureFailure) throw error
            throw CaptureFailure("本机拒绝了合成录制绑定：${error.message}", error, recoverable = true)
        }
        boundIds = ids
        activeCamera = concurrentCamera?.cameras?.firstOrNull()
        boundMode = CaptureMode.CONCURRENT
        mainRole = primaryRoleOf(layout)
        // 只有照片并发绑定（ImageCapture）才验证并发 JPEG；Preview+VideoCapture
        // 的合成录像不能证明静态拍照格式。
        true
    }

    /**
     * 把 CameraX 事件映射成信号流。输出直接写调用方给的 `.partial`：
     * MediaStore 发布与事务全部交给 RecordingPersistence，页面/Service 退出都不影响写入。
     */
    override fun startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal> = callbackFlow {
        val video = videoCapture ?: throw CaptureFailure("录制尚未就绪", recoverable = true)
        val processor = dualVideo
        processor?.failureOrNull()?.let { error ->
            throw CaptureFailure("双摄视频合成失败：${error.message}", error, recoverable = true)
        }
        val options = FileOutputOptions.Builder(file).build()
        var prepared = video.output.prepareRecording(context, options)
        if (
            withAudio &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            prepared = prepared.withAudioEnabled()
        }
        val token = recordings.reserve()
        val started = prepared.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> trySend(RecordingSignal.Started)
                is VideoRecordEvent.Status -> trySend(
                    RecordingSignal.Status(event.recordingStats.recordedDurationNanos),
                )

                is VideoRecordEvent.Finalize -> {
                    trySend(
                        RecordingSignal.Finalized(
                            file,
                            if (event.hasError()) event.error else 0,
                        ),
                    )
                    recordings.clear(token)
                    close()
                }
            }
        }
        recordings.attach(token, started)
        val processingFailure = processor?.let { activeProcessor ->
            launch {
                activeProcessor.awaitFailure()
                recordings.requestStop(token) { it.stop() }
            }
        }
        awaitClose {
            processingFailure?.cancel()
            // 采集端取消绝不调用 Recording.stop()：停止只由 stopRecording() 显式请求，
            // 且强引用保持到 Finalize 到达，避免半途取消导致 partial 不可恢复。
        }
    }

    /** 只发出停止请求；Finalize 与持久化仍由 coordinator 在 Service 生命周期内等待。 */
    override suspend fun stopRecording() {
        val active = recordings.current ?: throw CaptureFailure("当前没有在录制", recoverable = true)
        active.stop()
    }

    // ---------------------------------------------------------------- 稳定 Surface

    /** 页面 attach 或 Service 进入 STARTING 时调用；只替换 SurfaceProvider，不重建会话。 */
    fun attachPreviewSurface(slot: PreviewSlot, view: PreviewView) {
        attachedViews[slot] = view
        previewFor(slot)?.setSurfaceProvider(view.surfaceProvider)
    }

    /** 页面 detach 时调用：CameraX 的 null provider 表示摘掉 Surface，相机与录制照常运行。 */
    fun detachPreviewSurface(slot: PreviewSlot) {
        attachedViews.remove(slot)
        previewFor(slot)?.setSurfaceProvider(null)
    }

    private fun applyAttachedSurface(slot: PreviewSlot) {
        val view = attachedViews[slot] ?: return
        previewFor(slot)?.setSurfaceProvider(view.surfaceProvider)
    }

    private fun previewFor(slot: PreviewSlot): Preview? = when (slot) {
        PreviewSlot.MAIN -> mainPreview
        PreviewSlot.PIP -> pipPreview
        PreviewSlot.COMPOSITE -> videoPreview
    }

    suspend fun updateComposition(layout: CompositeLayout) = withContext(Dispatchers.Main) {
        val processor = dualVideo ?: return@withContext
        processor.layout = layout
        mainRole = primaryRoleOf(layout)
    }

    private fun videoSlot(back: Boolean) = CompositionSettings.Builder()
        .setScale(.5f, 1f).setOffset(if (back) -.5f else .5f, 0f).setAlpha(1f).build()

    // ---------------------------------------------------------------- 交互

    fun manualRanges(): ManualRanges? = manualController.ranges(activeCamera)

    suspend fun applyManual(settings: ManualSettings) {
        manualController.apply(activeCamera, settings)
    }

    fun setTorch(enabled: Boolean) {
        activeCamera?.cameraControl?.enableTorch(enabled)
    }

    fun setZoom(ratio: Float) {
        val camera = activeCamera ?: return
        val info = camera.cameraInfo
        val min = info.zoomState.value?.minZoomRatio ?: 1f
        val max = info.zoomState.value?.maxZoomRatio ?: 1f
        camera.cameraControl.setZoomRatio(ratio.coerceIn(min, max))
    }

    fun focus(x: Float, y: Float) {
        val camera = activeCamera ?: return
        val view = attachedViews[PreviewSlot.MAIN] ?: return
        val point = view.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
            .setAutoCancelDuration(FOCUS_AUTO_CANCEL_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    // ---------------------------------------------------------------- 生命周期

    override suspend fun release() = session.withLease { releaseLocked() }

    /** 只能由已经持租约的入口调用，禁止嵌套 [CameraSession.withLease]。 */
    internal fun releaseLocked() {
        dualVideoFailures.invalidateSession()
        recordings.invalidate()?.stop()
        provider?.unbindAll()
        concurrentCamera = null
        boundIds = null
        activeCamera = null
        mainCapture = null
        pipCapture = null
        videoCapture = null
        dualVideo?.close()
        dualVideo = null
        // attachedViews 故意保留：页面仍附着时重开会话可以立即恢复 SurfaceProvider。
        mainPreview = null
        pipPreview = null
        videoPreview = null
    }

    private fun applyFlash(capture: ImageCapture, flash: FlashSetting) {
        capture.flashMode = when (flash) {
            FlashSetting.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashSetting.ON -> ImageCapture.FLASH_MODE_ON
            FlashSetting.OFF -> ImageCapture.FLASH_MODE_OFF
        }
    }

    /**
     * 策略入参：单摄/顺序使用 CameraX 真正会绑定的物理相机 ID，避免多后置机型
     * 按 facing 取到另一台镜头；并发上限仍以 pair 的声明为准。
     */
    private fun photoResolution(
        mode: CaptureMode,
        pair: ConcurrentPair?,
        capabilities: CameraCapabilities,
    ): CaptureResolution = CaptureResolutionPolicy.resolve(
        mode = mode,
        pair = pair,
        cameras = capabilities.cameras,
        backId = if (mode == CaptureMode.CONCURRENT) null else cameraIdFor(LensRole.BACK),
        frontId = if (mode == CaptureMode.CONCURRENT) null else cameraIdFor(LensRole.FRONT),
    )

    private fun resolutionSelector(
        resolution: CaptureResolution,
        role: LensRole,
    ) = photoResolutionSelector(resolution.forRole(role), resolution.aspectForRole(role))

    @OptIn(ExperimentalCamera2Interop::class)
    private fun cameraIdFor(role: LensRole): String? {
        val infos = provider?.availableCameraInfos.orEmpty()
        val match = selectorFor(role).filter(infos).firstOrNull() ?: return null
        return try {
            match.cameraId
        } catch (throwable: Throwable) {
            null
        }
    }

    private fun selectorFor(role: LensRole): CameraSelector = when (role) {
        LensRole.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
        LensRole.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
    }

    private fun selectorForId(cameraId: String): CameraSelector =
        Camera2Interop.getCameraSelectorFromCameraId(cameraId)

    private fun primaryRoleOf(layout: CompositeLayout): LensRole =
        if (layout.primaryIsBack) LensRole.BACK else LensRole.FRONT

    companion object {
        private const val TAG = "UltraCam:Camera"
        private const val CAPTURE_TIMEOUT_MS = 15_000L
        private const val FOCUS_AUTO_CANCEL_SECONDS = 5L
    }
}
