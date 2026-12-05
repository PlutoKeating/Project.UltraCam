package com.ultracam.app.feature.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraHandoff
import com.ultracam.app.core.camera.ConcurrentStillCapture
import com.ultracam.app.core.camera.ConcurrentStillFormat
import com.ultracam.app.core.camera.ConcurrentStillFrame
import com.ultracam.app.core.camera.ConcurrentStillFramesReady
import com.ultracam.app.core.camera.RawCaptureMode
import com.ultracam.app.core.camera.CameraPreviewHost
import com.ultracam.app.core.camera.CaptureFailure
import com.ultracam.app.core.camera.CaptureResultAggregator
import com.ultracam.app.core.camera.CaptureSessionReducer
import com.ultracam.app.core.camera.CaptureSessionState
import com.ultracam.app.core.camera.FlashSetting
import com.ultracam.app.core.camera.PreviewSlot
import com.ultracam.app.core.camera.RawCaptureBatchFailure
import com.ultracam.app.core.camera.RawCaptureFailureStage
import com.ultracam.app.core.camera.RawCapturePlan
import com.ultracam.app.core.camera.RawCapturePlanner
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Negotiation
import com.ultracam.app.core.model.RawCapturePair
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.model.Shot
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import com.ultracam.app.core.render.HdrGate
import com.ultracam.app.core.render.HdrGateReason
import com.ultracam.app.core.render.HdrOutputNote
import com.ultracam.app.core.render.HdrOutputPolicy
import com.ultracam.app.core.render.HdrSessionPlan
import com.ultracam.app.core.render.SequentialHdrBindings
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.render.JpegIo
import com.ultracam.app.core.render.RenderOutput
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.core.style.StyleRasterizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SequentialStage { IDLE, AWAITING_FLIP, AWAITING_SECOND_SHUTTER }

/**
 * 忙碌遮罩的原因。界面按枚举选择 `core:ui` 资源，ViewModel 不持有用户可见字符串。
 */
enum class BusyReason {
    OPENING_CAMERA,
    CAPTURING,
    SWITCHING_LENS,
    CAPTURING_SECONDARY,
    COMPOSING,
    SAVING_PRIMARY,
    RAW,
}

/**
 * 拍摄页错误的类型。原始异常文本只用于日志；界面只按 kind 与 locale 中立的
 * 数值细节（RAW 已保存路数、录像错误码）选择资源。
 */
enum class CaptureErrorKind {
    CAMERA_REJECTED_SESSION,
    CAMERA_UNAVAILABLE,
    CAPTURE_FAILED,
    BOTH_FRAMES_FAILED,
    SECONDARY_FRAME_FAILED,
    SAVE_PRIMARY_FRAME_FAILED,
    LENS_SWITCH_FAILED,
    RESTORE_PREVIEW_FAILED,
    HEIF_EXPORT_FAILED,
    RAW_UNAVAILABLE,
    RAW_PARTIAL_FAILED,
    RAW_FAILED,
    RECORDING_FAILED,
    RECORDING_START_FAILED,
    CAPABILITY_PROBE_FAILED,
    ORIGINALS_INCOMPLETE,
    PROCESSED_SAVE_FAILED,
    CAMERA_RELEASE_TIMEOUT,
}

data class CaptureError(
    val kind: CaptureErrorKind,
    /** RAW 部分成功时已落库的 DNG 数量。 */
    val rawSavedCount: Int = 0,
    /** RAW 部分成功时失败的镜头角色。 */
    val rawRole: LensRole? = null,
    /** 录像失败的类型化原因；界面据此选择文案。 */
    val recordingFailure: RecordingFailure? = null,
    val originalIssues: Map<LensRole, OriginalIssue> = emptyMap(),
    val rawSequentialFallback: Boolean = false,
)

/** Ultra HDR 无法按请求启用时的明确原因，与普通会话降级分开。 */
enum class HdrNotice {
    FORMAT_UNSUPPORTED,
    PAIR_UNSUPPORTED,
    PRIMARY_ROLE_UNSUPPORTED,
    SECONDARY_ROLE_UNSUPPORTED,
    CAMERA_REJECTED,
}

/** 最近一次落盘的补充说明；尺寸与计数保持 locale 中立。 */
enum class SavedNoteKind {
    RAW_SEQUENTIAL_FALLBACK,
    HDR_ORIGINAL_KEPT,
    HDR_BOTH_KEPT,
    HDR_NO_GAIN_MAP,
    PRIMARY_ONLY,
    SECONDARY_ONLY,
}

data class SavedNote(
    val kinds: List<SavedNoteKind> = emptyList(),
    val originalsMissing: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
    val rawFiles: Int = 0,
    val rawTotalKb: Long = 0,
)

data class CaptureUiState(
    val capabilities: CameraCapabilities? = null,
    val negotiation: Negotiation = Negotiation(
        CaptureMode.SINGLE_BACK,
        CaptureHint.NO_CAMERA,
        degradedFromConcurrent = false,
    ),
    val mode: CaptureMode = CaptureMode.SINGLE_BACK,
    val dualVideoAllowed: Boolean = false,
    val style: StyleParams = StyleParams(),
    val layout: CompositeLayout = CompositeLayout.DEFAULT,
    val flash: FlashSetting = FlashSetting.OFF,
    val videoMode: Boolean = false,
    /** 页面只读这一份 coordinator 状态，不另起计时器、不另存阶段。 */
    val recording: RecordingState = RecordingState(RecordingPhase.IDLE, 0L, null, null),
    /** 本次录制是否带音轨，由启动时的 RECORD_AUDIO 权限决定，仅用于界面提示。 */
    val recordingWithAudio: Boolean = false,
    val recordingPermissionPhase: RecordingPermissionPhase = RecordingPermissionPhase.IDLE,
    val recordingPermissionLaunch: RecordingPermissionLaunchEvent? = null,
    val busyReason: BusyReason? = null,
    val hint: CaptureHint = CaptureHint.NO_CAMERA,
    val sequentialStage: SequentialStage = SequentialStage.IDLE,
    /** 快门已提交、结果尚未返回；同一帧内的重复点击必须被拒绝。 */
    val shutterPending: Boolean = false,
    val degradeNote: DegradeReason? = null,
    /** Ultra HDR 无法启用时的明确原因；与会话降级分开，便于分别清除。 */
    val hdrNote: HdrNotice? = null,
    val savedNote: SavedNote? = null,
    /** 最近一次录像已保存；文案由界面本地化，ViewModel 不持有中文。 */
    val recordingSaved: Boolean = false,
    val error: CaptureError? = null,
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    /** 当前可见/预取窗口内已加载的 LUT；组合期只读这份状态，绝不读盘。 */
    val loadedLuts: Map<String, CubeLut> = emptyMap(),
    val settings: SettingsSnapshot = SettingsSnapshot(),
    val styleEntries: List<com.ultracam.app.core.model.StylePreset> = StylePresets.ALL,
    val selectedEntryId: String = StylePresets.NATURAL_ID,
    val toolPanel: CaptureToolPanel = CaptureToolPanel.CLOSED,
    val latestGalleryThumbnail: Bitmap? = null,
    val latestGalleryName: String? = null,
    val manualRanges: com.ultracam.app.core.camera.ManualRanges? = null,
    val manual: com.ultracam.app.core.camera.ManualSettings = com.ultracam.app.core.camera.ManualSettings.AUTO,
) {
    val dualActive: Boolean get() = mode == CaptureMode.CONCURRENT
    val canShoot: Boolean get() = actionEnabled && hint != CaptureHint.NO_CAMERA
    /** 忙碌或录制中禁止所有会重绑相机会话的入口。 */
    val actionEnabled: Boolean get() = !busy && !recordingActive
    val busy: Boolean get() = busyReason != null
    /**
     * 顺序拍摄已经把一帧留在内存里时，任何会重绑/释放相机会话的入口都必须停手，
     * 否则第一张原图会随旧会话一起丢失。风格、闪光灯与手动参数不在此列。
     */
    val rebindEnabled: Boolean get() = actionEnabled && sequentialStage == SequentialStage.IDLE
    val recordingActive: Boolean get() = recording.phase == RecordingPhase.STARTING ||
        recording.phase == RecordingPhase.RECORDING ||
        recording.phase == RecordingPhase.FINALIZING
    val recordingPhase: RecordingPhase get() = recording.phase
    val recordingSeconds: Int get() = (recording.elapsedNanos / 1_000_000_000L).toInt()

    /** 只有双摄并发视频才真的存在 CameraX 合成层；单后置录像没有 composition。 */
    val composedVideo: Boolean get() = videoMode && dualVideoAllowed

    /** 照片仅并发/顺序双路可编排；视频仅在双摄合成输出存在时显示并接受版式。 */
    val layoutControlsVisible: Boolean get() = if (videoMode) {
        composedVideo
    } else {
        mode == CaptureMode.CONCURRENT || mode == CaptureMode.SEQUENTIAL
    }

    /**
     * 快门的真实可用性：视频录制中只保留「停止」；顺序拍摄等待翻转时禁用；
     * 照片拍摄在 pending 期间禁用，避免同一帧内重复提交。
     */
    val shutterEnabled: Boolean get() = when {
        videoMode && recordingPermissionPhase != RecordingPermissionPhase.IDLE -> false
        videoMode && recording.phase == RecordingPhase.RECORDING -> true
        videoMode && recordingActive -> false
        videoMode -> canShoot
        sequentialStage == SequentialStage.AWAITING_FLIP -> false
        else -> canShoot && !shutterPending
    }

    /** 同步占位：返回 null 表示这一下点击不应开始新的拍摄。 */
    fun beginPhotoShutter(): CaptureUiState? {
        if (!shutterEnabled) return null
        return copy(shutterPending = true)
    }

    /**
     * 版式提交的纯决策。忙碌/录制中拒绝。
     */
    fun withCommittedLayout(layout: CompositeLayout): CaptureUiState? {
        if (!actionEnabled || !layoutControlsVisible) return null
        return copy(layout = layout)
    }

    /**
     * 版式提交的唯一入口：先做状态决策，再只在双摄合成视频里把被接受的版式交给
     * [recordComposition]。测试用 fake recorder 断言拖动/缩放与版式切换真的提交过。
     */
    fun commitLayout(
        layout: CompositeLayout,
        recordComposition: (CompositeLayout) -> Unit,
    ): CaptureUiState? {
        val next = withCommittedLayout(layout) ?: return null
        if (next.composedVideo) {
            recordComposition(next.layout)
        }
        return next
    }

    /**
     * RAW 入口当前会执行的形态。`null` 表示能力未知或默认后置未声明 RAW。
     */
    val rawPlan: RawCapturePlan? get() = capabilities?.let {
        RawCapturePlanner.plan(it, settings.dualCaptureEnabled)
    }

    /** 模式、提示与视频门控只能从同一个会话状态投影，避免各处独立写入而漂移。 */
    fun applySessionState(session: CaptureSessionState): CaptureUiState = copy(
        negotiation = session.negotiation,
        mode = session.mode,
        hint = session.hint,
        videoMode = session.videoMode,
        dualVideoAllowed = session.dualVideoAllowed,
    )

    fun withToolPanel(panel: CaptureToolPanel): CaptureUiState = when {
        panel == CaptureToolPanel.CLOSED -> copy(toolPanel = panel)
        !rebindEnabled -> copy(toolPanel = CaptureToolPanel.CLOSED)
        panel == CaptureToolPanel.LAYOUT && !layoutControlsVisible -> this
        else -> copy(toolPanel = panel)
    }

    fun closeToolsWhenGated(): CaptureUiState =
        if (rebindEnabled || toolPanel == CaptureToolPanel.CLOSED) this
        else copy(toolPanel = CaptureToolPanel.CLOSED)
}

private fun flashSetting(value: String): FlashSetting = when (value) {
    FlashSetting.AUTO.name -> FlashSetting.AUTO
    FlashSetting.ON.name -> FlashSetting.ON
    else -> FlashSetting.OFF
}

/**
 * 一次缩略图渲染结果。generation 用来丢弃旧任务：风格/版式已经变了，
 * 旧任务返回的缩略图和选中态都不允许覆盖当前状态。
 */
data class ThumbnailUpdate(
    val generation: Int,
    val thumbnails: Map<String, Bitmap>,
)

/** 只有 generation 仍是当前值时结果才生效；选中项永远不由缩略图任务写入。 */
fun CaptureUiState.applyThumbnailUpdate(update: ThumbnailUpdate, activeGeneration: Int): CaptureUiState =
    if (update.generation == activeGeneration) copy(thumbnails = update.thumbnails) else this

internal fun CaptureUiState.clearSavedFeedback(): CaptureUiState {
    val hadSavedOutput = savedNote != null || recordingSaved
    return copy(
        savedNote = null,
        recordingSaved = false,
        error = if (hadSavedOutput) null else error,
    )
}

/**
 * 拍摄页状态机。
 *
 * 这里只做编排：会话由 [CameraController] 管，成片由 [ImagePipeline] 管。
 * 任何一步失败都转成 [CaptureUiState.error]，并保留已经拿到的原图，
 * 绝不允许「显示成功但其实没存下来」。
 */
class CaptureViewModel(
    private val probe: CameraCapabilityProbe,
    private val controller: CameraController,
    private val watchdog: SessionWatchdog,
    private val pipeline: ImagePipeline,
    private val styleRepository: StyleRepository,
    private val gallery: MediaStoreGallery,
    private val persistence: PhotoPersistence,
    private val storage: CaptureStorage,
    private val settings: AppSettings,
    private val heifExporter: HeifExporter,
    private val rawCapturer: RawCapturer,
    private val handoff: CameraHandoff,
    private val concurrentStill: ConcurrentStillCapture,
    private val coordinator: RecordingSessionCoordinator,
    private val appContext: Context,
    savedStateHandle: SavedStateHandle = SavedStateHandle(),
    /** 视频合成设置的提交端口；生产委托 CameraController，测试注入 fake。 */
    private val compositionRecorder: CompositionSettingsRecorder =
        CameraCompositionSettingsRecorder(controller),
    private val audioPermissionGranted: () -> Boolean = {
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    },
) : ViewModel() {

    private val recordingPermissions = RecordingPermissionCoordinator(savedStateHandle)
    private val mutableState = MutableStateFlow(
        settings.snapshot.value.let { snapshot ->
            CaptureUiState(
                settings = snapshot,
                flash = flashSetting(snapshot.flashMode),
                recordingPermissionPhase = recordingPermissions.phase,
                recordingPermissionLaunch = recordingPermissions.launchEvent,
            )
        },
    )
    val state: StateFlow<CaptureUiState> = mutableState.asStateFlow()

    private var host: CameraPreviewHost? = null
    private var owner: androidx.lifecycle.LifecycleOwner? = null
    private var pageToken: Any? = null
    private var opening: Job? = null
    private var advancedJob: Job? = null
    private var sequentialPrimary: Shot? = null
    /** 本组顺序拍摄的第一张是否按 JPEG_R 拍下；翻转降级后仍需保留它的原片。 */
    private var sequentialPrimaryHdr = false
    /** 顺序拍摄主/副两路各自的 HDR 绑定状态；非顺序会话为 null。 */
    private var sequentialHdr: SequentialHdrBindings? = null
    private var recordingLaunchPending = false
    private var thumbnailJob: Job? = null
    private var thumbnailGeneration = 0
    private var latestGalleryJob: Job? = null
    private var latestGalleryGeneration = 0
    private var lutPreloadJob: Job? = null
    private var visibleStyleEntries = emptyList<String>()
    private var lutPreloadWindow: List<String>? = null
    private var ultraHdrActive = false
    private var sessionState = CaptureSessionState(
        negotiation = Negotiation(
            CaptureMode.SINGLE_BACK,
            CaptureHint.NO_CAMERA,
            degradedFromConcurrent = false,
        ),
    )

    init {
        viewModelScope.launch {
            settings.snapshot.collect { snapshot ->
                val previous = mutableState.value.settings
                mutableState.value = mutableState.value.copy(
                    settings = snapshot,
                    flash = flashSetting(snapshot.flashMode),
                )
                val capabilities = mutableState.value.capabilities ?: return@collect
                when {
                    snapshot.dualCaptureEnabled != previous.dualCaptureEnabled -> {
                        applySessionState(
                            CaptureSessionReducer.negotiate(
                                sessionState,
                                capabilities,
                                snapshot.dualCaptureEnabled,
                            ),
                        )
                        openSession()
                    }

                    snapshot.ultraHdrPreferred != previous.ultraHdrPreferred &&
                        !sessionState.videoMode -> openSession()
                }
            }
        }
        viewModelScope.launch {
            val capabilities = probe.probe()
            applyCapabilities(capabilities)
            // 探测完成时如果页面已经挂上取景，立刻开会话。
            if (host != null && owner != null) {
                openSession()
            }
        }
        viewModelScope.launch {
            // 并发绑定成功或能力页刷新后，进程级矩阵更新要反映到取景页；
            // 只在协商结果变化时重绑会话，避免格式验证触发无谓的相机重建。
            CameraCapabilityState.capabilities.collect { capabilities ->
                if (capabilities == null) return@collect
                val current = mutableState.value.capabilities
                if (capabilities == current) return@collect
                val hadCapabilities = current != null
                val before = sessionState.negotiation
                applyCapabilities(capabilities)
                val negotiationChanged = sessionState.negotiation != before
                if (
                    hadCapabilities &&
                    negotiationChanged &&
                    host != null &&
                    owner != null &&
                    !mutableState.value.recordingActive
                ) {
                    openSession()
                }
            }
        }
        viewModelScope.launch {
            coordinator.state.collect { recordingState ->
                val previous = mutableState.value.recording.phase
                val activeStates = setOf(
                    RecordingPhase.STARTING,
                    RecordingPhase.RECORDING,
                    RecordingPhase.FINALIZING,
                )
                val wasActive = previous in activeStates
                val active = recordingState.phase in activeStates
                mutableState.value = mutableState.value.copy(recording = recordingState).closeToolsWhenGated()
                if (recordingState.phase != RecordingPhase.IDLE) {
                    recordingLaunchPending = false
                }
                when {
                    recordingState.phase == RecordingPhase.SAVED && previous != RecordingPhase.SAVED ->
                        mutableState.value = mutableState.value.copy(recordingSaved = true)

                    recordingState.phase == RecordingPhase.FAILED && previous != RecordingPhase.FAILED ->
                        mutableState.value = mutableState.value.copy(
                            error = CaptureError(
                                kind = if (previous == RecordingPhase.STARTING) {
                                    CaptureErrorKind.RECORDING_START_FAILED
                                } else {
                                    CaptureErrorKind.RECORDING_FAILED
                                },
                                recordingFailure = recordingState.failure,
                            ),
                        )
                }
                if (wasActive && !active && handoff.current(pageToken)) {
                    // 终态后 Service 解绑相机；页面仍附着时用页面 owner 重开普通预览会话。
                    watchdog.stop()
                    openSession()
                }
            }
        }
        viewModelScope.launch {
            controller.videoProcessingFailure.collect(::handleVideoProcessingFailure)
        }
    }

    private fun applySessionState(next: CaptureSessionState) {
        sessionState = next
        mutableState.value = mutableState.value.applySessionState(next).closeToolsWhenGated()
    }

    private fun applyCapabilities(capabilities: CameraCapabilities) {
        applySessionState(
            CaptureSessionReducer.negotiate(
                sessionState,
                capabilities,
                mutableState.value.settings.dualCaptureEnabled,
            ),
        )
        mutableState.value = mutableState.value.copy(capabilities = capabilities)
        handleVideoProcessingFailure(controller.videoProcessingFailure.value)
    }

    fun attach(host: CameraPreviewHost, owner: androidx.lifecycle.LifecycleOwner) {
        pageToken = Any().also { token -> handoff.attach(token) { opening?.cancel(); advancedJob?.cancel() } }
        this.host = host
        this.owner = owner
        // 回到页面只换 SurfaceProvider；录制会话属于 Service，不受页面影响。
        controller.attachPreviewSurface(PreviewSlot.MAIN, host.previewView(PreviewSlot.MAIN))
        controller.attachPreviewSurface(PreviewSlot.PIP, host.previewView(PreviewSlot.PIP))
        controller.attachPreviewSurface(PreviewSlot.COMPOSITE, host.previewView(PreviewSlot.COMPOSITE))
        viewModelScope.launch { coordinator.onPageAttached() }
        if (!mutableState.value.recordingActive) {
            if (mutableState.value.sequentialStage == SequentialStage.IDLE) openSession()
            else resumeStagedLens(host, owner)
        }
        refreshLatestGallery()
    }

    fun detach(expectedHost: CameraPreviewHost? = host, expectedOwner: androidx.lifecycle.LifecycleOwner? = owner) {
        if (host !== expectedHost || owner !== expectedOwner) return
        val detached = pageToken ?: return
        handoff.detach(detached)
        pageToken = null
        opening?.cancel()
        advancedJob?.cancel()
        if (advancedJob != null) {
            advancedJob = null
            mutableState.value = mutableState.value.copy(shutterPending = false, busyReason = null)
        }
        if (mutableState.value.sequentialStage != SequentialStage.IDLE) {
            mutableState.value = mutableState.value.copy(busyReason = BusyReason.OPENING_CAMERA)
        }
        host = null
        owner = null
        if (!handoff.current(detached)) return
        if (!mutableState.value.recordingActive) watchdog.stop()
        // 只摘 Surface，绝不 unbind/rebind，更不停 Service 里的录制。
        controller.detachPreviewSurface(PreviewSlot.MAIN)
        controller.detachPreviewSurface(PreviewSlot.PIP)
        controller.detachPreviewSurface(PreviewSlot.COMPOSITE)
        viewModelScope.launch {
            coordinator.onPageDetached()
            handoff.releaseDetached(detached) { pageToken == null && !mutableState.value.recordingActive }
        }
    }

    private fun openSession() {
        // 录制期间相机归 Service 所有，页面设置变化不得重绑会话。
        if (mutableState.value.recordingActive) return
        // 顺序拍摄已有一帧在原图内存里：重绑会释放旧会话，第一张随之丢失。
        if (mutableState.value.sequentialStage != SequentialStage.IDLE) return
        if (advancedJob?.isActive == true) return
        val host = host ?: return
        val owner = owner ?: return
        if (!handoff.current(pageToken)) return
        val capabilities = mutableState.value.capabilities ?: return
        val state = sessionState
        val layout = mutableState.value.layout
        // 重绑前先停看门狗，旧相机关闭事件不能污染新会话。
        watchdog.stop()
        // 忙碌标记同步落下：会话未绑定完成前，用户不能切模式、动版式或开录。
        mutableState.value = mutableState.value.copy(
            busyReason = BusyReason.OPENING_CAMERA,
            toolPanel = CaptureToolPanel.CLOSED,
        )
        opening?.cancel()
        opening = viewModelScope.launch {
            handoff.awaitReady()
            if (this@CaptureViewModel.owner !== owner || !handoff.current(pageToken)) return@launch
            // HDR 按实际镜头角色准入：单摄只要求后置；顺序只要求主画面，
            // 并发预览保持普通 JPEG，高级快门短时交接给 Camera2。
            val hdrSession = HdrOutputPolicy.session(
                mode = state.mode,
                hdrRequested = mutableState.value.settings.ultraHdrPreferred,
                capability = capabilities.formatCapability(CaptureFormat.ULTRA_HDR).level,
                primaryIsBack = layout.primaryIsBack,
                declaredRoles = capabilities.ultraHdrRoles,
            )
            ultraHdrActive = !state.videoMode && hdrSession.hdrActive
            sequentialHdr = if (
                !state.videoMode && state.mode == CaptureMode.SEQUENTIAL && hdrSession.hdrActive
            ) {
                SequentialHdrBindings(
                    primaryRole = hdrSession.primaryRole,
                    secondaryRole = hdrSession.secondaryRole,
                    primaryHdr = true,
                    secondaryHdr = hdrSession.secondaryHdr,
                )
            } else {
                null
            }
            mutableState.value = mutableState.value.copy(
                hdrNote = if (state.videoMode) {
                    null
                } else {
                    hdrFallbackNote(hdrSession.gate) ?: secondaryHdrNote(hdrSession)
                },
            )
            // 双摄录像被关掉或本会话已经降级时，只绑定单后置；录像本身仍然可用。
            val pair = if (state.dualVideoAllowed) capabilities.concurrentPair else null
            try {
                bindSession(owner, host, state, pair, layout, capabilities, ultraHdrActive && state.mode != CaptureMode.CONCURRENT)
            } catch (error: CaptureFailure) {
                onSessionFailure(error, capabilities)
                return@launch
            } catch (error: IllegalArgumentException) {
                if (!retrySessionWithoutHdr(capabilities, owner, host, state, pair, layout)) {
                    return@launch
                }
            } catch (error: UnsupportedOperationException) {
                if (!retrySessionWithoutHdr(capabilities, owner, host, state, pair, layout)) {
                    return@launch
                }
            }
            watchdog.watch(controller.activeCameraInfos, ::onDegrade)
            mutableState.value = mutableState.value.copy(busyReason = null)
            refreshThumbnails()
        }
    }

    /** A staged first frame lives in the ViewModel even though STOP released its physical lens. */
    private fun resumeStagedLens(host: CameraPreviewHost, owner: androidx.lifecycle.LifecycleOwner) {
        val token = pageToken ?: return
        val capabilities = mutableState.value.capabilities ?: return
        val primary = sequentialPrimary ?: return
        val role = if (mutableState.value.sequentialStage == SequentialStage.AWAITING_SECOND_SHUTTER) {
            if (primary.role == LensRole.BACK) LensRole.FRONT else LensRole.BACK
        } else primary.role
        mutableState.value = mutableState.value.copy(busyReason = BusyReason.OPENING_CAMERA)
        watchdog.stop()
        opening?.cancel()
        opening = viewModelScope.launch {
            try {
                handoff.awaitReady()
                if (pageToken !== token || !handoff.current(token)) return@launch
                bindLensWithHdrFallback(owner, host, role, capabilities, sequentialHdr?.hdrFor(role) == true)
                if (pageToken !== token || !handoff.current(token)) return@launch
                watchdog.watch(controller.activeCameraInfos, ::onDegrade)
                mutableState.value = mutableState.value.copy(busyReason = null)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                // Keep the first frame and offer the normal flip action again instead of shooting an unbound lens.
                if (pageToken === token && this@CaptureViewModel.owner === owner && handoff.current(token)) {
                    mutableState.value = mutableState.value.copy(
                        busyReason = null,
                        sequentialStage = SequentialStage.AWAITING_FLIP,
                        error = CaptureError(CaptureErrorKind.RESTORE_PREVIEW_FAILED),
                    )
                }
            }
        }
    }

    private suspend fun bindSession(
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        state: CaptureSessionState,
        pair: ConcurrentPair?,
        layout: CompositeLayout,
        capabilities: CameraCapabilities,
        ultraHdr: Boolean,
    ) {
        if (state.videoMode) {
            controller.openVideo(owner, pair, layout)
        } else {
            controller.openPhoto(owner, host, state.mode, pair, layout, capabilities, ultraHdr)
        }
    }

    /**
     * CameraX 在相机实际不支持 JPEG_R 时会抛 [IllegalArgumentException] /
     * [UnsupportedOperationException]，不会走 [CaptureFailure]。这里把会话降回
     * SDR 重绑一次，并把真实原因显示给用户，绝不让能力声明把页面打崩。
     */
    private suspend fun retrySessionWithoutHdr(
        capabilities: CameraCapabilities,
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        state: CaptureSessionState,
        pair: ConcurrentPair?,
        layout: CompositeLayout,
    ): Boolean {
        if (!ultraHdrActive) {
            mutableState.value = mutableState.value.copy(
                busyReason = null,
                error = CaptureError(CaptureErrorKind.CAMERA_REJECTED_SESSION),
            )
            return false
        }
        ultraHdrActive = false
        sequentialHdr?.disableAll()
        mutableState.value = mutableState.value.copy(hdrNote = HdrNotice.CAMERA_REJECTED)
        return try {
            bindSession(owner, host, state, pair, layout, capabilities, ultraHdr = false)
            true
        } catch (error: CaptureFailure) {
            onSessionFailure(error, capabilities)
            false
        } catch (retryError: IllegalArgumentException) {
            mutableState.value = mutableState.value.copy(
                busyReason = null,
                error = CaptureError(CaptureErrorKind.CAMERA_REJECTED_SESSION),
            )
            false
        } catch (retryError: UnsupportedOperationException) {
            mutableState.value = mutableState.value.copy(
                busyReason = null,
                error = CaptureError(CaptureErrorKind.CAMERA_REJECTED_SESSION),
            )
            false
        }
    }

    private fun hdrFallbackNote(gate: HdrGate): HdrNotice? = when (gate) {
        HdrGate.NotRequested, HdrGate.Allowed -> null
        is HdrGate.Blocked -> when (gate.reason) {
            HdrGateReason.FORMAT_UNSUPPORTED -> HdrNotice.FORMAT_UNSUPPORTED
            HdrGateReason.PAIR_UNSUPPORTED -> HdrNotice.PAIR_UNSUPPORTED
            HdrGateReason.PRIMARY_ROLE_UNSUPPORTED -> HdrNotice.PRIMARY_ROLE_UNSUPPORTED
        }
    }

    /** 主画面仍用 HDR、副画面单独降级时给出说明，而不是悄悄换成普通 JPEG。 */
    private fun secondaryHdrNote(plan: HdrSessionPlan): HdrNotice? =
        if (plan.hdrActive && plan.secondaryRole != null && !plan.secondaryHdr) {
            HdrNotice.SECONDARY_ROLE_UNSUPPORTED
        } else {
            null
        }

    private fun onSessionFailure(error: CaptureFailure, capabilities: CameraCapabilities) {
        // 只有并发会话有下一级可退；降级状态在本会话内持久，fallback 再失败就直接报错。
        if (!sessionState.runtimeDegraded && sessionState.mode == CaptureMode.CONCURRENT) {
            val reason = DegradeReason.BIND_FAILED
            applySessionState(CaptureSessionReducer.degrade(sessionState, reason, capabilities))
            mutableState.value = mutableState.value.copy(
                degradeNote = reason,
                busyReason = null,
            )
            openSession()
            return
        }
        mutableState.value = mutableState.value.copy(
            busyReason = null,
            error = CaptureError(CaptureErrorKind.CAMERA_UNAVAILABLE),
        )
    }

    private fun onDegrade(reason: DegradeReason) {
        degrade(reason)
    }

    private fun degrade(reason: DegradeReason): Boolean {
        val capabilities = mutableState.value.capabilities ?: return false
        if (sessionState.runtimeDegraded) return false
        watchdog.stop()
        applySessionState(CaptureSessionReducer.degrade(sessionState, reason, capabilities))
        mutableState.value = mutableState.value.copy(degradeNote = reason)
        if (mutableState.value.recordingActive) {
            // 录制中只走停止/Finalize，不在写入过程中重绑相机。
            viewModelScope.launch { coordinator.stop() }
            return true
        }
        openSession()
        return true
    }

    private fun handleVideoProcessingFailure(
        failure: com.ultracam.app.core.camera.DualVideoProcessingFailure?,
    ) {
        if (failure == null || mutableState.value.capabilities == null) return
        if (degrade(DegradeReason.FRAME_STALL)) {
            controller.acknowledgeVideoProcessingFailure(failure)
        }
    }

    fun setLayout(layout: CompositeLayout) {
        val next = mutableState.value.commitLayout(layout) { committed ->
            // 视频版式只更新 CompositionSettings，不重建会话；照片版式在快门时进入成片。
            viewModelScope.launch { compositionRecorder.record(committed) }
        } ?: return
        mutableState.value = next
        refreshThumbnails()
    }

    fun setPreset(entryId: String) {
        if (!mutableState.value.actionEnabled) return
        val style = StyleStripEntries.paramsFor(entryId, mutableState.value.style)
        preloadVisibleLuts(
            mutableState.value.copy(
                style = style,
                selectedEntryId = entryId,
            ),
        )
        refreshThumbnails()
    }

    fun setIntensity(value: Float) = updateStyle { it.copy(intensity = value) }

    fun setTexture(choice: TextureChoice) = updateStyle { it.copy(texture = choice) }

    fun setGrain(value: Float) = updateStyle { it.copy(grain = value) }

    fun setTone(value: Float) = updateStyle { it.copy(tone = value) }

    fun setWarmth(value: Float) = updateStyle { it.copy(warmth = value) }

    private fun updateStyle(transform: (StyleParams) -> StyleParams) {
        if (!mutableState.value.actionEnabled) return
        val style = transform(mutableState.value.style).sanitized()
        mutableState.value = mutableState.value.copy(
            style = style,
            selectedEntryId = StyleStripEntries.entryIdOf(style),
        )
        refreshThumbnails()
    }

    fun toggleMirrorPrimary() {
        if (!mutableState.value.rebindEnabled) return
        setLayout(mutableState.value.layout.copy(primaryIsBack = !mutableState.value.layout.primaryIsBack))
    }

    fun cycleFlash() {
        if (!mutableState.value.actionEnabled) return
        val next = when (mutableState.value.flash) {
            FlashSetting.OFF -> FlashSetting.AUTO
            FlashSetting.AUTO -> FlashSetting.ON
            FlashSetting.ON -> FlashSetting.OFF
        }
        settings.update { it.copy(flashMode = next.name) }
    }

    fun setVideoMode(video: Boolean) {
        if (!mutableState.value.rebindEnabled) return
        val capabilities = mutableState.value.capabilities ?: return
        if (sessionState.videoMode == video) return
        applySessionState(
            CaptureSessionReducer.setVideoMode(
                sessionState,
                video,
                capabilities,
                mutableState.value.settings.dualCaptureEnabled,
            ),
        )
        mutableState.value = mutableState.value.copy(toolPanel = CaptureToolPanel.CLOSED)
        openSession()
    }

    fun setDualEnabled(enabled: Boolean) {
        if (!mutableState.value.rebindEnabled) return
        settings.update { it.copy(dualCaptureEnabled = enabled) }
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null)
    }

    /** 错误的明确恢复动作：必要时重新探测能力，再清掉提示并用页面 owner 重新打开预览会话。 */
    fun retryAfterError() {
        if (!mutableState.value.actionEnabled) return
        mutableState.value = mutableState.value.copy(error = null, degradeNote = null)
        val current = mutableState.value.capabilities
        if (current != null && current.probeError == null) {
            openSession()
            return
        }
        // 启动探测失败时 capabilities 为空或带 probeError；只重开 preview 会再次卡住。
        viewModelScope.launch {
            try {
                applyCapabilities(probe.probe())
                if (host != null && owner != null) openSession()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.CAPABILITY_PROBE_FAILED),
                )
            }
        }
    }

    fun clearDegradeNote() {
        mutableState.value = mutableState.value.copy(degradeNote = null, hdrNote = null)
    }

    fun clearSaved() {
        mutableState.value = mutableState.value.clearSavedFeedback()
    }

    // ------------------------------------------------------------------ 快门

    fun shutter() {
        val state = mutableState.value
        if (state.videoMode) {
            if (!state.recordingActive && state.busy) return
            toggleRecording()
            return
        }
        // beginPhotoShutter 同步占位：两次点击落在同一帧时也只会启动一次拍摄。
        val pending = state.beginPhotoShutter() ?: return
        mutableState.value = pending.copy(toolPanel = CaptureToolPanel.CLOSED)
        if (pending.sequentialStage == SequentialStage.AWAITING_SECOND_SHUTTER) {
            completeSequentialCapture()
        } else {
            startPhotoCapture()
        }
    }

    private fun startPhotoCapture() {
        val mode = mutableState.value.mode
        if (mode == CaptureMode.CONCURRENT && ultraHdrActive) {
            captureConcurrentHdr()
            return
        }
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busyReason = BusyReason.CAPTURING)
            try {
                when (mode) {
                    CaptureMode.CONCURRENT -> finishPairResult(controller.captureBoth(mutableState.value.flash))

                    CaptureMode.SEQUENTIAL -> {
                        val shot = controller.captureOne(mutableState.value.flash)
                        sequentialPrimary = shot
                        sequentialPrimaryHdr = ultraHdrActive
                        mutableState.value = mutableState.value.copy(
                            busyReason = null,
                            sequentialStage = SequentialStage.AWAITING_FLIP,
                        )
                        return@launch
                    }

                    CaptureMode.SINGLE_BACK -> {
                        val shot = controller.captureOne(mutableState.value.flash)
                        saveSingle(shot, null)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: CaptureFailure) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.CAPTURE_FAILED),
                )
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.CAPTURE_FAILED),
                )
            } finally {
                mutableState.value = mutableState.value.copy(
                    busyReason = null,
                    shutterPending = false,
                )
            }
        }
    }

    /** 两路结果分别落盘：只有一路成功时也把那一张保存下来并说明原因。 */
    private suspend fun finishPairResult(result: CapturePairResult) {
        if (result is CapturePairResult.Both) {
            finishCapture(RawCapturePair(result.primary, result.secondary, System.currentTimeMillis()))
            return
        }
        val shot = CaptureResultAggregator.singleOf(result)
        if (shot == null) {
            mutableState.value = mutableState.value.copy(
                error = CaptureError(CaptureErrorKind.BOTH_FRAMES_FAILED),
            )
            return
        }
        val note = when (result) {
            is CapturePairResult.PrimaryOnly -> SavedNoteKind.PRIMARY_ONLY
            is CapturePairResult.SecondaryOnly -> SavedNoteKind.SECONDARY_ONLY
            else -> null
        }
        saveSingle(shot, note)
    }

    /** Run the whole shutter as a page-owned job. A replacement page opens its own preview. */
    private fun launchAdvanced(reason: BusyReason, block: suspend (Any, () -> Unit) -> Unit) {
        val token = pageToken ?: run {
            mutableState.value = mutableState.value.copy(shutterPending = false, busyReason = null)
            return
        }
        watchdog.stop()
        mutableState.value = mutableState.value.copy(busyReason = reason, error = null, savedNote = null)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var restored = false
            try {
                block(token) { restored = true }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: RawCaptureBatchFailure) {
                mutableState.value = mutableState.value.copy(
                    error = if (failure.stage == RawCaptureFailureStage.SAVE) {
                        CaptureError(
                            kind = CaptureErrorKind.ORIGINALS_INCOMPLETE,
                            rawSavedCount = failure.captured.size,
                            originalIssues = mapOf(failure.failedTarget.role to OriginalIssue.SAVE_FAILED),
                        )
                    } else {
                        CaptureError(
                            CaptureErrorKind.RAW_PARTIAL_FAILED,
                            failure.captured.size,
                            failure.failedTarget.role,
                        )
                    },
                )
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(error = CaptureError(
                    if (reason == BusyReason.RAW) CaptureErrorKind.RAW_FAILED else CaptureErrorKind.CAPTURE_FAILED,
                ))
            } finally {
                if (pageToken === token && handoff.current(token)) {
                    advancedJob = null
                    mutableState.value = mutableState.value.copy(busyReason = null, shutterPending = false)
                    if (!restored) openSession()
                }
            }
        }
        advancedJob = job
        job.start()
    }

    private fun captureConcurrentHdr() = launchAdvanced(BusyReason.CAPTURING) { token, restored ->
        val state = mutableState.value
        val capabilities = checkNotNull(state.capabilities)
        val pair = checkNotNull(capabilities.concurrentPair)
        val captureTime = System.currentTimeMillis()
        val settlement = DurableSettlement<Map<LensRole, ConcurrentStillFrame>>(
            viewModelScope,
            onFailure = {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.PROCESSED_SAVE_FAILED),
                )
            },
        ) { frames -> settleConcurrentHdr(state, captureTime, frames) }
        val result = handoff.take(token) {
            concurrentStill.capture(
                pair,
                ConcurrentStillFormat.JPEG_R,
                onFramesReady = ConcurrentStillFramesReady { snapshot -> settlement.launch(snapshot.frames) },
            )
        }
        if (result.frames.isNotEmpty()) {
            settlement.launchOrAwait(result.frames)
            return@launchAdvanced
        }
        routeStill(result, onUnsubmitted = {
            // Backend accepted neither request. Bind the ordinary dual JPEG preview once and reuse it.
            if (pageToken !== token || !handoff.current(token)) return@routeStill
            controller.openPhoto(checkNotNull(owner), checkNotNull(host), CaptureMode.CONCURRENT, pair, state.layout, capabilities, false)
            if (pageToken !== token || !handoff.current(token)) return@routeStill
            watchdog.watch(controller.activeCameraInfos, ::onDegrade)
            restored()
            ultraHdrActive = false
            mutableState.value = mutableState.value.copy(hdrNote = HdrNotice.CAMERA_REJECTED)
            finishPairResult(controller.captureBoth(state.flash))
        }, onSubmitted = { frames ->
            settlement.launchOrAwait(frames)
        }, onCloseUnconfirmed = {
            reportCameraReleaseTimeout()
        })
    }

    private suspend fun settleConcurrentHdr(
        state: CaptureUiState,
        captureTime: Long,
        frames: Map<LensRole, ConcurrentStillFrame>,
    ) {
        val batch = settleHdr(frames, pipeline::inspect) { frame ->
            gallery.saveHdrOriginal(frame.bytes, captureTime, frame.role)
        }
        val issues = batch.issues
        if (issues.isNotEmpty()) mutableState.value = mutableState.value.copy(error = CaptureError(
            CaptureErrorKind.ORIGINALS_INCOMPLETE, originalIssues = issues,
        ))
        if (batch.shots.isEmpty()) return
        val firstRole = if (state.layout.primaryIsBack) LensRole.BACK else LensRole.FRONT
        val primary = batch.shots[firstRole] ?: batch.shots.values.single()
        val secondary = batch.shots.values.firstOrNull { it.role != primary.role }
        val kept = batch.shots.keys.count { it !in issues }
        val notes = when (kept) {
            2 -> listOf(SavedNoteKind.HDR_BOTH_KEPT)
            1 -> listOf(SavedNoteKind.HDR_ORIGINAL_KEPT)
            else -> emptyList()
        }
        try {
            val rendered = pipeline.render(RawCapturePair(primary, secondary, captureTime), state.layout,
                state.style, state.settings.mirrorFront, watermarkText())
            persist(rendered, roleOriginalsOf(primary, secondary), notes)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            mutableState.value = mutableState.value.copy(error = CaptureError(
                CaptureErrorKind.PROCESSED_SAVE_FAILED, originalIssues = issues,
            ))
        }
    }

    private suspend fun saveSingle(
        shot: Shot,
        note: SavedNoteKind?,
        capturedAtMillis: Long = System.currentTimeMillis(),
    ) {
        if (isHdrShot(shot)) {
            saveHdrSingle(shot, note, capturedAtMillis)
            return
        }
        val output = pipeline.renderSingle(
            jpeg = shot.jpeg,
            role = shot.role,
            layout = mutableState.value.layout,
            style = mutableState.value.style,
            capturedAtMillis = capturedAtMillis,
            mirrorFront = mutableState.value.settings.mirrorFront,
            watermarkText = watermarkText(),
        )
        persist(output, roleOriginalsOf(shot, null), savedKinds = listOfNotNull(note))
    }

    /**
     * 单张原片是否要按 HDR 双产物落库。
     *
     * 当前会话是 HDR，或者这张是顺序拍摄中已经按 JPEG_R 拍下的第一张——
     * 即使翻转时相机降级为 SDR，也不能把已经到手的增益图丢掉。
     */
    private fun isHdrShot(shot: Shot): Boolean {
        val primaryCapturedHdr = sequentialPrimaryHdr || sequentialHdr?.primaryHdr == true
        return ultraHdrActive || (shot === sequentialPrimary && primaryCapturedHdr)
    }

    /**
     * Ultra HDR 单张落库：
     * - 原片带增益图时，原始字节另存一条 MediaStore 记录，绝不重编码；
     * - 相机最终只给普通 JPEG 时按普通照片处理，并在提示里明确说明；
     * - 风格/水印/镜像只进 SDR 处理版，sidecar 也只关联 SDR 处理版。
     */
    private suspend fun saveHdrSingle(
        shot: Shot,
        note: SavedNoteKind?,
        capturedAtMillis: Long,
    ) {
        val mirror = mutableState.value.settings.mirrorFront
        val watermark = watermarkText()
        val rendered = pipeline.renderHdr(
            original = shot.jpeg,
            layout = mutableState.value.layout,
            style = mutableState.value.style,
            mirrorFront = mirror,
            watermarkText = watermark,
            primaryIsBack = shot.role == LensRole.BACK,
            capturedAtMillis = capturedAtMillis,
        )
        val plan = HdrOutputPolicy.plan(inspection = rendered.inspection)
        val hdrKind = when (plan.note) {
            HdrOutputNote.GAIN_MAP_PRESERVED -> SavedNoteKind.HDR_ORIGINAL_KEPT
            HdrOutputNote.NO_GAIN_MAP -> SavedNoteKind.HDR_NO_GAIN_MAP
        }
        persist(
            output = rendered.sdr,
            originals = roleOriginalsOf(shot, null),
            savedKinds = listOfNotNull(note, hdrKind),
            // 先写私有原图，再写独立的 HDR 原片记录，最后才发布 SDR 处理版：
            // 任意一步失败都至少保留上一层产物。
            beforeProcessed = if (plan.keepHdrOriginal) {
                {
                    gallery.saveHdrOriginal(
                        rendered.original,
                        capturedAtMillis,
                        shot.role,
                    )
                }
            } else {
                null
            },
        )
    }

    /** 原图按 Shot.role 落位；没有后置帧时不存在可再编辑的角色原图。 */
    private fun roleOriginalsOf(primary: Shot, secondary: Shot?): RoleOriginals? {
        val back = if (primary.role == LensRole.BACK) {
            primary.jpeg
        } else {
            secondary?.takeIf { it.role == LensRole.BACK }?.jpeg
        }
        val front = if (primary.role == LensRole.FRONT) {
            primary.jpeg
        } else {
            secondary?.takeIf { it.role == LensRole.FRONT }?.jpeg
        }
        return back?.let { RoleOriginals(it, front) }
    }

    fun requestFlip() {
        if (!mutableState.value.actionEnabled) return
        val owner = owner ?: return
        val host = host ?: return
        val token = pageToken ?: return
        if (!handoff.current(token)) return
        if (mutableState.value.sequentialStage != SequentialStage.AWAITING_FLIP) return
        val primary = sequentialPrimary ?: return
        val target = if (primary.role == LensRole.BACK) LensRole.FRONT else LensRole.BACK
        // Record the requested lens before binding. If STOP cancels this owner mid-switch,
        // the returning page resumes the second lens and keeps the shutter locked until ready.
        mutableState.value = mutableState.value.copy(
            sequentialStage = SequentialStage.AWAITING_SECOND_SHUTTER,
            busyReason = BusyReason.SWITCHING_LENS,
        )
        watchdog.stop()
        opening = viewModelScope.launch {
            val capabilities = mutableState.value.capabilities
            if (capabilities == null) {
                if (pageToken === token && handoff.current(token)) {
                    mutableState.value = mutableState.value.copy(
                        sequentialStage = SequentialStage.AWAITING_FLIP,
                        busyReason = null,
                        error = CaptureError(CaptureErrorKind.LENS_SWITCH_FAILED),
                    )
                }
                return@launch
            }
            try {
                bindLensWithHdrFallback(
                    owner,
                    host,
                    target,
                    capabilities,
                    ultraHdr = sequentialHdr?.hdrFor(target) ?: false,
                )
                if (pageToken !== token || this@CaptureViewModel.owner !== owner || !handoff.current(token)) {
                    return@launch
                }
                // 翻转后绑定的是新物理相机，看门狗必须重新观察。
                watchdog.watch(controller.activeCameraInfos, ::onDegrade)
                mutableState.value = mutableState.value.copy(
                    busyReason = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (pageToken === token && this@CaptureViewModel.owner === owner && handoff.current(token)) {
                    mutableState.value = mutableState.value.copy(
                        sequentialStage = SequentialStage.AWAITING_FLIP,
                        error = CaptureError(CaptureErrorKind.LENS_SWITCH_FAILED),
                        busyReason = null,
                    )
                }
            }
        }
    }

    private fun completeSequentialCapture() {
        val primary = sequentialPrimary
        if (primary == null) {
            // 主图已不在内存（状态异常或已清理）：释放快门占位，避免永久卡在 pending。
            mutableState.value = mutableState.value.copy(
                shutterPending = false,
                sequentialStage = SequentialStage.IDLE,
            )
            return
        }
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busyReason = BusyReason.CAPTURING_SECONDARY)
            var keepForRetry = false
            // 本次顺序拍摄的时间戳在重试保存主画面时复用，保证 HDR 原片文件名稳定。
            val capturedAt = System.currentTimeMillis()
            try {
                val secondary = controller.captureOne(mutableState.value.flash)
                mutableState.value = mutableState.value.copy(busyReason = BusyReason.COMPOSING)
                // 顺序拍摄里先拍的那张就是主画面（布局决定先拍后置还是前置）。
                val pair = RawCapturePair(primary, secondary, capturedAt)
                val output = pipeline.render(
                    pair,
                    mutableState.value.layout,
                    mutableState.value.style,
                    mutableState.value.settings.mirrorFront,
                    watermarkText(),
                )
                // 顺序双 HDR 时前后两路都可能各自带增益图；逐路保留原片，
                // SDR 合成版仍是唯一可再编辑的成片。以真实字节为准：
                // 即使翻转时降级为 SDR，第一张已经拍下的 HDR 原片也不能丢。
                val hdrAttempted = sequentialPrimaryHdr || ultraHdrActive ||
                    sequentialHdr?.secondaryHdr == true
                val hdrLegs = if (hdrAttempted) {
                    listOf(primary, secondary).filter { pipeline.inspect(it.jpeg).hasGainMap }
                } else {
                    emptyList()
                }
                val savedKinds = when {
                    hdrLegs.isEmpty() && hdrAttempted -> listOf(SavedNoteKind.HDR_NO_GAIN_MAP)
                    hdrLegs.size == 2 -> listOf(SavedNoteKind.HDR_BOTH_KEPT)
                    hdrLegs.size == 1 -> listOf(SavedNoteKind.HDR_ORIGINAL_KEPT)
                    else -> emptyList()
                }
                persist(
                    output,
                    roleOriginalsOf(primary, secondary),
                    savedKinds = savedKinds,
                    beforeProcessed = if (hdrLegs.isNotEmpty()) {
                        {
                            hdrLegs.forEach { leg ->
                                gallery.saveHdrOriginal(leg.jpeg, capturedAt, leg.role)
                            }
                        }
                    } else {
                        null
                    },
                )
            } catch (error: CancellationException) {
                keepForRetry = true
                throw error
            } catch (error: Throwable) {
                keepForRetry = true
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.SECONDARY_FRAME_FAILED),
                    busyReason = BusyReason.SAVING_PRIMARY,
                )
                try {
                    saveSingle(primary, SavedNoteKind.PRIMARY_ONLY, capturedAt)
                    keepForRetry = false
                } catch (saveError: CancellationException) {
                    throw saveError
                } catch (saveError: Throwable) {
                    mutableState.value = mutableState.value.copy(
                        error = CaptureError(CaptureErrorKind.SAVE_PRIMARY_FRAME_FAILED),
                    )
                }
            } finally {
                mutableState.value = mutableState.value.copy(
                    busyReason = null,
                    shutterPending = false,
                )
                if (keepForRetry) {
                    // 主图仍在内存里，停在翻转步骤提供重试，绝不静默丢片。
                    mutableState.value = mutableState.value.copy(
                        sequentialStage = SequentialStage.AWAITING_FLIP,
                    )
                } else {
                    sequentialPrimary = null
                    sequentialPrimaryHdr = false
                    mutableState.value = mutableState.value.copy(sequentialStage = SequentialStage.IDLE)
                }
                restoreSequentialLens()
            }
        }
    }

    private suspend fun restoreSequentialLens() {
        val owner = owner ?: return
        val host = host ?: return
        val capabilities = mutableState.value.capabilities
        if (capabilities == null) {
            // 恢复取景同样需要能力数据；静默返回会让页面停在翻转步骤且没有解释。
            mutableState.value = mutableState.value.copy(
                error = CaptureError(CaptureErrorKind.RESTORE_PREVIEW_FAILED),
            )
            return
        }
        watchdog.stop()
        try {
            val role = if (mutableState.value.layout.primaryIsBack) LensRole.BACK else LensRole.FRONT
            bindLensWithHdrFallback(
                owner,
                host,
                role,
                capabilities,
                ultraHdr = sequentialHdr?.hdrFor(role) ?: false,
            )
            watchdog.watch(controller.activeCameraInfos, ::onDegrade)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            mutableState.value = mutableState.value.copy(
                error = CaptureError(CaptureErrorKind.RESTORE_PREVIEW_FAILED),
            )
        }
    }

    /**
     * 顺序拍摄翻转/恢复取景时必须沿用每一路自己的 HDR 决策，否则副画面会退回普通
     * JPEG 或主画面恢复后丢失 HDR。相机实际拒绝 JPEG_R 时只降级该角色并重绑 SDR。
     */
    private suspend fun bindLensWithHdrFallback(
        owner: androidx.lifecycle.LifecycleOwner,
        host: CameraPreviewHost,
        role: LensRole,
        capabilities: CameraCapabilities,
        ultraHdr: Boolean,
    ) {
        if (!ultraHdr) {
            controller.bindLens(owner, host, role, capabilities, ultraHdr = false)
            return
        }
        try {
            controller.bindLens(owner, host, role, capabilities, ultraHdr = true)
        } catch (error: IllegalArgumentException) {
            onLensFormatRejected(role)
            controller.bindLens(owner, host, role, capabilities, ultraHdr = false)
        } catch (error: UnsupportedOperationException) {
            onLensFormatRejected(role)
            controller.bindLens(owner, host, role, capabilities, ultraHdr = false)
        }
    }

    /** 只关闭被相机拒绝的那一路；主画面失败时同步关闭全局 HDR 标志。 */
    private fun onLensFormatRejected(role: LensRole) {
        val bindings = sequentialHdr
        bindings?.onFormatRejected(role)
        if (bindings == null || role == bindings.primaryRole) {
            ultraHdrActive = false
        }
        mutableState.value = mutableState.value.copy(hdrNote = HdrNotice.CAMERA_REJECTED)
    }

    private suspend fun finishCapture(pair: RawCapturePair) {
        val output = pipeline.render(
            pair,
            mutableState.value.layout,
            mutableState.value.style,
            mutableState.value.settings.mirrorFront,
            watermarkText(),
        )
        persist(output, roleOriginalsOf(pair.primary, pair.secondary))
    }

    private suspend fun persist(
        output: RenderOutput,
        originals: RoleOriginals?,
        savedKinds: List<SavedNoteKind> = emptyList(),
        /** 在私有原图暂存之前执行；顺序 JPEG_R 用来插 HDR 原片记录。 */
        beforeProcessed: (suspend () -> Unit)? = null,
    ) {
        val captureId = storage.newCaptureId()
        val keepOriginals = mutableState.value.settings.keepOriginals
        // HDR 原片是独立、可重试的媒体记录，不参与 SDR 处理版的私有原图事务。
        beforeProcessed?.invoke()
        persistence.savePhoto(
            jpeg = output.jpeg,
            captureId = captureId,
            sidecar = output.sidecar,
            originals = originals.takeIf { keepOriginals },
        )
        if (mutableState.value.settings.exportHeif && heifExportAllowed()) {
            viewModelScope.launch {
                var bitmap: Bitmap? = null
                try {
                    val decoded = JpegIo.decode(output.jpeg)
                    bitmap = decoded
                    heifExporter.export(decoded)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    mutableState.value = mutableState.value.copy(
                        error = CaptureError(CaptureErrorKind.HEIF_EXPORT_FAILED),
                    )
                } finally {
                    // 成功、失败、取消都要回收整张位图；HEIF 只是可选副本。
                    bitmap?.recycle()
                }
            }
        }
        mutableState.value = mutableState.value.copy(
            savedNote = SavedNote(
                kinds = savedKinds,
                originalsMissing = keepOriginals && originals == null,
                width = output.width,
                height = output.height,
            ),
            recordingSaved = false,
        )
        refreshLatestGallery()
    }

    // ------------------------------------------------------------------ 录制

    private fun toggleRecording() {
        when (mutableState.value.recording.phase) {
            RecordingPhase.RECORDING -> {
                // 通知与页面共用同一个停止入口。终态流程由 coordinator 自己的作用域执行。
                viewModelScope.launch { coordinator.stop() }
                return
            }
            RecordingPhase.STARTING,
            RecordingPhase.FINALIZING,
            -> return
            else -> Unit
        }
        if (recordingLaunchPending || recordingPermissions.awaitingResult) return
        when (val result = recordingPermissions.begin()) {
            is RecordingPermissionBeginResult.Launch -> {
                mutableState.value = mutableState.value.copy(
                    recordingPermissionPhase = recordingPermissions.phase,
                    recordingPermissionLaunch = result.event,
                )
            }
            RecordingPermissionBeginResult.ReadyToStart -> {
                recordingLaunchPending = true
                startRecordingInternal()
            }
            null -> Unit
        }
    }

    fun consumeRecordingPermissionLaunch(eventId: Long): RecordingPermissionRequest? {
        val request = recordingPermissions.consume(eventId) ?: return null
        mutableState.value = mutableState.value.copy(
            recordingPermissionPhase = recordingPermissions.phase,
            recordingPermissionLaunch = null,
        )
        return request
    }

    /** 麦克风允许或拒绝都继续通知权限；音轨以真正启动时的授权状态为准。 */
    fun onMicrophonePermissionResult() {
        val event = recordingPermissions.onMicrophoneResult() ?: return
        mutableState.value = mutableState.value.copy(
            recordingPermissionPhase = recordingPermissions.phase,
            recordingPermissionLaunch = event,
        )
    }

    /** 页面在通知权限结果回调后调用；允许与拒绝都进入同一个启动路径。 */
    fun onNotificationPermissionResult() {
        if (!recordingPermissions.onNotificationResult()) return
        mutableState.value = mutableState.value.copy(
            recordingPermissionPhase = recordingPermissions.phase,
            recordingPermissionLaunch = null,
        )
        recordingLaunchPending = true
        startRecordingInternal()
    }

    private fun startRecordingInternal() {
        val state = mutableState.value
        val pair = if (state.dualVideoAllowed) mutableState.value.capabilities?.concurrentPair else null
        val withAudio = audioPermissionGranted()
        mutableState.value = mutableState.value.copy(recordingWithAudio = withAudio)
        // 只有双摄合成视频才需要在开录前把版式提交到 CompositionSettings；单后置没有 composition。
        viewModelScope.launch {
            if (state.dualVideoAllowed) {
                compositionRecorder.record(state.layout)
            }
            coordinator.launch(appContext, pair, state.layout, withAudio)
        }
    }

    // ------------------------------------------------------------------ RAW

    fun captureRaw() {
        // 顺序拍摄已有一帧在内存里：RAW 会独占并重绑会话，必须等这一组结束。
        if (!mutableState.value.rebindEnabled) return
        val plan = mutableState.value.rawPlan ?: run {
            mutableState.value = mutableState.value.copy(error = CaptureError(CaptureErrorKind.RAW_UNAVAILABLE))
            return
        }
        launchAdvanced(BusyReason.RAW) { token, _ ->
            val ids = plan.targets.associate { it.role to storage.newCaptureId() }
            val concurrentSettlement = DurableSettlement<Map<LensRole, ConcurrentStillFrame>>(
                viewModelScope,
                onFailure = {
                    mutableState.value = mutableState.value.copy(
                        error = CaptureError(CaptureErrorKind.RAW_FAILED),
                    )
                },
            ) { frames -> settleConcurrentRaw(ids, frames) }
            var count = 0
            var bytes = 0L
            var sequentialFallback = false
            var concurrentSettled = false
            var captureFailure: RawCaptureBatchFailure? = null
            val issues = mutableMapOf<LensRole, OriginalIssue>()
            suspend fun save(role: LensRole, dng: ByteArray, timestamp: Long) {
                gallery.saveRaw(dng, ids.getValue(role), role, timestamp)
                count++
                bytes += dng.size
            }
            handoff.take(token) {
                suspend fun sequential() {
                    try {
                        rawCapturer.captureDngsLocked(plan.targets, ids) { frame ->
                            withContext(NonCancellable) {
                                if (!saveOriginal { save(frame.role, frame.dng, frame.timestampNanos) }) {
                                    issues[frame.role] = OriginalIssue.SAVE_FAILED
                                }
                            }
                        }
                    } catch (failure: RawCaptureBatchFailure) {
                        if (failure.stage == RawCaptureFailureStage.SAVE) {
                            issues[failure.failedTarget.role] = OriginalIssue.SAVE_FAILED
                        } else {
                            captureFailure = failure
                        }
                    }
                }
                if (plan.mode != RawCaptureMode.CONCURRENT_DUAL) sequential()
                else {
                    val result = concurrentStill.capture(
                        checkNotNull(currentPair()),
                        ConcurrentStillFormat.RAW,
                        ids,
                        ConcurrentStillFramesReady { snapshot -> concurrentSettlement.launch(snapshot.frames) },
                    )
                    routeStill(result, onUnsubmitted = { sequentialFallback = true; sequential() }, onSubmitted = { frames ->
                        concurrentSettlement.launchOrAwait(frames)
                        concurrentSettled = true
                    }, onCloseUnconfirmed = {
                        reportCameraReleaseTimeout()
                        concurrentSettled = true
                    })
                }
            }
            if (concurrentSettled) return@launchAdvanced
            val failure = captureFailure
            publishRawOutcome(
                count = count,
                bytes = bytes,
                issues = issues,
                captureFailure = failure,
                sequentialFallback = sequentialFallback,
            )
        }
    }

    private suspend fun settleConcurrentRaw(
        ids: Map<LensRole, String>,
        frames: Map<LensRole, ConcurrentStillFrame>,
    ) {
        var count = 0
        var bytes = 0L
        val issues = mutableMapOf<LensRole, OriginalIssue>()
        for (role in ids.keys) {
            val frame = frames[role]
            if (frame == null) {
                issues[role] = OriginalIssue.MISSING
            } else if (saveOriginal {
                gallery.saveRaw(frame.bytes, ids.getValue(role), role, frame.timestampNanos)
            }) {
                count++
                bytes += frame.bytes.size
            } else {
                issues[role] = OriginalIssue.SAVE_FAILED
            }
        }
        publishRawOutcome(count, bytes, issues, captureFailure = null, sequentialFallback = false)
    }

    private fun publishRawOutcome(
        count: Int,
        bytes: Long,
        issues: Map<LensRole, OriginalIssue>,
        captureFailure: RawCaptureBatchFailure?,
        sequentialFallback: Boolean,
    ) {
        mutableState.value = mutableState.value.copy(
            error = when {
                captureFailure != null -> CaptureError(
                    kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
                    rawSavedCount = count,
                    rawRole = captureFailure.failedTarget.role,
                    originalIssues = issues,
                    rawSequentialFallback = sequentialFallback,
                )
                issues.isNotEmpty() -> CaptureError(
                    CaptureErrorKind.ORIGINALS_INCOMPLETE,
                    rawSavedCount = count,
                    originalIssues = issues,
                    rawSequentialFallback = sequentialFallback,
                )
                else -> null
            },
            savedNote = if (count == 0) null else SavedNote(
                rawFiles = count,
                rawTotalKb = bytes / 1024,
                kinds = if (sequentialFallback) listOf(SavedNoteKind.RAW_SEQUENTIAL_FALLBACK) else emptyList(),
            ),
            recordingSaved = false,
        )
    }

    private fun reportCameraReleaseTimeout() {
        mutableState.value = mutableState.value.copy(
            error = CaptureError(CaptureErrorKind.CAMERA_RELEASE_TIMEOUT),
        )
    }

    // ------------------------------------------------------------------ 手动参数

    fun toggleTools() {
        val state = mutableState.value
        val target = if (state.toolPanel == CaptureToolPanel.CLOSED) {
            CaptureToolPanel.ROOT
        } else {
            CaptureToolPanel.CLOSED
        }
        mutableState.value = state.withToolPanel(target)
    }

    fun openManualTools() {
        val state = mutableState.value
        val next = state.withToolPanel(CaptureToolPanel.MANUAL)
        if (next.toolPanel != CaptureToolPanel.MANUAL) {
            mutableState.value = next
            return
        }
        mutableState.value = next.copy(manualRanges = controller.manualRanges())
    }

    fun openLayoutTools() {
        mutableState.value = mutableState.value.withToolPanel(CaptureToolPanel.LAYOUT)
    }

    fun captureRawFromTools() {
        if (mutableState.value.toolPanel != CaptureToolPanel.ROOT) return
        mutableState.value = mutableState.value.copy(toolPanel = CaptureToolPanel.CLOSED)
        captureRaw()
    }

    fun toggleManual() {
        if (mutableState.value.toolPanel == CaptureToolPanel.MANUAL) {
            mutableState.value = mutableState.value.copy(toolPanel = CaptureToolPanel.CLOSED)
        } else {
            openManualTools()
        }
    }

    fun setManualEnabled(enabled: Boolean) {
        if (!mutableState.value.actionEnabled) return
        val ranges = mutableState.value.manualRanges
        val current = mutableState.value.manual
        val next = if (enabled && ranges != null) {
            current.copy(
                enabled = true,
                iso = if (current.iso == 0) (ranges.isoMin + ranges.isoMax) / 2 else current.iso,
                shutterNanos = if (current.shutterNanos == 0L) {
                    com.ultracam.app.core.camera.ManualController.shutterFor(0.35f, ranges)
                } else {
                    current.shutterNanos
                },
            )
        } else {
            current.copy(enabled = false)
        }
        applyManual(next)
    }

    fun setIsoPosition(position: Float) {
        if (!mutableState.value.actionEnabled) return
        val ranges = mutableState.value.manualRanges ?: return
        val iso = (ranges.isoMin + (ranges.isoMax - ranges.isoMin) * position.coerceIn(0f, 1f)).toInt()
        applyManual(mutableState.value.manual.copy(iso = iso))
    }

    fun setShutterPosition(position: Float) {
        if (!mutableState.value.actionEnabled) return
        val ranges = mutableState.value.manualRanges ?: return
        val nanos = com.ultracam.app.core.camera.ManualController.shutterFor(position, ranges)
        applyManual(mutableState.value.manual.copy(shutterNanos = nanos))
    }

    fun setFocusPosition(position: Float) {
        if (!mutableState.value.actionEnabled) return
        val ranges = mutableState.value.manualRanges ?: return
        val diopters = ranges.focusMaxDiopters * (1f - position.coerceIn(0f, 1f))
        applyManual(mutableState.value.manual.copy(focusDiopters = diopters))
    }

    private fun applyManual(settings: com.ultracam.app.core.camera.ManualSettings) {
        mutableState.value = mutableState.value.copy(manual = settings)
        viewModelScope.launch { controller.applyManual(settings) }
    }

    // ------------------------------------------------------------------ 缩略图

    fun refreshLatestGallery() {
        val generation = ++latestGalleryGeneration
        latestGalleryJob?.cancel()
        latestGalleryJob = viewModelScope.launch {
            val item = try {
                gallery.items(limit = 1).firstOrNull()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
            val thumbnail = if (item == null) {
                null
            } else {
                try {
                    gallery.loadThumbnail(item.uri, LATEST_GALLERY_SIZE)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    null
                }
            }
            ensureActive()
            if (generation != latestGalleryGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                latestGalleryThumbnail = thumbnail,
                latestGalleryName = item?.displayName.takeIf { thumbnail != null },
            )
        }
    }

    /**
     * 预加载当前可见/预取窗口内的 LUT。
     *
     * 读取与解析在 [StyleRepository.preload] 里切到 IO；这里只更新有界状态。
     * 窗口未变化时直接返回，滑杆拖动等高频刷新不会重复派发。
     */
    private fun preloadVisibleLuts(snapshot: CaptureUiState) {
        val window = LutPreloadWindow.idsOf(snapshot.styleEntries, snapshot.selectedEntryId, visibleStyleEntries)
        if (window == lutPreloadWindow) {
            mutableState.value = snapshot
            return
        }
        lutPreloadWindow = window
        lutPreloadJob?.cancel()
        val bounded = snapshot.withPreloadedLuts(snapshot.loadedLuts, window)
        mutableState.value = bounded
        val missing = window.toSet() - bounded.loadedLuts.keys
        if (missing.isEmpty()) return
        lutPreloadJob = viewModelScope.launch {
            val preloaded = styleRepository.preload(missing)
            ensureActive() // 即使非协作式读取在 A → B → A 后返回，也不可覆盖当前状态。
            val current = mutableState.value
            mutableState.value = current.withPreloadedLuts(current.loadedLuts + preloaded, window)
        }
    }

    fun onVisibleStyleEntries(ids: List<String>) {
        visibleStyleEntries = ids
        preloadVisibleLuts(mutableState.value)
    }

    /** 页面进入时刷新索引；风格选择、强度拖动只读当前状态中的条目。 */
    internal suspend fun refreshStyleEntries() {
        val entries = withContext(Dispatchers.IO) { StyleStripEntries.build(styleRepository) }
        val current = mutableState.value
        if (entries != current.styleEntries) {
            preloadVisibleLuts(current.copy(styleEntries = entries))
            refreshThumbnails()
        }
    }

    fun refreshThumbnails() {
        val view = host?.previewView(com.ultracam.app.core.camera.PreviewSlot.MAIN) ?: return
        val generation = ++thumbnailGeneration
        val style = mutableState.value.style
        val entries = mutableState.value.styleEntries
        // 拖动滑杆时刷新会高频触发：取消上一轮渲染，避免无界排队；generation 仍是最终裁决。
        thumbnailJob?.cancel()
        thumbnailJob = viewModelScope.launch {
            val bitmap = try {
                view.bitmap
            } catch (error: Throwable) {
                null
            } ?: return@launch
            val thumbnails = withContext(Dispatchers.Default) {
                val size = THUMBNAIL_SIZE
                val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
                val pixels = IntArray(size * size)
                scaled.getPixels(pixels, 0, size, 0, 0, size, size)
                scaled.recycle()
                entries.associate { entry ->
                    ensureActive()
                    val params = StyleStripEntries.paramsFor(entry.id, style)
                    val look: StyleLook = StyleComposer.compose(
                        params,
                        styleRepository.lut(params.lutId),
                    )
                    entry.id to Bitmap.createBitmap(
                        StyleRasterizer.apply(pixels, size, size, look),
                        size,
                        size,
                        Bitmap.Config.ARGB_8888,
                    )
                }
            }
            // 旧任务返回时 generation 已过期：不写缩略图，更不覆盖用户新选的风格。
            // 缩略图不主动回收：风格条可能正在绘制上一帧。
            mutableState.value = mutableState.value.applyThumbnailUpdate(
                ThumbnailUpdate(generation, thumbnails),
                activeGeneration = thumbnailGeneration,
            )
        }
    }

    private fun watermarkText(): String? = if (mutableState.value.settings.watermarkEnabled) {
        mutableState.value.settings.watermarkText
    } else {
        null
    }

    /** 持久化的 HEIF 偏好在没有编码器时停用行为，由设置页显示原因。 */
    private fun heifExportAllowed(): Boolean {
        val capabilities = mutableState.value.capabilities ?: return true
        val capability = capabilities.formats[CaptureFormat.HEIF]
        if (capability == null) return capabilities.supportsHeif
        return capability.level != CapabilityLevel.UNSUPPORTED
    }

    fun setLayoutPreset(preset: LayoutPreset) {
        setLayout(mutableState.value.layout.copy(preset = preset))
    }

    fun swapPrimary() {
        if (!mutableState.value.rebindEnabled) return
        val videoSession = sessionState.videoMode
        toggleMirrorPrimary()
        // 视频会话里 setLayout 已经更新合成设置，不需要重建会话；
        // 照片会话的画中画来自绑定时的相机职责，仍需重绑。
        if (!videoSession) openSession()
    }

    fun currentPair(): ConcurrentPair? = mutableState.value.capabilities?.concurrentPair

    override fun onCleared() {
        super.onCleared()
        pageToken?.let { token -> if (handoff.current(token)) { handoff.detach(token); watchdog.stop() } }
    }

    companion object {
        private const val THUMBNAIL_SIZE = 96
        private const val LATEST_GALLERY_SIZE = 144
    }
}
