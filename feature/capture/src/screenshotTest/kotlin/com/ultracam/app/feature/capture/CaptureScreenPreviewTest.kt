package com.ultracam.app.feature.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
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

private val sequentialState = CaptureUiState(
    capabilities = previewCapabilities,
    mode = CaptureMode.SEQUENTIAL,
    hint = CaptureHint.SEQUENTIAL,
)

private val concurrentState = CaptureUiState(
    capabilities = previewCapabilities,
    mode = CaptureMode.CONCURRENT,
    hint = CaptureHint.DUAL_READY,
)

private val singleVideoState = CaptureUiState(
    capabilities = previewCapabilities.copy(hasFront = false, concurrentPair = null),
    mode = CaptureMode.SINGLE_BACK,
    hint = CaptureHint.SINGLE_ONLY,
    videoMode = true,
    dualVideoAllowed = false,
)

private val cameraReleaseTimeoutState = concurrentState.copy(
    error = CaptureError(CaptureErrorKind.CAMERA_RELEASE_TIMEOUT),
)

private val rawMixedErrorState = concurrentState.copy(
    error = CaptureError(
        kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
        rawSavedCount = 0,
        rawRole = LensRole.FRONT,
        originalIssues = mapOf(LensRole.BACK to OriginalIssue.SAVE_FAILED),
        rawSequentialFallback = true,
    ),
)

@Composable
private fun CapturePreview(state: CaptureUiState) {
    UltraCamTheme {
        CaptureContentFrame(
            state = state,
            previewContent = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Qz.Well)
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
            onOpenCapabilities = {},
            onDismissError = {},
            onDismissNote = {},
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
@Preview(
    name = "320dp zh font 1.0",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320ZhFont100Preview() = CapturePreview(sequentialState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320EnFont130Preview() = CapturePreview(concurrentState)

@PreviewTest
@Preview(
    name = "360dp en font 1.0",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.0f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture360EnFont100Preview() = CapturePreview(sequentialState)

@PreviewTest
@Preview(
    name = "360dp zh font 1.3",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture360ZhFont130Preview() = CapturePreview(concurrentState)

@PreviewTest
@Preview(
    name = "412dp zh font 1.0",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture412ZhFont100Preview() = CapturePreview(sequentialState)

@PreviewTest
@Preview(
    name = "412dp en font 1.3",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture412EnFont130Preview() = CapturePreview(concurrentState)

@PreviewTest
@Preview(
    name = "320dp zh font 1.3 camera release status",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320ZhFont130CameraReleaseStatusPreview() = CapturePreview(cameraReleaseTimeoutState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 camera release status",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320EnFont130CameraReleaseStatusPreview() = CapturePreview(cameraReleaseTimeoutState)

@PreviewTest
@Preview(
    name = "320dp zh font 1.3 raw mixed status",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320ZhFont130RawMixedStatusPreview() = CapturePreview(rawMixedErrorState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 raw mixed status",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320EnFont130RawMixedStatusPreview() = CapturePreview(rawMixedErrorState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 single rear video",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun capture320EnFont130SingleRearVideoPreview() = CapturePreview(singleVideoState)
