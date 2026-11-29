package com.ultracam.app.feature.capture

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilities
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraPreviewHost
import com.ultracam.app.core.camera.CaptureFailure
import com.ultracam.app.core.camera.CaptureHint
import com.ultracam.app.core.camera.CaptureMode
import com.ultracam.app.core.camera.CaptureModeNegotiator
import com.ultracam.app.core.camera.ConcurrentPair
import com.ultracam.app.core.camera.FlashSetting
import com.ultracam.app.core.camera.LensRole
import com.ultracam.app.core.camera.Negotiation
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RawCapturePair
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.camera.Shot
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.render.JpegIo
import com.ultracam.app.core.render.RenderOutput
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.SettingsSnapshot
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.core.style.StyleRasterizer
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
    val negotiation: Negotiation? = null,
    val mode: CaptureMode = CaptureMode.SINGLE_BACK,
    val style: StyleParams = StyleParams(),
    val layout: CompositeLayout = CompositeLayout.DEFAULT,
    val flash: FlashSetting = FlashSetting.OFF,
    val videoMode: Boolean = false,
    val recording: Boolean = false,
    val recordingSeconds: Int = 0,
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
    val canShoot: Boolean get() = !busy && hint != CaptureHint.NO_CAMERA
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
) : ViewModel() {

    private val mutableState = MutableStateFlow(CaptureUiState(settings = settings.snapshot.value))
    val state: StateFlow<CaptureUiState> = mutableState.asStateFlow()

    private var host: CameraPreviewHost? = null
    private var owner: androidx.lifecycle.LifecycleOwner? = null
    private var sequentialPrimary: Shot? = null
    private var recordingJob: Job? = null
    private var thumbnailJob: Job? = null
    private var ultraHdrActive = false

    init {
        viewModelScope.launch {
            settings.snapshot.collect { snapshot ->
                mutableState.value = mutableState.value.copy(settings = snapshot)
            }
        }
        viewModelScope.launch {
            val capabilities = probe.probe()
            val negotiation = CaptureModeNegotiator.negotiate(
                capabilities,
                mutableState.value.settings.dualCaptureEnabled,
            )
            mutableState.value = mutableState.value.copy(
                capabilities = capabilities,
                negotiation = negotiation,
                mode = negotiation.mode,
                hint = negotiation.hint,
                styleEntries = StyleStripEntries.build(styleRepository),
                selectedEntryId = StyleStripEntries.entryIdOf(mutableState.value.style),
            )
            // 探测完成时如果页面已经挂上取景，立刻开会话。
            if (host != null && owner != null) {
                openSession()
            }
        }
    }

    fun attach(host: CameraPreviewHost, owner: androidx.lifecycle.LifecycleOwner) {
        this.host = host
        this.owner = owner
        openSession()
    }

    fun detach() {
        host = null
        owner = null
        recordingJob?.cancel()
        viewModelScope.launch { controller.release() }
    }

    private fun openSession() {
        val host = host ?: return
        val owner = owner ?: return
        val capabilities = mutableState.value.capabilities ?: return
        val negotiation = mutableState.value.negotiation ?: return
        val layout = mutableState.value.layout
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在打开相机")
            ultraHdrActive = mutableState.value.settings.ultraHdrPreferred &&
                capabilities.supportsUltraHdr &&
                negotiation.mode == CaptureMode.SINGLE_BACK
            val actual = try {
                if (mutableState.value.videoMode) {
                    val composited = controller.openVideo(owner, host, capabilities.concurrentPair, layout)
                    if (composited) CaptureMode.CONCURRENT else CaptureMode.SINGLE_BACK
                } else {
                    val ultraHdr = mutableState.value.settings.ultraHdrPreferred &&
                        capabilities.supportsUltraHdr &&
                        negotiation.mode == CaptureMode.SINGLE_BACK
                    controller.openPhoto(
                        owner,
                        host,
                        negotiation.mode,
                        capabilities.concurrentPair,
                        layout,
                        ultraHdr,
                    )
                }
            } catch (error: CaptureFailure) {
                onSessionFailure(error, capabilities, negotiation)
                return@launch
            }
            controller.activeCamera?.let { camera -> watchdog.watch(camera, ::onDegrade) }
            mutableState.value = mutableState.value.copy(
                mode = actual,
                hint = hintFor(actual, capabilities),
                busy = false,
                busyMessage = null,
            )
            refreshThumbnails()
        }
    }

    private fun onSessionFailure(
        error: CaptureFailure,
        capabilities: CameraCapabilities,
        negotiation: Negotiation,
    ) {
        // 并发绑定失败是可恢复的：直接落到顺序拍摄，并说明原因。
        if (negotiation.mode == CaptureMode.CONCURRENT && capabilities.hasFront) {
            val fallback = negotiation.copy(mode = CaptureMode.SEQUENTIAL, hint = CaptureHint.SEQUENTIAL)
            mutableState.value = mutableState.value.copy(
                negotiation = fallback,
                mode = CaptureMode.SEQUENTIAL,
                hint = CaptureHint.SEQUENTIAL,
                degradeNote = "双摄并发被系统拒绝，已切换到顺序拍摄",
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

    private fun onDegrade(reason: com.ultracam.app.core.camera.DegradeReason) {
        val capabilities = mutableState.value.capabilities ?: return
        if (!capabilities.hasFront) return
        val note = when (reason) {
            com.ultracam.app.core.camera.DegradeReason.CAMERA_DEVICE_ERROR -> "相机设备报错，已切换到顺序拍摄"
            com.ultracam.app.core.camera.DegradeReason.PROVIDER_RESTART -> "相机会话被系统重启，已切换到顺序拍摄"
            com.ultracam.app.core.camera.DegradeReason.BIND_FAILED -> "相机被占用，已切换到顺序拍摄"
            com.ultracam.app.core.camera.DegradeReason.FRAME_STALL -> "取景卡住，已切换到顺序拍摄"
        }
        mutableState.value = mutableState.value.copy(
            mode = CaptureMode.SEQUENTIAL,
            hint = CaptureHint.SEQUENTIAL,
            degradeNote = note,
        )
        openSession()
    }

    fun setLayout(layout: CompositeLayout) {
        mutableState.value = mutableState.value.copy(layout = layout)
        if (mutableState.value.recording) {
            viewModelScope.launch { controller.updateComposition(layout) }
        }
        refreshThumbnails()
    }

    fun setPreset(entryId: String) {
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
        val style = transform(mutableState.value.style).sanitized()
        mutableState.value = mutableState.value.copy(
            style = style,
            selectedEntryId = StyleStripEntries.entryIdOf(style),
        )
        refreshThumbnails()
    }

    fun toggleMirrorPrimary() {
        setLayout(mutableState.value.layout.copy(primaryIsBack = !mutableState.value.layout.primaryIsBack))
        openSession()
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
        if (mutableState.value.videoMode == video) return
        mutableState.value = mutableState.value.copy(videoMode = video)
        openSession()
    }

    fun setDualEnabled(enabled: Boolean) {
        settings.update { it.copy(dualCaptureEnabled = enabled) }
        val capabilities = mutableState.value.capabilities ?: return
        val negotiation = CaptureModeNegotiator.negotiate(capabilities, enabled)
        mutableState.value = mutableState.value.copy(negotiation = negotiation)
        openSession()
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null)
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
                    CaptureMode.CONCURRENT -> {
                        val pair = controller.captureBoth(mutableState.value.flash)
                        finishCapture(pair)
                    }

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
                        if (ultraHdrActive) {
                            persistDirect(shot)
                            return@launch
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
                        persist(output, shot.jpeg, null)
                    }
                }
            } catch (error: CaptureFailure) {
                mutableState.value = mutableState.value.copy(error = error.message)
            } finally {
                mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
            }
        }
    }

    fun requestFlip() {
        val owner = owner ?: return
        val host = host ?: return
        if (mutableState.value.sequentialStage != SequentialStage.AWAITING_FLIP) return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在切换前置")
            val target = if (mutableState.value.layout.primaryIsBack) LensRole.FRONT else LensRole.BACK
            try {
                controller.bindLens(owner, host, target)
                mutableState.value = mutableState.value.copy(
                    sequentialStage = SequentialStage.AWAITING_SECOND_SHUTTER,
                    busy = false,
                    busyMessage = null,
                )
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
            try {
                val secondary = controller.captureOne(mutableState.value.flash)
                mutableState.value = mutableState.value.copy(busyMessage = "正在合成")
                // 顺序拍摄里先拍的那张就是主画面（布局决定先拍后置还是前置）。
                val pair = RawCapturePair(primary, secondary, System.currentTimeMillis())
                val output = pipeline.render(
                    pair,
                    mutableState.value.layout,
                    mutableState.value.style,
                    mutableState.value.settings.mirrorFront,
                    watermarkText(),
                )
                persist(output, primary.jpeg, secondary.jpeg)
            } catch (error: CaptureFailure) {
                mutableState.value = mutableState.value.copy(error = error.message)
            } finally {
                sequentialPrimary = null
                mutableState.value = mutableState.value.copy(
                    busy = false,
                    busyMessage = null,
                    sequentialStage = SequentialStage.IDLE,
                )
                val owner = owner
                val host = host
                if (owner != null && host != null) {
                    val back = mutableState.value.layout.primaryIsBack
                    controller.bindLens(owner, host, if (back) LensRole.BACK else LensRole.FRONT)
                }
            }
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
        persist(output, pair.primary.jpeg, pair.secondary?.jpeg)
    }

    /** HDR 原片直存：不做调色，保留相机写入的增益图。 */
    private suspend fun persistDirect(shot: Shot) {
        val captureId = storage.newCaptureId()
        val sidecar = com.ultracam.app.core.gallery.CaptureSidecar(
            capturedAtMillis = System.currentTimeMillis(),
            style = StyleParams.NEUTRAL,
            layout = mutableState.value.layout,
            width = shot.size.width,
            height = shot.size.height,
            hasSecondary = false,
            lensLabel = "back",
        )
        if (mutableState.value.settings.keepOriginals) {
            withContext(Dispatchers.IO) {
                storage.saveOriginals(captureId, shot.jpeg, null)
                storage.saveSidecar(captureId, sidecar)
            }
        }
        gallery.savePhoto(shot.jpeg, captureId, sidecar)
        mutableState.value = mutableState.value.copy(
            lastSaved = "HDR · ${shot.size.width} × ${shot.size.height}",
        )
    }

    private suspend fun persist(output: RenderOutput, primaryJpeg: ByteArray, secondaryJpeg: ByteArray?) {
        val captureId = storage.newCaptureId()
        if (mutableState.value.settings.keepOriginals) {
            withContext(Dispatchers.IO) {
                storage.saveOriginals(captureId, primaryJpeg, secondaryJpeg)
                storage.saveSidecar(captureId, output.sidecar)
            }
        }
        gallery.savePhoto(output.jpeg, captureId, output.sidecar)
        if (mutableState.value.settings.exportHeif) {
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
        mutableState.value = mutableState.value.copy(lastSaved = "${output.width} × ${output.height}")
    }

    // ------------------------------------------------------------------ 录制

    private fun toggleRecording() {
        if (mutableState.value.recording) {
            viewModelScope.launch {
                mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在结束录制")
                try {
                    val uri = controller.stopRecording()
                    mutableState.value = mutableState.value.copy(
                        recording = false,
                        recordingSeconds = 0,
                        lastSaved = uri.lastPathSegment?.let { "已保存到相册" },
                    )
                } catch (error: CaptureFailure) {
                    mutableState.value = mutableState.value.copy(recording = false, error = error.message)
                } finally {
                    mutableState.value = mutableState.value.copy(busy = false, busyMessage = null)
                }
            }
            return
        }
        viewModelScope.launch {
            try {
                controller.startRecording()
                mutableState.value = mutableState.value.copy(recording = true, recordingSeconds = 0)
                recordingJob = viewModelScope.launch {
                    while (true) {
                        kotlinx.coroutines.delay(1_000)
                        val current = mutableState.value
                        if (!current.recording) break
                        mutableState.value = current.copy(recordingSeconds = current.recordingSeconds + 1)
                    }
                }
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(error = error.message ?: "开始录制失败")
            }
        }
    }

    // ------------------------------------------------------------------ RAW

    fun captureRaw() {
        if (mutableState.value.busy) return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(busy = true, busyMessage = "正在拍摄 RAW")
            try {
                val dng = rawCapturer.captureDng()
                val captureId = storage.newCaptureId()
                gallery.saveRaw(dng, captureId)
                mutableState.value = mutableState.value.copy(lastSaved = "RAW · ${dng.size / 1024} KB")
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
        val open = !mutableState.value.manualOpen
        val ranges = if (open) controller.manualRanges() else mutableState.value.manualRanges
        mutableState.value = mutableState.value.copy(manualOpen = open, manualRanges = ranges)
    }

    fun setManualEnabled(enabled: Boolean) {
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
        val ranges = mutableState.value.manualRanges ?: return
        val iso = (ranges.isoMin + (ranges.isoMax - ranges.isoMin) * position.coerceIn(0f, 1f)).toInt()
        applyManual(mutableState.value.manual.copy(iso = iso))
    }

    fun setShutterPosition(position: Float) {
        val ranges = mutableState.value.manualRanges ?: return
        val nanos = com.ultracam.app.core.camera.ManualController.shutterFor(position, ranges)
        applyManual(mutableState.value.manual.copy(shutterNanos = nanos))
    }

    fun setFocusPosition(position: Float) {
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
            mutableState.value.thumbnails.values.forEach { it.recycle() }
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

    private fun hintFor(mode: CaptureMode, capabilities: CameraCapabilities): CaptureHint = when {
        !capabilities.hasBack && !capabilities.hasFront -> CaptureHint.NO_CAMERA
        mode == CaptureMode.CONCURRENT -> CaptureHint.DUAL_READY
        mode == CaptureMode.SEQUENTIAL -> CaptureHint.SEQUENTIAL
        else -> CaptureHint.SINGLE_ONLY
    }

    fun setLayoutPreset(preset: LayoutPreset) {
        setLayout(mutableState.value.layout.copy(preset = preset))
    }

    fun swapPrimary() {
        toggleMirrorPrimary()
    }

    fun currentPair(): ConcurrentPair? = mutableState.value.capabilities?.concurrentPair

    override fun onCleared() {
        super.onCleared()
        watchdog.stop()
        mutableState.value.thumbnails.values.forEach { it.recycle() }
    }

    companion object {
        private const val THUMBNAIL_SIZE = 96
    }
}
