package com.ultracam.app.feature.capture

import android.Manifest
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.camera.CameraPreviewHost
import com.ultracam.app.core.camera.FlashSetting
import com.ultracam.app.core.camera.PreviewSlot
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.PipCorner
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.render.PreviewGrade
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.ui.components.CircleButton
import com.ultracam.app.ui.components.Glyph
import com.ultracam.app.ui.components.GlyphIcon
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Led
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.SegmentedRow
import com.ultracam.app.ui.components.ShutterButton
import com.ultracam.app.ui.components.SliderRow
import com.ultracam.app.ui.components.StyleStrip
import com.ultracam.app.ui.components.minimumTouchTarget
import com.ultracam.app.ui.usesChineseResources
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import kotlin.math.roundToInt

/**
 * 三个取景槽的持有者。视图由它自己创建，Compose 只负责把实例挂进布局，
 * 这样「先绑定会话、下一帧才显示」的顺序不会踩到空槽。
 */
class PreviewHost(private val hostContext: android.content.Context) : CameraPreviewHost {
    private val slots = mutableMapOf<PreviewSlot, PreviewView>()

    override fun previewView(slot: PreviewSlot): PreviewView = slots.getOrPut(slot) {
        PreviewView(hostContext).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
}

internal fun recordingPermissionName(request: RecordingPermissionRequest): String = when (request) {
    RecordingPermissionRequest.MICROPHONE -> Manifest.permission.RECORD_AUDIO
    RecordingPermissionRequest.NOTIFICATIONS -> Manifest.permission.POST_NOTIFICATIONS
}

internal enum class FlashA11yState { AUTO, ON, OFF }

internal fun flashA11yState(setting: FlashSetting): FlashA11yState = when (setting) {
    FlashSetting.AUTO -> FlashA11yState.AUTO
    FlashSetting.ON -> FlashA11yState.ON
    FlashSetting.OFF -> FlashA11yState.OFF
}

internal enum class ToolsA11yState { COLLAPSED, EXPANDED, MANUAL_SELECTED, LAYOUT_SELECTED }

internal fun toolsA11yState(panel: CaptureToolPanel): ToolsA11yState = when (panel) {
    CaptureToolPanel.CLOSED -> ToolsA11yState.COLLAPSED
    CaptureToolPanel.ROOT -> ToolsA11yState.EXPANDED
    CaptureToolPanel.MANUAL -> ToolsA11yState.MANUAL_SELECTED
    CaptureToolPanel.LAYOUT -> ToolsA11yState.LAYOUT_SELECTED
}

internal fun consumeAndLaunchRecordingPermission(
    event: RecordingPermissionLaunchEvent,
    consume: (Long) -> RecordingPermissionRequest?,
    launch: (RecordingPermissionRequest, String) -> Unit,
) {
    val request = consume(event.id) ?: return
    launch(request, recordingPermissionName(request))
}

@Composable
fun CaptureRoute(
    viewModel: CaptureViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val host = remember(context) { PreviewHost(context) }
    val owner = LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(viewModel, owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            viewModel.refreshStyleEntries()
        }
    }
    val microphoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.onMicrophonePermissionResult() }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.onNotificationPermissionResult() }

    androidx.compose.runtime.LaunchedEffect(state.recordingPermissionLaunch?.id) {
        state.recordingPermissionLaunch?.let { event ->
            consumeAndLaunchRecordingPermission(
                event = event,
                consume = viewModel::consumeRecordingPermissionLaunch,
            ) { request, permission ->
                when (request) {
                    RecordingPermissionRequest.MICROPHONE -> microphoneLauncher.launch(permission)
                    RecordingPermissionRequest.NOTIFICATIONS -> notificationLauncher.launch(permission)
                }
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(host, owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> viewModel.attach(host, owner)
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> viewModel.detach(host, owner)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); viewModel.detach(host, owner) }
    }
    androidx.compose.runtime.LaunchedEffect(state.savedNote, state.recordingSaved) {
        if (state.savedNote != null || state.recordingSaved) {
            kotlinx.coroutines.delay(1_800)
            viewModel.clearSaved()
        }
    }

    // 取景 look 只消费 ViewModel 预加载进状态的有界 LUT；组合期不读盘。
    val look: StyleLook = remember(state.style, state.loadedLuts) {
        livePreviewLook(state)
    }

    CaptureContent(
        state = state,
        host = host,
        look = look,
        onShutter = viewModel::shutter,
        onFlip = viewModel::requestFlip,
        onPreset = { preset -> viewModel.setPreset(preset.id) },
        onVisibleStyleEntries = viewModel::onVisibleStyleEntries,
        onLayoutPreset = viewModel::setLayoutPreset,
        onLayoutChange = viewModel::setLayout,
        onFlash = viewModel::cycleFlash,
        onSwap = viewModel::swapPrimary,
        onVideoMode = viewModel::setVideoMode,
        onRaw = viewModel::captureRawFromTools,
        onOpenGallery = onOpenGallery,
        onOpenSettings = onOpenSettings,
        onDismissError = viewModel::clearError,
        onDismissNote = viewModel::clearDegradeNote,
        onRetry = viewModel::retryAfterError,
        onToggleManual = viewModel::toggleManual,
        onManualEnabled = viewModel::setManualEnabled,
        onManualIso = viewModel::setIsoPosition,
        onManualShutter = viewModel::setShutterPosition,
        onManualFocus = viewModel::setFocusPosition,
        onToggleTools = viewModel::toggleTools,
        onOpenManualTools = viewModel::openManualTools,
        onOpenLayoutTools = viewModel::openLayoutTools,
    )
}

/** 忙碌或录制中把冲突入口标记为 disabled，并在回调入口再挡一层，避免误触重绑会话。 */
private fun Modifier.gated(enabled: Boolean, tag: String): Modifier = this
    .testTag(tag)
    .then(if (enabled) Modifier else Modifier.semantics { disabled() })

internal data class RawPartialMessageResource(
    val resourceId: Int,
    val role: LensRole? = null,
    val savedCount: Int = 0,
)

internal fun captureErrorResourceId(error: CaptureError): Int? = when (error.kind) {
    CaptureErrorKind.CAMERA_RELEASE_TIMEOUT -> R.string.capture_error_camera_release_timeout
    else -> null
}

/** Ordered resource projection for a RAW batch containing capture and persistence failures. */
internal fun rawPartialMessageResources(error: CaptureError): List<RawPartialMessageResource> = buildList {
    if (error.rawSequentialFallback) {
        add(RawPartialMessageResource(R.string.capture_raw_fallback_saved_count, savedCount = error.rawSavedCount))
    }
    error.originalIssues.forEach { (role, issue) ->
        add(RawPartialMessageResource(
            resourceId = when (issue) {
                OriginalIssue.MISSING -> R.string.capture_original_missing
                OriginalIssue.NO_GAIN_MAP -> R.string.capture_original_no_gain_map
                OriginalIssue.INSPECT_FAILED -> R.string.capture_original_inspect_failed
                OriginalIssue.SAVE_FAILED -> R.string.capture_original_save_failed
            },
            role = role,
        ))
    }
    add(RawPartialMessageResource(
        resourceId = R.string.capture_error_raw_partial,
        role = error.rawRole,
        savedCount = error.rawSavedCount,
    ))
}

/**
 * 无状态的拍摄页外壳：公开给仪器测试用可控 [CaptureUiState] 验证界面契约。
 * 所有会重绑相机的入口都由 `CaptureUiState.actionEnabled` 统一门控。
 */
@Composable
fun CaptureContent(
    state: CaptureUiState,
    host: PreviewHost,
    look: StyleLook,
    onShutter: () -> Unit,
    onFlip: () -> Unit,
    onPreset: (com.ultracam.app.core.model.StylePreset) -> Unit,
    onLayoutPreset: (LayoutPreset) -> Unit,
    onLayoutChange: (CompositeLayout) -> Unit,
    onFlash: () -> Unit,
    onSwap: () -> Unit,
    onVideoMode: (Boolean) -> Unit,
    onRaw: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    onDismissNote: () -> Unit,
    onRetry: () -> Unit,
    onToggleManual: () -> Unit,
    onManualEnabled: (Boolean) -> Unit,
    onManualIso: (Float) -> Unit,
    onManualShutter: (Float) -> Unit,
    onManualFocus: (Float) -> Unit,
    onVisibleStyleEntries: ((List<String>) -> Unit)? = null,
    onToggleTools: () -> Unit = {},
    onOpenManualTools: () -> Unit = {},
    onOpenLayoutTools: () -> Unit = {},
) {
    val enabled = state.actionEnabled
    CaptureContentFrame(
        state = state,
        previewContent = {
            if (state.videoMode) {
                VideoPreview(
                    state = state,
                    host = host,
                    look = look,
                    enabled = enabled,
                    onLayoutCommit = onLayoutChange,
                )
            } else {
                PhotoPreview(
                    state = state,
                    host = host,
                    look = look,
                    onLayoutCommit = onLayoutChange,
                )
            }
        },
        onShutter = onShutter,
        onFlip = onFlip,
        onPreset = onPreset,
        onVisibleStyleEntries = onVisibleStyleEntries,
        onLayoutPreset = onLayoutPreset,
        onLayoutChange = onLayoutChange,
        onFlash = onFlash,
        onSwap = onSwap,
        onVideoMode = onVideoMode,
        onRaw = onRaw,
        onOpenGallery = onOpenGallery,
        onOpenSettings = onOpenSettings,
        onDismissError = onDismissError,
        onDismissNote = onDismissNote,
        onRetry = onRetry,
        onToggleManual = onToggleManual,
        onManualEnabled = onManualEnabled,
        onManualIso = onManualIso,
        onManualShutter = onManualShutter,
        onManualFocus = onManualFocus,
        onToggleTools = onToggleTools,
        onOpenManualTools = onOpenManualTools,
        onOpenLayoutTools = onOpenLayoutTools,
    )
}

/**
 * 拍摄页外壳的布局部分。预览槽由调用方提供：生产用 CameraX 视图，
 * 截图预览用同色占位，避免把测试分支塞进生产 [CaptureContent] 的 host 参数。
 */
@Composable
internal fun CaptureContentFrame(
    state: CaptureUiState,
    previewContent: @Composable () -> Unit,
    onShutter: () -> Unit,
    onFlip: () -> Unit,
    onPreset: (com.ultracam.app.core.model.StylePreset) -> Unit,
    onLayoutPreset: (LayoutPreset) -> Unit,
    onLayoutChange: (CompositeLayout) -> Unit,
    onFlash: () -> Unit,
    onSwap: () -> Unit,
    onVideoMode: (Boolean) -> Unit,
    onRaw: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    onDismissNote: () -> Unit,
    onRetry: () -> Unit,
    onToggleManual: () -> Unit,
    onManualEnabled: (Boolean) -> Unit,
    onManualIso: (Float) -> Unit,
    onManualShutter: (Float) -> Unit,
    onManualFocus: (Float) -> Unit,
    onVisibleStyleEntries: ((List<String>) -> Unit)? = null,
    onToggleTools: () -> Unit = {},
    onOpenManualTools: () -> Unit = {},
    onOpenLayoutTools: () -> Unit = {},
) {
    val enabled = state.actionEnabled
    val chinese = usesChineseResources(LocalConfiguration.current.locales[0].language)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface),
    ) {
        CaptureTopBar(
            state = state,
            enabled = enabled,
            onFlash = onFlash,
            onOpenSettings = onOpenSettings,
        )

        Box(modifier = Modifier.weight(1f)) {
            previewContent()
            if (state.settings.gridEnabled) {
                GridOverlay()
            }
            if (state.sequentialStage == SequentialStage.AWAITING_FLIP) {
                FlipPrompt(enabled = enabled, onFlip = onFlip)
            }
            state.busyReason?.let { reason ->
                BusyOverlay(busyLabel(reason))
            }
        }

        StatusLine(
            state = state,
            onDismissError = onDismissError,
            onDismissNote = onDismissNote,
            onRetry = onRetry,
        )
        Hairline()
        StyleStrip(
            presets = state.styleEntries,
            selectedId = state.selectedEntryId,
            chinese = chinese,
            onSelect = { preset -> if (enabled) onPreset(preset) },
            thumbnails = state.thumbnails,
            onVisibleEntries = onVisibleStyleEntries,
            enabled = enabled,
            modifier = Modifier
                .padding(vertical = Qz.Space.xs)
                .testTag("capture_style_strip"),
        )
        if (state.toolPanel != CaptureToolPanel.CLOSED && state.rebindEnabled) {
            CaptureToolsLayer(
                state = state,
                onOpenManual = onOpenManualTools,
                onOpenLayout = onOpenLayoutTools,
                onRaw = onRaw,
                onLayoutPreset = onLayoutPreset,
                onSwap = onSwap,
                onManualEnabled = onManualEnabled,
                onManualIso = onManualIso,
                onManualShutter = onManualShutter,
                onManualFocus = onManualFocus,
            )
        }
        BottomControls(
            state = state,
            onShutter = onShutter,
            onVideoMode = onVideoMode,
            onOpenGallery = onOpenGallery,
            onToggleTools = onToggleTools,
        )
    }
}

@Composable
private fun CaptureTopBar(
    state: CaptureUiState,
    enabled: Boolean,
    onFlash: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        CircleButton(
            onClick = { if (enabled) onFlash() },
            label = stringResource(R.string.action_flash),
            size = 38,
            stateDescription = stringResource(when (flashA11yState(state.flash)) {
                FlashA11yState.AUTO -> R.string.a11y_state_auto
                FlashA11yState.ON -> R.string.a11y_state_on
                FlashA11yState.OFF -> R.string.a11y_state_off
            }),
            enabled = enabled,
            modifier = Modifier.testTag("capture_flash"),
        ) {
            GlyphIcon(
                Glyph.FLASH,
                color = if (state.flash == FlashSetting.OFF) Qz.contentSupporting else Qz.statusAutomatic,
            )
        }
        CircleButton(
            onClick = onOpenSettings,
            label = stringResource(R.string.action_settings),
            size = 38,
            modifier = Modifier.testTag("capture_settings"),
        ) {
            GlyphIcon(Glyph.SETTINGS, color = Qz.contentSupporting)
        }
    }
}

@Composable
private fun StatusLine(
    state: CaptureUiState,
    onDismissError: () -> Unit,
    onDismissNote: () -> Unit,
    onRetry: () -> Unit,
) {
    val error = state.error
    val degradeNote = state.degradeNote
    val hdrNote = state.hdrNote
    val message: String? = when {
        error != null -> captureErrorText(error)
        degradeNote != null -> degradeText(degradeNote, state.mode)
        hdrNote != null -> hdrNoticeText(hdrNote)
        else -> null
    }
    val hint = state.hint.takeUnless { it == CaptureHint.DUAL_READY }?.let { hintText(it) }
    val recordingStatus = recordingStatusLabel(state.recording.phase)
    val savedNote = state.savedNote
    if (
        hint == null && recordingStatus == null &&
        !(state.recordingActive && !state.recordingWithAudio) &&
        savedNote == null && !state.recordingSaved && message == null
    ) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
    ) {
        hint?.let {
            Mono(
                text = it,
                color = Qz.statusNeedsHuman,
                size = Qz.TypeScale.mono,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("capture_hint"),
            )
        }
        recordingStatus?.let { status ->
            Mono(
                text = status,
                color = Qz.statusNeedsHuman,
                size = Qz.TypeScale.mono,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("capture_recording_status"),
            )
        }
        if (state.recordingActive && !state.recordingWithAudio) {
            Mono(
                text = stringResource(R.string.capture_silent),
                color = Qz.statusNeedsHuman,
                size = Qz.TypeScale.mono,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.testTag("capture_silent"),
            )
        }
        val savedText = savedNote?.let { savedNoteText(it) } ?: ""
        if (savedNote != null || state.recordingSaved) {
            Mono(
                text = if (state.recordingSaved) {
                    stringResource(R.string.capture_saved_to_gallery)
                } else {
                    stringResource(R.string.capture_saved) + " · " + savedText
                },
                color = Qz.statusAutomatic,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.testTag("capture_saved"),
            )
        }
        if (message != null) {
            Text(
                text = message,
                color = Qz.statusNeedsHuman,
                style = UltraCamTypography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Qz.Space.xxs)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("capture_error_message"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("capture_status_actions"),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (error != null) {
                    Mono(
                        text = stringResource(R.string.action_retry),
                        color = Qz.statusAutomatic,
                        modifier = Modifier
                            .minimumTouchTarget()
                            .clickable(enabled = !state.busy, role = Role.Button) { onRetry() }
                            .padding(horizontal = Qz.Space.xs)
                            .testTag("capture_error_action"),
                    )
                }
                Mono(
                    text = stringResource(R.string.action_dismiss),
                    color = Qz.contentSecondary,
                    modifier = Modifier
                        .minimumTouchTarget()
                        .clickable(role = Role.Button) {
                            if (error != null) onDismissError() else onDismissNote()
                        }
                        .testTag("capture_error_dismiss"),
                )
            }
        }
    }
}

@Composable
private fun recordingStatusLabel(phase: RecordingPhase): String? = when (phase) {
    RecordingPhase.STARTING -> stringResource(R.string.capture_recording_starting)
    RecordingPhase.RECORDING -> stringResource(R.string.capture_recording_active)
    RecordingPhase.FINALIZING -> stringResource(R.string.capture_recording_saving)
    RecordingPhase.IDLE, RecordingPhase.SAVED, RecordingPhase.FAILED -> null
}

@Composable
private fun hintText(hint: CaptureHint): String = stringResource(
    when (hint) {
        CaptureHint.DUAL_READY -> R.string.hint_dual_ready
        CaptureHint.SEQUENTIAL -> R.string.hint_sequential
        CaptureHint.SINGLE_ONLY -> R.string.hint_single_only
        CaptureHint.NO_CAMERA -> R.string.hint_no_camera
    },
)

@Composable
private fun CaptureToolsLayer(
    state: CaptureUiState,
    onOpenManual: () -> Unit,
    onOpenLayout: () -> Unit,
    onRaw: () -> Unit,
    onLayoutPreset: (LayoutPreset) -> Unit,
    onSwap: () -> Unit,
    onManualEnabled: (Boolean) -> Unit,
    onManualIso: (Float) -> Unit,
    onManualShutter: (Float) -> Unit,
    onManualFocus: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_tool_panel"),
    ) {
        Hairline()
        when (state.toolPanel) {
            CaptureToolPanel.ROOT -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Qz.Space.md)
                    .testTag("capture_tool_root"),
                horizontalArrangement = Arrangement.spacedBy(Qz.Space.xs),
            ) {
                ToolAction(
                    label = stringResource(R.string.capture_tool_manual),
                    tag = "capture_tool_manual",
                    enabled = state.rebindEnabled,
                    onClick = onOpenManual,
                    modifier = Modifier.weight(1f),
                )
                ToolAction(
                    label = stringResource(R.string.capture_tool_raw),
                    tag = "capture_tool_raw",
                    enabled = state.rebindEnabled && rawFormatAllowed(state),
                    onClick = onRaw,
                    modifier = Modifier.weight(1f),
                )
                ToolAction(
                    label = stringResource(R.string.action_layout),
                    tag = "capture_tool_layout",
                    enabled = state.rebindEnabled && state.layoutControlsVisible,
                    onClick = onOpenLayout,
                    modifier = Modifier.weight(1f),
                )
            }

            CaptureToolPanel.MANUAL -> ManualPanel(
                state = state,
                enabled = state.rebindEnabled,
                onEnabled = onManualEnabled,
                onIso = onManualIso,
                onShutter = onManualShutter,
                onFocus = onManualFocus,
            )

            CaptureToolPanel.LAYOUT -> LayoutRow(
                layout = state.layout,
                onPreset = onLayoutPreset,
                onSwap = onSwap,
                enabled = state.rebindEnabled && state.layoutControlsVisible,
                swapEnabled = state.rebindEnabled && state.layoutControlsVisible,
            )

            CaptureToolPanel.CLOSED -> Unit
        }
    }
}

@Composable
private fun ToolAction(
    label: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = Qz.controlMinimum)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (!enabled) disabled()
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Mono(
            text = label,
            color = if (enabled) Qz.contentBody else Qz.contentDisabled,
            size = Qz.TypeScale.monoLarge,
        )
    }
}

@Composable
private fun ManualPanel(
    state: CaptureUiState,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    onIso: (Float) -> Unit,
    onShutter: (Float) -> Unit,
    onFocus: (Float) -> Unit,
) {
    fun Modifier.manualGate(tag: String): Modifier = this
        .gated(enabled, tag)
        .alpha(if (enabled) 1f else 0.45f)
    val ranges = state.manualRanges
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs)
            .testTag("capture_manual_panel"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Mono(
                text = stringResource(R.string.manual_title),
                color = if (state.manual.enabled) Qz.statusNeedsHuman else Qz.contentSecondary,
                size = Qz.TypeScale.monoLarge,
            )
            Spacer(Modifier.weight(1f))
            SegmentedRow(
                options = listOf(stringResource(R.string.manual_auto), stringResource(R.string.manual_on)),
                selectedIndex = if (state.manual.enabled) 1 else 0,
                onSelect = { index -> if (enabled) onEnabled(index == 1) },
                enabled = enabled,
                modifier = Modifier
                    .testTag("capture_manual_segmented")
                    .alpha(if (enabled) 1f else 0.45f),
            )
        }
        if (ranges == null || !ranges.supported) {
            Text(
                text = stringResource(R.string.manual_unsupported),
                color = Qz.contentSecondary,
                style = UltraCamTypography.bodyMedium,
                modifier = Modifier.padding(top = Qz.Space.xs),
            )
            return@Column
        }
        if (!state.manual.enabled) {
            Text(
                text = stringResource(R.string.manual_hint),
                color = Qz.contentSecondary,
                style = UltraCamTypography.bodyMedium,
                modifier = Modifier.padding(top = Qz.Space.xs),
            )
            return@Column
        }
        val isoPosition = if (ranges.isoMax > ranges.isoMin) {
            (state.manual.iso - ranges.isoMin).toFloat() / (ranges.isoMax - ranges.isoMin)
        } else {
            0f
        }
        SliderRow(
            label = stringResource(R.string.manual_iso),
            value = isoPosition,
            formatted = state.manual.iso.toString(),
            onValueChange = { value -> if (enabled) onIso(value) },
            modifier = Modifier.manualGate("capture_manual_iso"),
            enabled = enabled,
        )
        SliderRow(
            label = stringResource(R.string.manual_shutter),
            value = com.ultracam.app.core.camera.ManualController.positionForShutter(
                state.manual.shutterNanos,
                ranges,
            ),
            formatted = com.ultracam.app.core.camera.ManualController.formatShutter(
                state.manual.shutterNanos,
            ),
            onValueChange = { value -> if (enabled) onShutter(value) },
            modifier = Modifier.manualGate("capture_manual_shutter"),
            enabled = enabled,
        )
        if (ranges.focusMaxDiopters > 0f) {
            SliderRow(
                label = stringResource(R.string.manual_focus),
                value = 1f - (state.manual.focusDiopters / ranges.focusMaxDiopters).coerceIn(0f, 1f),
                formatted = if (state.manual.focusDiopters <= 0.01f) {
                    stringResource(R.string.manual_focus_infinity)
                } else {
                    "%.2f".format(state.manual.focusDiopters)
                },
                onValueChange = { value -> if (enabled) onFocus(value) },
                modifier = Modifier.manualGate("capture_manual_focus"),
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun LayoutRow(
    layout: CompositeLayout,
    onPreset: (LayoutPreset) -> Unit,
    onSwap: () -> Unit,
    enabled: Boolean,
    swapEnabled: Boolean,
) {
    val labels = listOf(
        stringResource(R.string.layout_pip),
        stringResource(R.string.layout_top_bottom),
        stringResource(R.string.layout_left_right),
        stringResource(R.string.layout_blend),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
        verticalArrangement = Arrangement.spacedBy(Qz.Space.xs),
    ) {
        SegmentedRow(
            options = labels,
            selectedIndex = CompositeLayout.PRESET_ORDER.indexOf(layout.preset),
            onSelect = { index -> onPreset(CompositeLayout.PRESET_ORDER[index]) },
            enabled = enabled,
            modifier = Modifier.testTag("capture_layout_row"),
        )
        val swapLabel = stringResource(R.string.action_swap_primary)
        val currentPrimary = stringResource(
            if (layout.primaryIsBack) R.string.capture_primary_back else R.string.capture_primary_front,
        )
        Mono(
            text = currentPrimary,
            color = Qz.contentSecondary,
            modifier = Modifier
                .align(Alignment.End)
                .minimumTouchTarget()
                .clip(RoundedCornerShape(Qz.Radius.xs))
                .clickable(enabled = swapEnabled, role = Role.Button) { onSwap() }
                .semantics {
                    contentDescription = "$swapLabel · $currentPrimary"
                }
                .padding(horizontal = Qz.Space.xs, vertical = Qz.Space.xxs)
                .testTag("capture_swap"),
        )
    }
}

@Composable
private fun BottomControls(
    state: CaptureUiState,
    onShutter: () -> Unit,
    onVideoMode: (Boolean) -> Unit,
    onOpenGallery: () -> Unit,
    onToggleTools: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Qz.Space.md, top = Qz.Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val rebindEnabled = state.rebindEnabled
        SegmentedRow(
            options = listOf(stringResource(R.string.mode_photo), stringResource(R.string.mode_video)),
            selectedIndex = if (state.videoMode) 1 else 0,
            onSelect = { index -> if (rebindEnabled) onVideoMode(index == 1) },
            enabled = rebindEnabled,
            modifier = Modifier.testTag("capture_mode_row"),
        )
        Spacer(Modifier.height(Qz.Space.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Qz.Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LatestGalleryButton(state, onOpenGallery)
            ShutterButton(
                onClick = onShutter,
                label = stringResource(R.string.action_shutter),
                enabled = state.shutterEnabled,
                recording = state.recordingActive,
                modifier = Modifier.testTag("capture_shutter"),
            )
            val toolsLabel = stringResource(R.string.action_tools)
            val toolsState = toolsA11yState(state.toolPanel)
            val toolsStateLabel = when (toolsState) {
                ToolsA11yState.COLLAPSED -> stringResource(R.string.a11y_tools_collapsed)
                ToolsA11yState.EXPANDED -> stringResource(R.string.a11y_tools_expanded)
                ToolsA11yState.MANUAL_SELECTED -> stringResource(
                    R.string.a11y_tools_expanded_selected,
                    stringResource(R.string.capture_tool_manual),
                )
                ToolsA11yState.LAYOUT_SELECTED -> stringResource(
                    R.string.a11y_tools_expanded_selected,
                    stringResource(R.string.action_layout),
                )
            }
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .height(Qz.controlMinimum)
                    .clickable(enabled = rebindEnabled, role = Role.Button, onClick = onToggleTools)
                    .semantics {
                        contentDescription = toolsLabel
                        stateDescription = toolsStateLabel
                        if (!rebindEnabled) disabled()
                    }
                    .testTag("capture_tools"),
                contentAlignment = Alignment.Center,
            ) {
                Mono(
                    text = toolsLabel,
                    color = if (state.toolPanel == CaptureToolPanel.CLOSED) {
                        Qz.contentSupporting
                    } else {
                        Qz.statusAutomatic
                    },
                    size = Qz.TypeScale.mono,
                )
            }
        }
        if (state.recordingActive) {
            Mono(
                text = formatDuration(state.recordingSeconds),
                color = Qz.statusNeedsHuman,
                size = Qz.TypeScale.monoLarge,
                modifier = Modifier
                    .padding(top = Qz.Space.xs)
                    .testTag("capture_timer"),
            )
        }
    }
}

@Composable
private fun LatestGalleryButton(state: CaptureUiState, onOpenGallery: () -> Unit) {
    val thumbnail = state.latestGalleryThumbnail
    val latestName = state.latestGalleryName
    val label = if (thumbnail != null && latestName != null) {
        stringResource(R.string.capture_open_latest, latestName)
    } else {
        stringResource(R.string.capture_open_gallery)
    }
    Box(
        modifier = Modifier
            .minimumTouchTarget()
            .clip(RoundedCornerShape(Qz.Radius.sm))
            .clickable(role = Role.Button, onClick = onOpenGallery)
            .semantics { contentDescription = label }
            .testTag("capture_latest_gallery"),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(Qz.Radius.sm))
                    .border(Qz.Stroke.hair, Qz.structuralControl, RoundedCornerShape(Qz.Radius.sm)),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .border(Qz.Stroke.hair, Qz.structuralControl, RoundedCornerShape(Qz.Radius.sm)),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(Glyph.GALLERY, color = Qz.contentSupporting)
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return "%02d:%02d".format(minutes, rest)
}

/**
 * RAW 按钮只执行单后置相机拍摄（[com.ultracam.app.core.camera.RawCapturer]），
 * 因此只按默认后置是否声明 RAW_SENSOR 门控；并发会话未验证不能禁用可用的单摄 RAW。
 * 录制/忙碌仍由外层 `enabled` 统一门控。
 */
private fun rawFormatAllowed(state: CaptureUiState): Boolean {
    return state.capabilities == null || state.rawPlan != null
}

@Composable
private fun PreviewSlotView(
    host: PreviewHost,
    slot: PreviewSlot,
    modifier: Modifier,
    look: StyleLook,
    alpha: Float = 1f,
) {
    AndroidView(
        modifier = modifier.testTag("capture_preview_${slot.name.lowercase()}"),
        factory = { host.previewView(slot) },
        update = { view ->
            // 叠化预览必须按成片的不透明度显示副画面，而不是假装全屏覆盖。
            view.alpha = alpha
            val matrix = PreviewGrade.colorMatrix(look)
            view.setRenderEffect(
                if (matrix == null) {
                    null
                } else {
                    RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
                },
            )
        },
    )
}

private data class PreviewGeometry(
    val main: Modifier,
    val pip: Modifier,
    val pipAlpha: Float,
)

/**
 * 普通拍照的四种版式预览。
 *
 * 并发会话里主/副两路 PreviewView 始终挂在同一个容器下，只改变尺寸与位置，
 * 因此四种版式都是真实取景，不是贴图；单摄/顺序拍摄仍只显示当前那一路。
 */
@Composable
private fun PhotoPreview(
    state: CaptureUiState,
    host: PreviewHost,
    look: StyleLook,
    onLayoutCommit: (CompositeLayout) -> Unit,
) {
    val layout = state.layout
    val concurrent = state.mode == CaptureMode.CONCURRENT
    val enabled = state.actionEnabled
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .testTag(
                if (concurrent) "capture_preview_${layout.preset.name.lowercase()}" else "capture_preview_single",
            ),
    ) {
        val fullWidth = maxWidth
        val fullHeight = maxHeight
        val density = LocalDensity.current
        var dragOffset by remember(layout.preset) { mutableStateOf(Offset.Zero) }
        var scaleFactor by remember(layout.preset) { mutableFloatStateOf(1f) }
        val geometry = when (layout.preset) {
            LayoutPreset.CORNER_PIP -> {
                val pipWidth = fullWidth * (layout.secondaryScale * scaleFactor)
                val pipHeight = pipWidth * 4f / 3f
                val margin = fullWidth * layout.marginRatio
                val left = layout.corner == PipCorner.TOP_LEFT || layout.corner == PipCorner.BOTTOM_LEFT
                val top = layout.corner == PipCorner.TOP_LEFT || layout.corner == PipCorner.TOP_RIGHT
                val baseX = with(density) {
                    (if (left) margin else fullWidth - margin - pipWidth).toPx()
                }
                val baseY = with(density) {
                    (if (top) margin else fullHeight - margin - pipHeight).toPx()
                }
                PreviewGeometry(
                    main = Modifier.fillMaxSize(),
                    pip = Modifier
                        .offset {
                            IntOffset(
                                (baseX + dragOffset.x).roundToInt(),
                                (baseY + dragOffset.y).roundToInt(),
                            )
                        }
                        .size(pipWidth, pipHeight),
                    pipAlpha = 1f,
                )
            }

            LayoutPreset.FULL_BLEND -> PreviewGeometry(
                main = Modifier.fillMaxSize(),
                pip = Modifier.fillMaxSize(),
                pipAlpha = layout.blendOpacity,
            )

            LayoutPreset.TOP_BOTTOM -> PreviewGeometry(
                main = Modifier
                    .fillMaxWidth()
                    .height(fullHeight / 2),
                pip = Modifier
                    .offset(y = fullHeight / 2)
                    .fillMaxWidth()
                    .height(fullHeight / 2),
                pipAlpha = 1f,
            )

            LayoutPreset.LEFT_RIGHT -> PreviewGeometry(
                main = Modifier
                    .width(fullWidth / 2)
                    .fillMaxHeight(),
                pip = Modifier
                    .offset(x = fullWidth / 2)
                    .width(fullWidth / 2)
                    .fillMaxHeight(),
                pipAlpha = 1f,
            )
        }
        PreviewSlotView(host, PreviewSlot.MAIN, geometry.main, look)
        if (concurrent) {
            val shape = RoundedCornerShape((layout.cornerRadiusRatio * 90).dp)
            val pipModifier = geometry.pip
                .then(
                    if (layout.preset == LayoutPreset.CORNER_PIP) {
                        Modifier
                            .clip(shape)
                            .border(1.5.dp, Qz.contentPrimary.copy(alpha = 0.55f), shape)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (layout.preset == LayoutPreset.CORNER_PIP && enabled) {
                        Modifier.pointerInput(layout) {
                            detectPipGesture(
                                layout = layout,
                                onTransform = { offset, scale ->
                                    dragOffset = offset
                                    scaleFactor = scale
                                },
                                onCommit = onLayoutCommit,
                            )
                        }
                    } else {
                        Modifier
                    },
                )
            PreviewSlotView(host, PreviewSlot.PIP, pipModifier, look, alpha = geometry.pipAlpha)
        }
    }
}

/**
 * 视频取景只有一条合成输出。小窗版式在画面上叠一个透明的拖动手势区，
 * 松手后一次性提交版式；分屏与叠化由同一条视频输出显示。
 */
@Composable
private fun VideoPreview(
    state: CaptureUiState,
    host: PreviewHost,
    look: StyleLook,
    enabled: Boolean,
    onLayoutCommit: (CompositeLayout) -> Unit,
) {
    val layout = state.layout
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("capture_preview_video"),
    ) {
        PreviewSlotView(host, PreviewSlot.COMPOSITE, Modifier.fillMaxSize(), look)
        if (!state.composedVideo || layout.preset != LayoutPreset.CORNER_PIP) return@Box
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            var dragOffset by remember(layout.preset) { mutableStateOf(Offset.Zero) }
            var scaleFactor by remember(layout.preset) { mutableFloatStateOf(1f) }
            val pipWidth = maxWidth * (layout.secondaryScale * scaleFactor)
            val pipHeight = pipWidth * 4f / 3f
            val margin = maxWidth * layout.marginRatio
            val left = layout.corner == PipCorner.TOP_LEFT || layout.corner == PipCorner.BOTTOM_LEFT
            val top = layout.corner == PipCorner.TOP_LEFT || layout.corner == PipCorner.TOP_RIGHT
            val baseX = with(density) {
                (if (left) margin else maxWidth - margin - pipWidth).toPx()
            }
            val baseY = with(density) {
                (if (top) margin else maxHeight - margin - pipHeight).toPx()
            }
            val shape = RoundedCornerShape((layout.cornerRadiusRatio * 90).dp)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (baseX + dragOffset.x).roundToInt(),
                            (baseY + dragOffset.y).roundToInt(),
                        )
                    }
                    .size(pipWidth, pipHeight)
                    .clip(shape)
                    .border(1.dp, Qz.statusAutomatic.copy(alpha = 0.38f), shape)
                    .then(
                        if (enabled) {
                            Modifier.pointerInput(layout) {
                                detectPipGesture(
                                    layout = layout,
                                    onTransform = { offset, scale ->
                                        dragOffset = offset
                                        scaleFactor = scale
                                    },
                                    onCommit = onLayoutCommit,
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .testTag("capture_video_pip_gesture"),
            )
        }
    }
}

/**
 * 画中画拖动/缩放统一手势：一次手势内部只累积本地位移，松手才回调一次；
 * 这样不会在拖动过程中反复重绑或反复提交 CompositionSettings。
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectPipGesture(
    layout: CompositeLayout,
    onTransform: (Offset, Float) -> Unit,
    onCommit: (CompositeLayout) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var panTotal = Offset.Zero
        var scaleTotal = 1f
        var handled = false
        do {
            val event = awaitPointerEvent()
            val pan = event.calculatePan()
            val zoom = event.calculateZoom()
            if (pan != Offset.Zero || zoom != 1f) {
                handled = true
                panTotal += pan
                scaleTotal = (scaleTotal * zoom).coerceIn(0.6f, 2.2f)
                onTransform(panTotal, scaleTotal)
                event.changes.forEach { change ->
                    if (change.positionChanged()) change.consume()
                }
            }
        } while (event.changes.any { it.pressed })
        if (handled) {
            onCommit(
                layout.copy(
                    corner = cornerFor(panTotal, layout.corner),
                    secondaryScale = (layout.secondaryScale * scaleTotal).coerceIn(0.15f, 0.6f),
                ),
            )
        }
        onTransform(Offset.Zero, 1f)
    }
}

private fun cornerFor(offset: Offset, current: PipCorner): PipCorner {
    val horizontal = when {
        offset.x < -40f -> -1
        offset.x > 40f -> 1
        else -> 0
    }
    val vertical = when {
        offset.y < -40f -> -1
        offset.y > 40f -> 1
        else -> 0
    }
    if (horizontal == 0 && vertical == 0) return current
    val left = if (horizontal < 0) true else if (horizontal > 0) false else {
        current == PipCorner.BOTTOM_LEFT || current == PipCorner.TOP_LEFT
    }
    val top = if (vertical < 0) true else if (vertical > 0) false else {
        current == PipCorner.TOP_LEFT || current == PipCorner.TOP_RIGHT
    }
    return when {
        top && left -> PipCorner.TOP_LEFT
        top -> PipCorner.TOP_RIGHT
        left -> PipCorner.BOTTOM_LEFT
        else -> PipCorner.BOTTOM_RIGHT
    }
}

@Composable
private fun GridOverlay() {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val third = maxWidth / 3
        val thirdHeight = maxHeight / 3
        repeat(2) { index ->
            Box(
                Modifier
                    .offset(x = third * (index + 1))
                    .width(1.dp)
                    .height(maxHeight)
                    .background(Qz.contentPrimary.copy(alpha = 0.12f)),
            )
            Box(
                Modifier
                    .offset(y = thirdHeight * (index + 1))
                    .height(1.dp)
                    .width(maxWidth)
                    .background(Qz.contentPrimary.copy(alpha = 0.12f)),
            )
        }
    }
}

@Composable
private fun FlipPrompt(enabled: Boolean, onFlip: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Qz.Space.lg),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Hairline(color = Qz.statusNeedsHuman.copy(alpha = 0.4f))
        Text(
            text = stringResource(R.string.flip_title),
            color = Qz.contentPrimary,
            style = UltraCamTypography.titleLarge,
            modifier = Modifier.padding(vertical = Qz.Space.sm),
        )
        Text(
            text = stringResource(R.string.flip_body),
            color = Qz.contentSecondary,
            style = UltraCamTypography.bodyMedium,
        )
        Box(
            modifier = Modifier
                .padding(top = Qz.Space.md)
                .fillMaxWidth()
                .height(48.dp)
                .background(Qz.contentPrimary.copy(alpha = 0.06f), RoundedCornerShape(Qz.Radius.sm))
                .clickable(enabled = enabled, role = Role.Button, onClick = onFlip),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.flip_action),
                color = Qz.contentPrimary,
                style = UltraCamTypography.labelLarge,
            )
        }
    }
}

@Composable
private fun BusyOverlay(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Led()
            Mono(
                text = message,
                color = Qz.contentPrimary,
                size = Qz.TypeScale.monoLarge,
                modifier = Modifier.padding(top = Qz.Space.sm),
            )
        }
    }
}

@Composable
private fun busyLabel(reason: BusyReason): String = stringResource(
    when (reason) {
        BusyReason.OPENING_CAMERA -> R.string.busy_opening_camera
        BusyReason.CAPTURING -> R.string.busy_capturing
        BusyReason.SWITCHING_LENS -> R.string.busy_switching_lens
        BusyReason.CAPTURING_SECONDARY -> R.string.busy_capturing_secondary
        BusyReason.COMPOSING -> R.string.busy_composing
        BusyReason.SAVING_PRIMARY -> R.string.busy_saving_primary
        BusyReason.RAW -> R.string.busy_raw
    },
)

/** 错误只按类型选资源；原始异常文本（core 日志）绝不进入界面。 */
@Composable
private fun captureErrorText(error: CaptureError): String = when (error.kind) {
    CaptureErrorKind.ORIGINALS_INCOMPLETE, CaptureErrorKind.PROCESSED_SAVE_FAILED -> {
        val messages = mutableListOf<String>()
        if (error.rawSequentialFallback) messages += stringResource(R.string.capture_raw_fallback_saved_count, error.rawSavedCount)
        if (error.kind == CaptureErrorKind.PROCESSED_SAVE_FAILED) messages += stringResource(R.string.capture_processed_failed)
        error.originalIssues.forEach { (role, issue) ->
            messages += stringResource(when (issue) {
                OriginalIssue.MISSING -> R.string.capture_original_missing
                OriginalIssue.NO_GAIN_MAP -> R.string.capture_original_no_gain_map
                OriginalIssue.INSPECT_FAILED -> R.string.capture_original_inspect_failed
                OriginalIssue.SAVE_FAILED -> R.string.capture_original_save_failed
            }, lensLabel(role))
        }
        messages.joinToString(" · ")
    }
    CaptureErrorKind.CAMERA_REJECTED_SESSION -> stringResource(R.string.capture_error_camera_rejected)
    CaptureErrorKind.CAMERA_UNAVAILABLE -> stringResource(R.string.capture_error_camera_unavailable)
    CaptureErrorKind.CAPTURE_FAILED -> stringResource(R.string.capture_error_capture_failed)
    CaptureErrorKind.BOTH_FRAMES_FAILED -> stringResource(R.string.capture_error_both_frames_failed)
    CaptureErrorKind.SECONDARY_FRAME_FAILED -> stringResource(R.string.capture_error_secondary_frame_failed)
    CaptureErrorKind.SAVE_PRIMARY_FRAME_FAILED -> stringResource(R.string.capture_error_save_primary_failed)
    CaptureErrorKind.LENS_SWITCH_FAILED -> stringResource(R.string.capture_error_lens_switch_failed)
    CaptureErrorKind.RESTORE_PREVIEW_FAILED -> stringResource(R.string.capture_error_restore_preview_failed)
    CaptureErrorKind.HEIF_EXPORT_FAILED -> stringResource(R.string.capture_error_heif_export_failed)
    CaptureErrorKind.RAW_UNAVAILABLE -> stringResource(R.string.capture_error_raw_unavailable)
    CaptureErrorKind.RAW_PARTIAL_FAILED -> {
        val messages = mutableListOf<String>()
        for (message in rawPartialMessageResources(error)) {
            messages += when (message.resourceId) {
                R.string.capture_raw_fallback_saved_count ->
                    stringResource(message.resourceId, message.savedCount)
                R.string.capture_error_raw_partial ->
                    stringResource(message.resourceId, message.savedCount, lensLabel(message.role))
                else -> stringResource(message.resourceId, lensLabel(message.role))
            }
        }
        messages.joinToString(" · ")
    }
    CaptureErrorKind.RAW_FAILED -> stringResource(R.string.capture_error_raw_failed)
    CaptureErrorKind.CAMERA_RELEASE_TIMEOUT -> stringResource(checkNotNull(captureErrorResourceId(error)))
    CaptureErrorKind.RECORDING_FAILED -> recordingFailureText(error.recordingFailure)
    CaptureErrorKind.RECORDING_START_FAILED -> stringResource(R.string.capture_error_recording_start)
    CaptureErrorKind.CAPABILITY_PROBE_FAILED -> stringResource(R.string.capture_error_capability_probe)
}

@Composable
private fun recordingFailureText(failure: RecordingFailure?): String {
    val resourceId = recordingFailureResourceId(failure)
    return if (failure is RecordingFailure.Camera) {
        stringResource(resourceId, failure.errorCode)
    } else {
        stringResource(resourceId)
    }
}

internal fun recordingFailureResourceId(failure: RecordingFailure?): Int = when (failure) {
    is RecordingFailure.Camera -> R.string.capture_error_recording_code
    RecordingFailure.Processing -> R.string.capture_error_recording_processing
    RecordingFailure.FinalizeTimeout -> R.string.capture_error_recording_timeout
    RecordingFailure.Persistence -> R.string.capture_error_recording_storage
    null -> R.string.capture_recording_failed
}

@Composable
private fun lensLabel(role: LensRole?): String = stringResource(
    when (role) {
        LensRole.FRONT -> R.string.capture_lens_front
        else -> R.string.capture_lens_back
    },
)

@Composable
private fun degradeText(reason: DegradeReason, mode: CaptureMode): String {
    val cause = when (reason) {
        DegradeReason.CAMERA_DEVICE_ERROR -> stringResource(R.string.capture_degrade_device_error)
        DegradeReason.PROVIDER_RESTART -> stringResource(R.string.capture_degrade_provider_restart)
        DegradeReason.BIND_FAILED -> stringResource(R.string.capture_degrade_bind_failed)
        DegradeReason.FRAME_STALL -> stringResource(R.string.capture_degrade_frame_stall)
    }
    val target = stringResource(
        if (mode == CaptureMode.SEQUENTIAL) {
            R.string.capture_target_sequential
        } else {
            R.string.capture_target_single
        },
    )
    return stringResource(R.string.capture_degrade_switched, cause, target)
}

@Composable
private fun hdrNoticeText(notice: HdrNotice): String = stringResource(
    when (notice) {
        HdrNotice.FORMAT_UNSUPPORTED -> R.string.capture_hdr_format_unsupported
        HdrNotice.PAIR_UNSUPPORTED -> R.string.capture_hdr_pair_unsupported
        HdrNotice.PRIMARY_ROLE_UNSUPPORTED -> R.string.capture_hdr_primary_unsupported
        HdrNotice.SECONDARY_ROLE_UNSUPPORTED -> R.string.capture_hdr_secondary_unsupported
        HdrNotice.CAMERA_REJECTED -> R.string.capture_hdr_camera_rejected
    },
)

@Composable
private fun savedNoteText(note: SavedNote): String {
    val parts = mutableListOf<String>()
    note.kinds.forEach { kind ->
        parts += stringResource(
            when (kind) {
                SavedNoteKind.RAW_SEQUENTIAL_FALLBACK -> R.string.capture_raw_sequential_fallback
                SavedNoteKind.HDR_ORIGINAL_KEPT -> R.string.capture_saved_hdr_original
                SavedNoteKind.HDR_BOTH_KEPT -> R.string.capture_saved_hdr_both
                SavedNoteKind.HDR_NO_GAIN_MAP -> R.string.capture_saved_hdr_no_gain_map
                SavedNoteKind.PRIMARY_ONLY -> R.string.capture_saved_primary_only
                SavedNoteKind.SECONDARY_ONLY -> R.string.capture_saved_secondary_only
            },
        )
    }
    if (note.originalsMissing) {
        parts += stringResource(R.string.capture_saved_no_original)
    }
    if (note.rawFiles > 0) {
        parts += if (note.rawFiles == 1) {
            stringResource(R.string.capture_saved_raw_single, note.rawTotalKb)
        } else {
            pluralStringResource(
                R.plurals.capture_saved_raw_files,
                note.rawFiles,
                note.rawFiles,
                note.rawTotalKb,
            )
        }
    }
    val width = note.width
    val height = note.height
    if (width != null && height != null) {
        parts += stringResource(R.string.capture_saved_size, width, height)
    }
    return parts.joinToString(" · ")
}
