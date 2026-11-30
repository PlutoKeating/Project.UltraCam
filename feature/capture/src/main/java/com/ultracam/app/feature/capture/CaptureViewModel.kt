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
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.model.Shot
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import com.ultracam.app.core.render.HdrGate
import com.ultracam.app.core.render.HdrInspection
import com.ultracam.app.core.render.HdrOutputNote
import com.ultracam.app.core.render.HdrOutputPolicy
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.render.JpegIo
import com.ultracam.app.core.render.RenderOutput
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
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
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val hint: CaptureHint = CaptureHint.NO_CAMERA,
    val sequentialStage: SequentialStage = SequentialStage.IDLE,
    val degradeNote: String? = null,
    val lastSaved: String? = null,
    val error: String? = null,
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
    val recordingActive: Boolean get() = recording.phase == RecordingPhase.STARTING ||
        recording.phase == RecordingPhase.RECORDING ||
        recording.phase == RecordingPhase.FINALIZING
    val recordingPhase: RecordingPhase get() = recording.phase
    val recordingSeconds: Int get() = (recording.elapsedNanos / 1_000_000_000L).toInt()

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
    private val storage: CaptureStorage,
    private val settings: AppSettings,
    private val heifExporter: HeifExporter,
    private val rawCapturer: RawCapturer,
    private val coordinator: RecordingSessionCoordinator,
    private val appContext: Context,
) : ViewModel() {

    private val mutableState = MutableStateFlow(CaptureUiState(settings = settings.snapshot.value))
    val state: StateFlow<CaptureUiState> = mutableState.asStateFlow()

    private var host: CameraPreviewHost? = null
    private var owner: androidx.lifecycle.LifecycleOwner? = null
    private var sequentialPrimary: Shot? = null
    private var pendingRecordingStart = false
    private var notificationPrompted = false
    private var thumbnailJob: Job? = null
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
                        mutableState.value = mutableState.value.copy(lastSaved = "已保存到相册")

                    recordingState.phase == RecordingPhase.FAILED && previous != RecordingPhase.FAILED ->
                        mutableState.value = mutableState.value.copy(
                            error = recordingState.error ?: "录像失败，原始片段已保留",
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
        val host = host ?: return
        val owner = owner ?: return
        val capabilities = mutableState.value.capabilities ?: return
        val state = sessionState
        val layout = mutableState.value.layout
        // 重绑前先停看门狗，旧相机关闭事件不能污染新会话。
        watchdog.stop()
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在打开相机")
            // 并发 JPEG_R 的准入由 HdrOutputPolicy 裁决（只有 VERIFIED 才 Allowed），
            // 但 CameraX 1.7 的并发 ImageCapture 仍只绑定普通 JPEG；本版只把
            // 单摄与顺序拍摄标记为 HDR，不伪造并发 HDR 产物。
            ultraHdrActive = !state.videoMode &&
                state.mode != CaptureMode.CONCURRENT &&
                HdrOutputPolicy.gate(
                    mode = state.mode,
                    hdrRequested = mutableState.value.settings.ultraHdrPreferred,
                    rawRequestedThisShutter = false,
                    capability = capabilities.formatCapability(CaptureFormat.ULTRA_HDR).level,
                ) == HdrGate.Allowed
            // 双摄录像被关掉或本会话已经降级时，只绑定单后置；录像本身仍然可用。
            val pair = if (state.dualVideoAllowed) capabilities.concurrentPair else null
            try {
                if (state.videoMode) {
                    controller.openVideo(owner, pair, layout)
                } else {
                    controller.openPhoto(
                        owner,
                        host,
                        state.mode,
                        pair,
                        layout,
                        ultraHdrActive,
                    )
                }
            } catch (error: CaptureFailure) {
                onSessionFailure(error, capabilities)
                return@launch
            }
            watchdog.watch(controller.activeCameraInfos, ::onDegrade)
            mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
            refreshThumbnails()
        }
    }

    private fun onSessionFailure(error: CaptureFailure, capabilities: CameraCapabilities) {
        // 只有并发会话有下一级可退；降级状态在本会话内持久，fallback 再失败就直接报错。
        if (!sessionState.runtimeDegraded && sessionState.mode == CaptureMode.CONCURRENT) {
            val reason = DegradeReason.BIND_FAILED
            applySessionState(CaptureSessionReducer.degrade(sessionState, reason, capabilities))
            mutableState.value = mutableState.value.copy(
                degradeNote = degradeNoteFor(reason),
                busy = false,
                busyMessage = null,
            )
            openSession()
            return
        }
        mutableState.value = mutableState.value.copy(
            busy = false,
            busyMessage = null,
            error = error.message,
        )
    }

    private fun onDegrade(reason: DegradeReason) {
        val capabilities = mutableState.value.capabilities ?: return
        if (sessionState.runtimeDegraded) return
        watchdog.stop()
        applySessionState(CaptureSessionReducer.degrade(sessionState, reason, capabilities))
        mutableState.value = mutableState.value.copy(degradeNote = degradeNoteFor(reason))
        if (mutableState.value.recordingActive) {
            // 录制中只走停止/Finalize，不在写入过程中重绑相机。
            viewModelScope.launch { coordinator.stop() }
            return
        }
        openSession()
    }

    private fun degradeNoteFor(reason: DegradeReason): String {
        val cause = when (reason) {
            DegradeReason.CAMERA_DEVICE_ERROR -> "相机设备报错"
            DegradeReason.PROVIDER_RESTART -> "相机会话被系统重启"
            DegradeReason.BIND_FAILED -> "相机被占用"
            DegradeReason.FRAME_STALL -> "取景卡住"
        }
        val target = if (sessionState.mode == CaptureMode.SEQUENTIAL) "顺序拍摄" else "单摄"
        return "$cause，已切换到$target"
    }

    fun setLayout(layout: CompositeLayout) {
        if (mutableState.value.recordingActive) return
        mutableState.value = mutableState.value.copy(layout = layout)
        if (mutableState.value.mode == CaptureMode.CONCURRENT) {
            viewModelScope.launch { controller.updateComposition(layout) }
        }
        refreshThumbnails()
    }

    fun setPreset(entryId: String) {
        if (mutableState.value.recordingActive) return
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
        if (mutableState.value.recordingActive) return
        val style = transform(mutableState.value.style).sanitized()
        mutableState.value = mutableState.value.copy(
            style = style,
            selectedEntryId = StyleStripEntries.entryIdOf(style),
        )
        refreshThumbnails()
    }

    fun toggleMirrorPrimary() {
        if (mutableState.value.recordingActive) return
        setLayout(mutableState.value.layout.copy(primaryIsBack = !mutableState.value.layout.primaryIsBack))
    }

    fun cycleFlash() {
        val next = when (mutableState.value.flash) {
            FlashSetting.OFF -> FlashSetting.AUTO
            FlashSetting.AUTO -> FlashSetting.ON
            FlashSetting.ON -> FlashSetting.OFF
        }
        mutableState.value = mutableState.value.copy(flash = next)
    }

    fun setVideoMode(video: Boolean) {
        if (mutableState.value.recordingActive) return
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
        openSession()
    }

    fun setDualEnabled(enabled: Boolean) {
        if (mutableState.value.recordingActive) return
        settings.update { it.copy(dualCaptureEnabled = enabled) }
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null)
    }

    /** 错误的明确恢复动作：清掉提示并用页面 owner 重新打开预览会话。 */
    fun retryAfterError() {
        mutableState.value = mutableState.value.copy(error = null, degradeNote = null)
        if (!mutableState.value.recordingActive) openSession()
    }

    fun clearDegradeNote() {
        mutableState.value = mutableState.value.copy(degradeNote = null)
    }

    fun clearSaved() {
        mutableState.value = mutableState.value.copy(lastSaved = null)
    }

    // ------------------------------------------------------------------ 快门

    fun shutter() {
        if (mutableState.value.busy) return
        if (mutableState.value.videoMode) {
            toggleRecording()
            return
        }
        when (mutableState.value.sequentialStage) {
            SequentialStage.IDLE -> startPhotoCapture()
            SequentialStage.AWAITING_SECOND_SHUTTER -> completeSequentialCapture()
            SequentialStage.AWAITING_FLIP -> Unit
        }
    }

    private fun startPhotoCapture() {
        val mode = mutableState.value.mode
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在拍摄")
            try {
                when (mode) {
                    CaptureMode.CONCURRENT -> finishPairResult(controller.captureBoth(mutableState.value.flash))

                    CaptureMode.SEQUENTIAL -> {
                        val shot = controller.captureOne(mutableState.value.flash)
                        sequentialPrimary = shot
                        mutableState.value = mutableState.value.copy(
                            busy = false,
                            busyMessage = null,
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
                mutableState.value = mutableState.value.copy(error = error.message)
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(error = error.message ?: "拍摄失败")
            } finally {
                mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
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
            mutableState.value = mutableState.value.copy(error = "前后两路拍摄都失败，请重试")
            return
        }
        val note = when (result) {
            is CapturePairResult.PrimaryOnly -> "副画面失败，已保存主画面"
            is CapturePairResult.SecondaryOnly -> "主画面失败，已保存副画面"
            else -> null
        }
        saveSingle(shot, note)
    }

    private suspend fun saveSingle(shot: Shot, note: String?) {
        if (ultraHdrActive) {
            saveHdrSingle(shot, note)
            return
        }
        val output = pipeline.renderSingle(
            jpeg = shot.jpeg,
            role = shot.role,
            layout = mutableState.value.layout,
            style = mutableState.value.style,
            capturedAtMillis = System.currentTimeMillis(),
            mirrorFront = mutableState.value.settings.mirrorFront,
            watermarkText = watermarkText(),
        )
        persist(output, roleOriginalsOf(shot, null), savedNote = note)
    }

    /**
     * Ultra HDR 单张落库：
     * - 原片带增益图时，原始字节另存一条 MediaStore 记录，绝不重编码；
     * - 相机最终只给普通 JPEG 时按普通照片处理，并在提示里明确说明；
     * - 风格/水印/镜像只进 SDR 处理版，sidecar 也只关联 SDR 处理版。
     */
    private suspend fun saveHdrSingle(shot: Shot, note: String?) {
        val capturedAt = System.currentTimeMillis()
        val mirror = mutableState.value.settings.mirrorFront
        val watermark = watermarkText()
        val rendered = pipeline.renderHdr(
            original = shot.jpeg,
            layout = mutableState.value.layout,
            style = mutableState.value.style,
            mirrorFront = mirror,
            watermarkText = watermark,
            primaryIsBack = shot.role == LensRole.BACK,
            capturedAtMillis = capturedAt,
        )
        val plan = HdrOutputPolicy.plan(
            inspection = rendered.inspection,
            style = mutableState.value.style,
            mirrorFront = mirror,
            watermarkText = watermark,
        )
        val hdrNote = when (plan.note) {
            HdrOutputNote.GAIN_MAP_PRESERVED -> "HDR 原片已保留"
            HdrOutputNote.NO_GAIN_MAP -> "未检测到增益图，按普通 JPEG 保存"
        }
        persist(
            output = rendered.sdr,
            originals = roleOriginalsOf(shot, null),
            savedNote = listOfNotNull(note, hdrNote).joinToString(" · "),
            // 先写私有原图，再写独立的 HDR 原片记录，最后才发布 SDR 处理版：
            // 任意一步失败都至少保留上一层产物。
            beforeProcessed = if (plan.keepHdrOriginal) {
                { gallery.saveHdrOriginal(rendered.original, capturedAt) }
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
        val owner = owner ?: return
        val host = host ?: return
        if (mutableState.value.sequentialStage != SequentialStage.AWAITING_FLIP) return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在切换前置")
            val target = if (mutableState.value.layout.primaryIsBack) LensRole.FRONT else LensRole.BACK
            watchdog.stop()
            try {
                controller.bindLens(owner, host, target)
                // 翻转后绑定的是新物理相机，看门狗必须重新观察。
                watchdog.watch(controller.activeCameraInfos, ::onDegrade)
                mutableState.value = mutableState.value.copy(
                    sequentialStage = SequentialStage.AWAITING_SECOND_SHUTTER,
                    busy = false,
                    busyMessage = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = error.message ?: "切换镜头失败",
                    busy = false,
                    busyMessage = null,
                )
            }
        }
    }

    private fun completeSequentialCapture() {
        val primary = sequentialPrimary ?: return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在拍摄副画面")
            var keepForRetry = false
            try {
                val secondary = controller.captureOne(mutableState.value.flash)
                mutableState.value = mutableState.value.copy(busyMessage = "正在合成")
                // 顺序拍摄里先拍的那张就是主画面（布局决定先拍后置还是前置）。
                val capturedAt = System.currentTimeMillis()
                val pair = RawCapturePair(primary, secondary, capturedAt)
                val output = pipeline.render(
                    pair,
                    mutableState.value.layout,
                    mutableState.value.style,
                    mutableState.value.settings.mirrorFront,
                    watermarkText(),
                )
                persist(
                    output,
                    roleOriginalsOf(primary, secondary),
                    savedNote = saveSequentialHdrOriginal(primary, capturedAt),
                )
            } catch (error: CancellationException) {
                keepForRetry = true
                throw error
            } catch (error: Throwable) {
                keepForRetry = true
                mutableState.value = mutableState.value.copy(
                    error = error.message ?: "副画面拍摄失败",
                    busyMessage = "副画面失败，正在保存主画面",
                )
                try {
                    saveSingle(primary, "副画面失败，已保存主画面")
                    keepForRetry = false
                } catch (saveError: CancellationException) {
                    throw saveError
                } catch (saveError: Throwable) {
                    mutableState.value = mutableState.value.copy(
                        error = saveError.message ?: "保存主画面失败",
                    )
                }
            } finally {
                mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
                if (keepForRetry) {
                    // 主图仍在内存里，停在翻转步骤提供重试，绝不静默丢片。
                    mutableState.value = mutableState.value.copy(
                        sequentialStage = SequentialStage.AWAITING_FLIP,
                    )
                } else {
                    sequentialPrimary = null
                    mutableState.value = mutableState.value.copy(sequentialStage = SequentialStage.IDLE)
                }
                restoreSequentialLens()
            }
        }
    }

    private suspend fun restoreSequentialLens() {
        val owner = owner ?: return
        val host = host ?: return
        watchdog.stop()
        try {
            val role = if (mutableState.value.layout.primaryIsBack) LensRole.BACK else LensRole.FRONT
            controller.bindLens(owner, host, role)
            watchdog.watch(controller.activeCameraInfos, ::onDegrade)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            mutableState.value = mutableState.value.copy(
                error = error.message ?: "恢复取景失败",
            )
        }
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

    /**
     * 顺序拍摄只有第一张按 JPEG_R 绑定；这里以真实字节的增益图为准，
     * 带增益图时另存独立 HDR 原片，SDR 合成版仍走普通落库。
     */
    private suspend fun saveSequentialHdrOriginal(shot: Shot, capturedAtMillis: Long): String? {
        if (!ultraHdrActive) return null
        val inspection: HdrInspection = pipeline.inspect(shot.jpeg)
        return if (inspection.hasGainMap) {
            gallery.saveHdrOriginal(shot.jpeg, capturedAtMillis)
            "HDR 原片已保留"
        } else {
            "未检测到增益图，按普通 JPEG 处理"
        }
    }

    private suspend fun persist(
        output: RenderOutput,
        originals: RoleOriginals?,
        savedNote: String? = null,
        /** 在私有原图之后、SDR 处理版发布之前执行；顺序 JPEG_R 用来插 HDR 原片记录。 */
        beforeProcessed: (suspend () -> Unit)? = null,
    ) {
        val captureId = storage.newCaptureId()
        val keepOriginals = mutableState.value.settings.keepOriginals
        if (keepOriginals && originals != null) {
            withContext(Dispatchers.IO) {
                storage.saveOriginals(captureId, originals)
                storage.saveSidecar(captureId, output.sidecar)
            }
        }
        beforeProcessed?.invoke()
        gallery.savePhoto(output.jpeg, captureId, output.sidecar)
        if (mutableState.value.settings.exportHeif && heifExportAllowed()) {
            viewModelScope.launch {
                try {
                    val bitmap = JpegIo.decode(output.jpeg)
                    heifExporter.export(bitmap)
                    bitmap.recycle()
                } catch (error: Throwable) {
                    mutableState.value = mutableState.value.copy(error = "HEIF 导出失败：${error.message}")
                }
            }
        }
        val size = "${output.width} × ${output.height}"
        val note = listOfNotNull(
            savedNote,
            if (keepOriginals && originals == null) "单路前置未保留可再编辑原图" else null,
        ).joinToString(" · ")
        mutableState.value = mutableState.value.copy(
            lastSaved = if (note.isEmpty()) size else "$note · $size",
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
        val pair = if (state.dualVideoAllowed) mutableState.value.capabilities?.concurrentPair else null
        val withAudio = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        mutableState.value = mutableState.value.copy(recordingWithAudio = withAudio)
        coordinator.launch(appContext, pair, state.layout, withAudio)
    }

    // ------------------------------------------------------------------ RAW

    fun captureRaw() {
        if (mutableState.value.busy || mutableState.value.recordingActive) return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在拍摄 RAW")
            try {
                val capabilities = mutableState.value.capabilities ?: probe.probe()
                val plan = RawCapturePlanner.plan(
                    capabilities,
                    mutableState.value.settings.dualCaptureEnabled,
                ) ?: throw CaptureFailure("本机后置相机没有声明 RAW 输出", recoverable = true)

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
                    lastSaved = if (saved.size == 1) {
                        "RAW · $totalKb KB"
                    } else {
                        "RAW ${saved.size} 路 · $totalKb KB"
                    },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: RawCaptureBatchFailure) {
                val reason = error.cause?.message ?: error.message
                mutableState.value = mutableState.value.copy(
                    error = "已保存 ${error.captured.size} 路 RAW；${error.failedTarget.role} 拍摄失败：$reason",
                )
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(error = error.message ?: "RAW 拍摄失败")
            } finally {
                mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
                // RAW 会独占会话，拍完重新绑定取景。
                openSession()
            }
        }
    }

    // ------------------------------------------------------------------ 手动参数

    fun toggleManual() {
        if (mutableState.value.recordingActive) return
        val open = !mutableState.value.manualOpen
        val ranges = if (open) controller.manualRanges() else mutableState.value.manualRanges
        mutableState.value = mutableState.value.copy(manualOpen = open, manualRanges = ranges)
    }

    fun setManualEnabled(enabled: Boolean) {
        if (mutableState.value.recordingActive) return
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
        if (mutableState.value.recordingActive) return
        val ranges = mutableState.value.manualRanges ?: return
        val iso = (ranges.isoMin + (ranges.isoMax - ranges.isoMin) * position.coerceIn(0f, 1f)).toInt()
        applyManual(mutableState.value.manual.copy(iso = iso))
    }

    fun setShutterPosition(position: Float) {
        if (mutableState.value.recordingActive) return
        val ranges = mutableState.value.manualRanges ?: return
        val nanos = com.ultracam.app.core.camera.ManualController.shutterFor(position, ranges)
        applyManual(mutableState.value.manual.copy(shutterNanos = nanos))
    }

    fun setFocusPosition(position: Float) {
        if (mutableState.value.recordingActive) return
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
        if (thumbnailJob?.isActive == true) return
        val style = mutableState.value.style
        val entries = StyleStripEntries.build(styleRepository)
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
            // 缩略图不主动回收：风格条可能正在绘制上一帧。
            mutableState.value = mutableState.value.copy(
                thumbnails = thumbnails,
                styleEntries = entries,
                selectedEntryId = StyleStripEntries.entryIdOf(style),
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
        if (mutableState.value.recordingActive) return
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
