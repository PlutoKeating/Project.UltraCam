package com.ultracam.app.feature.capture

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTheme

private val previewCapabilities = CameraCapabilities(
    hasBack = true,
    hasFront = true,
    concurrentPair = ConcurrentPair(
        backId = "0",
        frontId = "1",
        backMaxJpeg = ImageSize(4032, 3024),
        frontMaxJpeg = ImageSize(1920, 1080),
    ),
    supportsRealtimeEffect = true,
    supportsUltraHdr = false,
    supportsRaw = true,
    supportsHeif = false,
    cameras = listOf(
        CameraSummary(
            cameraId = "0",
            lensFacing = "BACK",
            maxJpegSize = ImageSize(4032, 3024),
            focalLengthsMm = listOf(24f),
            hardwareLevel = "LIMITED",
        ),
    ),
)

private val concurrentState = CaptureUiState(
    capabilities = previewCapabilities,
    mode = CaptureMode.CONCURRENT,
    hint = CaptureHint.DUAL_READY,
)

private val latestThumbnail = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
    eraseColor(android.graphics.Color.rgb(134, 154, 166))
}

private val sequentialFlipState = concurrentState.copy(
    mode = CaptureMode.SEQUENTIAL,
    hint = CaptureHint.SEQUENTIAL,
    sequentialStage = SequentialStage.AWAITING_FLIP,
)

private val normalSequentialState = concurrentState.copy(
    mode = CaptureMode.SEQUENTIAL,
    hint = CaptureHint.SEQUENTIAL,
    degradeNote = DegradeReason.BIND_FAILED,
    hdrNote = HdrNotice.PAIR_UNSUPPORTED,
)

private val recordingState = concurrentState.copy(
    videoMode = true,
    recording = RecordingState(RecordingPhase.RECORDING, 63_000_000_000L, null, null),
    recordingWithAudio = false,
)

private val partialSuccessState = concurrentState.copy(
    error = CaptureError(CaptureErrorKind.SECONDARY_FRAME_FAILED),
    savedNote = SavedNote(
        kinds = listOf(SavedNoteKind.PRIMARY_ONLY),
        width = 1920,
        height = 1440,
    ),
)

private val errorActionState = concurrentState.copy(
    error = CaptureError(CaptureErrorKind.RAW_PARTIAL_FAILED),
)

@Composable
private fun CapturePreview(
    state: CaptureUiState,
    previewColor: Color = Qz.mediaWell,
) {
    UltraCamTheme {
        CaptureContentFrame(
            state = state,
            previewContent = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(previewColor)
                        .testTag("capture_preview_placeholder"),
                )
            },
            onShutter = {},
            onFlip = {},
            onPreset = {},
            onLayoutPreset = {},
            onLayoutChange = {},
            onFlash = {},
            onSwap = {},
            onVideoMode = {},
            onRaw = {},
            onOpenGallery = {},
            onOpenSettings = {},
            onRetry = {},
            onToggleManual = {},
            onManualEnabled = {},
            onManualIso = {},
            onManualShutter = {},
            onManualFocus = {},
        )
    }
}

@PreviewTest
@Preview(name = "320dp en font 1.3 normal sequential", widthDp = 320, heightDp = 640, fontScale = 1.3f,
    locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture320EnFont130NormalSequentialPreview() = CapturePreview(normalSequentialState)

@PreviewTest
@Preview(name = "320dp en font 1.3 bright latest", widthDp = 320, heightDp = 640, fontScale = 1.3f,
    locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture320EnFont130BrightLatestPreview() = CapturePreview(
    concurrentState.copy(
        latestGalleryThumbnail = latestThumbnail,
        latestGalleryName = "UltraCam_20261204.jpg",
    ),
    previewColor = Qz.contentSupporting,
)

@PreviewTest
@Preview(name = "320dp en font 1.3 tools", widthDp = 320, heightDp = 640, fontScale = 1.3f,
    locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture320EnFont130ToolsPreview() = CapturePreview(
    concurrentState.copy(toolPanel = CaptureToolPanel.ROOT),
)

@PreviewTest
@Preview(name = "360dp en sequential flip", widthDp = 360, heightDp = 740, fontScale = 1.0f,
    locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture360EnSequentialFlipPreview() = CapturePreview(sequentialFlipState)

@PreviewTest
@Preview(name = "360dp zh recording", widthDp = 360, heightDp = 740, fontScale = 1.0f,
    locale = "zh-rCN", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture360ZhRecordingPreview() = CapturePreview(recordingState)

@PreviewTest
@Preview(name = "412dp zh partial success", widthDp = 412, heightDp = 800, fontScale = 1.0f,
    locale = "zh-rCN", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture412ZhPartialSuccessPreview() = CapturePreview(partialSuccessState)

@PreviewTest
@Preview(name = "412dp en tools", widthDp = 412, heightDp = 800, fontScale = 1.3f,
    locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture412EnFont130ToolsPreview() = CapturePreview(
    concurrentState.copy(toolPanel = CaptureToolPanel.ROOT),
)

@PreviewTest
@Preview(name = "320dp en font 1.3 error action", widthDp = 320, heightDp = 640,
    fontScale = 1.3f, locale = "en", showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun capture320EnFont130ErrorActionPreview() = CapturePreview(errorActionState)
