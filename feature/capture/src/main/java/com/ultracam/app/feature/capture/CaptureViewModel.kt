package com.ultracam.app.feature.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraPreviewHost
import com.ultracam.app.core.camera.CaptureFailure
import com.ultracam.app.core.camera.CaptureResultAggregator
import com.ultracam.app.core.camera.CaptureSessionReducer
import com.ultracam.app.core.camera.CaptureSessionState
import com.ultracam.app.core.camera.FlashSetting
import com.ultracam.app.core.camera.PreviewSlot
import com.ultracam.app.core.camera.RawCaptureBatchFailure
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
import com.ultracam.app.core.model.RawCameraTarget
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
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.core.style.StyleRasterizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SequentialStage { IDLE, AWAITING_FLIP, AWAITING_SECOND_SHUTTER }

/** 版式无法在视频合成里真实表达时的显式说明，由界面翻译成本地化文案。 */
enum class LayoutNotice { VIDEO_UNSUPPORTED }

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
}

data class CaptureError(
    val kind: CaptureErrorKind,
    /** RAW 部分成功时已落库的 DNG 数量。 */
    val rawSavedCount: Int = 0,
    /** RAW 部分成功时失败的镜头角色。 */
    val rawRole: LensRole? = null,
    /** 录像失败的类型化原因；界面据此选择文案。 */
    val recordingFailure: RecordingFailure? = null,
)

/** Ultra HDR 无法按请求启用时的明确原因，与普通会话降级分开。 */
enum class HdrNotice {
    FORMAT_UNSUPPORTED,
    CONCURRENT_NOT_WIRED,
    PRIMARY_ROLE_UNSUPPORTED,
    SECONDARY_ROLE_UNSUPPORTED,
    CAMERA_REJECTED,
}

/** 最近一次落盘的补充说明；尺寸与计数保持 locale 中立。 */
enum class SavedNoteKind {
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
    val notificationPermissionRequest: Int = 0,
    val busyReason: BusyReason? = null,
    val hint: CaptureHint = CaptureHint.NO_CAMERA,
    val sequentialStage: SequentialStage = SequentialStage.IDLE,
    /** 快门已提交、结果尚未返回；同一帧内的重复点击必须被拒绝。 */
    val shutterPending: Boolean = false,
    /** 版式无法在视频合成里真实表达时的说明；null 表示没有待说明的冲突。 */
    val layoutNotice: LayoutNotice? = null,
    val degradeNote: DegradeReason? = null,
    /** Ultra HDR 无法启用时的明确原因；与会话降级分开，便于分别清除。 */
    val hdrNote: HdrNotice? = null,
    val savedNote: SavedNote? = null,
    /** 最近一次录像已保存；文案由界面本地化，ViewModel 不持有中文。 */
    val recordingSaved: Boolean = false,
    val error: CaptureError? = null,
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    val settings: SettingsSnapshot = SettingsSnapshot(),
    val styleEntries: List<com.ultracam.app.core.model.StylePreset> = StylePresets.ALL,
    val selectedEntryId: String = StylePresets.NATURAL_ID,
    val manualOpen: Boolean = false,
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

    /** 单摄视频不受合成版式限制；只有合成视频要求小窗/叠化。 */
    val videoLayoutReady: Boolean get() =
        !composedVideo || videoLayoutSupported(layout.preset)

    /**
     * 快门的真实可用性：视频录制中只保留「停止」；顺序拍摄等待翻转时禁用；
     * 照片拍摄在 pending 期间禁用，避免同一帧内重复提交。
     */
    val shutterEnabled: Boolean get() = when {
        // 只有双摄合成视频才受版式限制；单后置录像没有 composition，分屏不会生效也不会阻塞开录。
        videoMode -> (canShoot && videoLayoutReady) || recordingActive
        sequentialStage == SequentialStage.AWAITING_FLIP -> false
        else -> canShoot && !shutterPending
    }

    /** 同步占位：返回 null 表示这一下点击不应开始新的拍摄。 */
    fun beginPhotoShutter(): CaptureUiState? {
        if (!shutterEnabled) return null
        return copy(shutterPending = true)
    }

    /**
     * 版式提交的纯决策。忙碌/录制中拒绝；视频里无法真实表达的版式只给出说明，
     * 不悄悄把小窗当成提交结果。
     */
    fun withCommittedLayout(layout: CompositeLayout): CaptureUiState? {
        if (!actionEnabled) return null
        if (composedVideo && !videoLayoutSupported(layout.preset)) {
            return copy(layoutNotice = LayoutNotice.VIDEO_UNSUPPORTED)
        }
        return copy(layout = layout, layoutNotice = null)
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
        if (next.layoutNotice == null && next.composedVideo) {
            recordComposition(next.layout)
        }
        return next
    }

    /**
     * RAW 入口当前会执行的形态。`null` 表示能力未知或默认后置未声明 RAW。
     * 双路只可能投影为 [com.ultracam.app.core.camera.RawCaptureMode.SEQUENTIAL_DUAL]。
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
    ).reconcileLayoutNotice()

    /**
     * 版式说明只由当前真实能力推导：合成视频且版式无法表达时才提示，
     * 单摄/顺序/照片一律清空。设置变化、能力刷新、降级与会话重开都经过这里，
     * 因此不会留下过期说明，也不会出现快门禁用却没有原因。
     */
    fun reconcileLayoutNotice(): CaptureUiState = copy(
        layoutNotice = if (composedVideo && !videoLayoutSupported(layout.preset)) {
            LayoutNotice.VIDEO_UNSUPPORTED
        } else {
            null
        },
    )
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
    private val coordinator: RecordingSessionCoordinator,
    private val appContext: Context,
    /** 视频合成设置的提交端口；生产委托 CameraController，测试注入 fake。 */
    private val compositionRecorder: CompositionSettingsRecorder =
        CameraCompositionSettingsRecorder(controller),
) : ViewModel() {

    private val mutableState = MutableStateFlow(CaptureUiState(settings = settings.snapshot.value))
    val state: StateFlow<CaptureUiState> = mutableState.asStateFlow()

    private var host: CameraPreviewHost? = null
    private var owner: androidx.lifecycle.LifecycleOwner? = null
    private var sequentialPrimary: Shot? = null
    /** 本组顺序拍摄的第一张是否按 JPEG_R 拍下；翻转降级后仍需保留它的原片。 */
    private var sequentialPrimaryHdr = false
    /** 顺序拍摄主/副两路各自的 HDR 绑定状态；非顺序会话为 null。 */
    private var sequentialHdr: SequentialHdrBindings? = null
    private var pendingRecordingStart = false
    private var notificationPrompted = false
    private var thumbnailJob: Job? = null
    private var thumbnailGeneration = 0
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
                mutableState.value = mutableState.value.copy(settings = snapshot)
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
                        !sessionState.videoMode &&
                        sessionState.mode != CaptureMode.CONCURRENT -> openSession()
                }
            }
        }
        viewModelScope.launch {
            val capabilities = probe.probe()
            applyCapabilities(capabilities)
            mutableState.value = mutableState.value.copy(
                styleEntries = StyleStripEntries.build(styleRepository),
                selectedEntryId = StyleStripEntries.entryIdOf(mutableState.value.style),
            )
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
                mutableState.value = mutableState.value.copy(recording = recordingState)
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
                if (wasActive && !active) {
                    // 终态后 Service 解绑相机；页面仍附着时用页面 owner 重开普通预览会话。
                    watchdog.stop()
                    openSession()
                }
            }
        }
    }

    private fun applySessionState(next: CaptureSessionState) {
        sessionState = next
        mutableState.value = mutableState.value.applySessionState(next)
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
    }

    fun attach(host: CameraPreviewHost, owner: androidx.lifecycle.LifecycleOwner) {
        this.host = host
        this.owner = owner
        // 回到页面只换 SurfaceProvider；录制会话属于 Service，不受页面影响。
        controller.attachPreviewSurface(PreviewSlot.MAIN, host.previewView(PreviewSlot.MAIN))
        controller.attachPreviewSurface(PreviewSlot.PIP, host.previewView(PreviewSlot.PIP))
        controller.attachPreviewSurface(PreviewSlot.COMPOSITE, host.previewView(PreviewSlot.COMPOSITE))
        viewModelScope.launch { coordinator.onPageAttached() }
        if (!mutableState.value.recordingActive) openSession()
    }

    fun detach() {
        // 只摘 Surface，绝不 unbind/rebind，更不停 Service 里的录制。
        controller.detachPreviewSurface(PreviewSlot.MAIN)
        controller.detachPreviewSurface(PreviewSlot.PIP)
        controller.detachPreviewSurface(PreviewSlot.COMPOSITE)
        host = null
        owner = null
        viewModelScope.launch {
            coordinator.onPageDetached()
            if (!mutableState.value.recordingActive) controller.release()
        }
    }

    private fun openSession() {
        // 录制期间相机归 Service 所有，页面设置变化不得重绑会话。
        if (mutableState.value.recordingActive) return
        // 顺序拍摄已有一帧在原图内存里：重绑会释放旧会话，第一张随之丢失。
        if (mutableState.value.sequentialStage != SequentialStage.IDLE) return
        mutableState.value = mutableState.value.reconcileLayoutNotice()
        val host = host ?: return
        val owner = owner ?: return
        val capabilities = mutableState.value.capabilities ?: return
        val state = sessionState
        val layout = mutableState.value.layout
        // 重绑前先停看门狗，旧相机关闭事件不能污染新会话。
        watchdog.stop()
        // 忙碌标记同步落下：会话未绑定完成前，用户不能切模式、动版式或开录。
        mutableState.value = mutableState.value.copy(busyReason = BusyReason.OPENING_CAMERA)
        viewModelScope.launch {
            // HDR 按实际镜头角色准入：单摄只要求后置；顺序只要求主画面，
            // 副画面缺失时单独降级；并发 JPEG_R 尚未接线，任何矩阵等级都不开放。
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
                bindSession(owner, host, state, pair, layout, capabilities, ultraHdrActive)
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
            HdrGateReason.CONCURRENT_NOT_WIRED -> HdrNotice.CONCURRENT_NOT_WIRED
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
        val capabilities = mutableState.value.capabilities ?: return
        if (sessionState.runtimeDegraded) return
        watchdog.stop()
        applySessionState(CaptureSessionReducer.degrade(sessionState, reason, capabilities))
        mutableState.value = mutableState.value.copy(degradeNote = reason)
        if (mutableState.value.recordingActive) {
            // 录制中只走停止/Finalize，不在写入过程中重绑相机。
            viewModelScope.launch { coordinator.stop() }
            return
        }
        openSession()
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
        mutableState.value = mutableState.value.copy(
            style = style,
            selectedEntryId = entryId,
            styleEntries = StyleStripEntries.build(styleRepository),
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
        mutableState.value = mutableState.value.copy(flash = next)
    }

    fun setVideoMode(video: Boolean) {
        if (!mutableState.value.rebindEnabled) return
        val capabilities = mutableState.value.capabilities ?: return
        if (sessionState.videoMode == video) return
        // applySessionState 会按新的 composedVideo 与版式重新推导说明，
        // 照片里选的分屏进入合成视频时自然得到 VIDEO_UNSUPPORTED，离开时自动清除。
        applySessionState(
            CaptureSessionReducer.setVideoMode(
                sessionState,
                video,
                capabilities,
                mutableState.value.settings.dualCaptureEnabled,
            ),
        )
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
        mutableState.value = mutableState.value.copy(savedNote = null, recordingSaved = false)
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
        mutableState.value = pending
        if (pending.sequentialStage == SequentialStage.AWAITING_SECOND_SHUTTER) {
            completeSequentialCapture()
        } else {
            startPhotoCapture()
        }
    }

    private fun startPhotoCapture() {
        val mode = mutableState.value.mode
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
        if (mutableState.value.sequentialStage != SequentialStage.AWAITING_FLIP) return
        viewModelScope.launch {
            val capabilities = mutableState.value.capabilities
            if (capabilities == null) {
                // 翻转必须有真实能力数据才能计算目标尺寸；不能静默留在 AWAITING_FLIP。
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.LENS_SWITCH_FAILED),
                )
                return@launch
            }
            mutableState.value = mutableState.value.copy(busyReason = BusyReason.SWITCHING_LENS)
            val target = if (mutableState.value.layout.primaryIsBack) LensRole.FRONT else LensRole.BACK
            watchdog.stop()
            try {
                bindLensWithHdrFallback(
                    owner,
                    host,
                    target,
                    capabilities,
                    ultraHdr = sequentialHdr?.hdrFor(target) ?: false,
                )
                // 翻转后绑定的是新物理相机，看门狗必须重新观察。
                watchdog.watch(controller.activeCameraInfos, ::onDegrade)
                mutableState.value = mutableState.value.copy(
                    sequentialStage = SequentialStage.AWAITING_SECOND_SHUTTER,
                    busyReason = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.LENS_SWITCH_FAILED),
                    busyReason = null,
                )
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
    }

    // ------------------------------------------------------------------ 录制

    private fun toggleRecording() {
        if (mutableState.value.recordingActive) {
            // 通知与页面共用同一个停止入口。终态流程由 coordinator 自己的作用域执行，
            // 这里只发一次请求；取消页面 job 不会打断 Finalize 与资源释放。
            viewModelScope.launch { coordinator.stop() }
            return
        }
        if (mutableState.value.composedVideo &&
            !videoLayoutSupported(mutableState.value.layout.preset)
        ) {
            // 合成模式无法真实表达当前版式：拒绝开录，并保留明确说明，而不是录成小窗。
            mutableState.value = mutableState.value.copy(
                layoutNotice = LayoutNotice.VIDEO_UNSUPPORTED,
            )
            return
        }
        // 首次录像前问一次通知权限；拒绝也照样启动前台录像。
        if (!notificationPrompted) {
            notificationPrompted = true
            pendingRecordingStart = true
            mutableState.value = mutableState.value.copy(
                notificationPermissionRequest = mutableState.value.notificationPermissionRequest + 1,
            )
            return
        }
        startRecordingInternal()
    }

    /** 页面在通知权限结果回调后调用；允许与拒绝都进入同一个启动路径。 */
    fun onNotificationPermissionResult() {
        if (!pendingRecordingStart) return
        pendingRecordingStart = false
        startRecordingInternal()
    }

    private fun startRecordingInternal() {
        val state = mutableState.value
        if (state.composedVideo && !videoLayoutSupported(state.layout.preset)) {
            // 通知授权期间用户可能把版式改成不支持合成表达的分屏：同样拒绝开录。
            mutableState.value = state.copy(layoutNotice = LayoutNotice.VIDEO_UNSUPPORTED)
            return
        }
        val pair = if (state.dualVideoAllowed) mutableState.value.capabilities?.concurrentPair else null
        val withAudio = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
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
        // 忙碌标记同步落下，第二次点击不会再起一组 RAW。
        mutableState.value = mutableState.value.copy(busyReason = BusyReason.RAW)
        viewModelScope.launch {
            try {
                val capabilities = mutableState.value.capabilities ?: probe.probe()
                val plan = RawCapturePlanner.plan(
                    capabilities,
                    mutableState.value.settings.dualCaptureEnabled,
                ) ?: run {
                    // 后置未声明 RAW 是能力结论，不是拍摄异常；直接给出可理解的原因。
                    mutableState.value = mutableState.value.copy(
                        error = CaptureError(CaptureErrorKind.RAW_UNAVAILABLE),
                    )
                    return@launch
                }

                // 每一路成功就立刻落库；取消或第二路失败都不会丢掉已保存的 DNG。
                val captureIds = mutableMapOf<RawCameraTarget, String>()
                val saved = rawCapturer.captureDngs(
                    targets = plan.targets,
                    captureIdFor = { target ->
                        storage.newCaptureId().also { captureIds[target] = it }
                    },
                    onCaptured = { result ->
                        val captureId = captureIds.getValue(
                            RawCameraTarget(result.cameraId, result.role),
                        )
                        gallery.saveRaw(
                            dng = result.dng,
                            captureId = captureId,
                            role = result.role,
                            timestampNanos = result.timestampNanos,
                        )
                    },
                )
                val totalKb = saved.sumOf { it.dng.size } / 1024
                mutableState.value = mutableState.value.copy(
                    savedNote = SavedNote(rawFiles = saved.size, rawTotalKb = totalKb.toLong()),
                    recordingSaved = false,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: RawCaptureBatchFailure) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(
                        kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
                        rawSavedCount = error.captured.size,
                        rawRole = error.failedTarget.role,
                    ),
                )
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = CaptureError(CaptureErrorKind.RAW_FAILED),
                )
            } finally {
                mutableState.value = mutableState.value.copy(busyReason = null)
                // RAW 会独占会话，拍完重新绑定取景。
                openSession()
            }
        }
    }

    // ------------------------------------------------------------------ 手动参数

    fun toggleManual() {
        if (!mutableState.value.actionEnabled) return
        val open = !mutableState.value.manualOpen
        val ranges = if (open) controller.manualRanges() else mutableState.value.manualRanges
        mutableState.value = mutableState.value.copy(manualOpen = open, manualRanges = ranges)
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

    fun refreshThumbnails() {
        val view = host?.previewView(com.ultracam.app.core.camera.PreviewSlot.MAIN) ?: return
        val generation = ++thumbnailGeneration
        val style = mutableState.value.style
        val entries = StyleStripEntries.build(styleRepository)
        // 风格资产列表随刷新更新；选中项仍只由用户操作写入。
        mutableState.value = mutableState.value.copy(styleEntries = entries)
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
        watchdog.stop()
    }

    companion object {
        private const val THUMBNAIL_SIZE = 96
    }
}
