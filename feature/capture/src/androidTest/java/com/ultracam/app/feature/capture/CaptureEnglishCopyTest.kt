package com.ultracam.app.feature.capture

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.ui.theme.UltraCamTheme
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 英文环境下拍摄页的状态文案不得混入中文。
 *
 * ViewModel 只产生类型化状态（busy/error/note/saved），这里用真实的 [CaptureContent]
 * 在英文 Configuration 下逐一渲染这些状态，并扫描整棵语义树里的文本与内容描述。
 */
@RunWith(AndroidJUnit4::class)
class CaptureEnglishCopyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val capabilities = CameraCapabilities(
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

    private val base = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.CONCURRENT,
        hint = CaptureHint.DUAL_READY,
    )

    private val states = listOf(
        "busy" to base.copy(busyReason = BusyReason.CAPTURING),
        "error" to base.copy(error = CaptureError(CaptureErrorKind.CAPTURE_FAILED)),
        "degrade" to base.copy(
            mode = CaptureMode.SEQUENTIAL,
            hint = CaptureHint.SEQUENTIAL,
            degradeNote = DegradeReason.BIND_FAILED,
        ),
        "hdr" to base.copy(hdrNote = HdrNotice.CAMERA_REJECTED),
        "saved photo" to base.copy(
            error = CaptureError(CaptureErrorKind.SECONDARY_FRAME_FAILED),
            savedNote = SavedNote(
                kinds = listOf(SavedNoteKind.HDR_ORIGINAL_KEPT, SavedNoteKind.PRIMARY_ONLY),
                originalsMissing = true,
                width = 4032,
                height = 3024,
            ),
        ),
        "saved raw" to base.copy(
            savedNote = SavedNote(rawFiles = 2, rawTotalKb = 512),
        ),
        "original issues" to base.copy(
            error = CaptureError(CaptureErrorKind.ORIGINALS_INCOMPLETE, originalIssues = mapOf(
                com.ultracam.app.core.model.LensRole.BACK to OriginalIssue.SAVE_FAILED,
                com.ultracam.app.core.model.LensRole.FRONT to OriginalIssue.NO_GAIN_MAP,
            )),
        ),
        "recording failure" to base.copy(
            recording = RecordingState(RecordingPhase.FAILED, 0L, null, null),
            error = CaptureError(
                kind = CaptureErrorKind.RECORDING_FAILED,
                recordingFailure = RecordingFailure.Camera(7),
            ),
        ),
        "manual unavailable" to base.copy(toolPanel = CaptureToolPanel.MANUAL),
    )

    @Test
    fun englishCaptureSurfacesContainNoChineseText() {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(Locale.ENGLISH)
            setLayoutDirection(Locale.ENGLISH)
        }
        val englishContext = context.createConfigurationContext(config)
        var state by mutableStateOf(states.first().second)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides englishContext,
                LocalResources provides englishContext.resources,
                LocalConfiguration provides config,
            ) {
                UltraCamTheme {
                    CaptureContent(
                        state = state,
                        host = PreviewHost(englishContext),
                        look = StyleComposer.compose(state.style, null),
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
        }

        states.forEach { (label, next) ->
            composeRule.runOnIdle { state = next }
            composeRule.waitForIdle()
            val texts = semanticsTexts(composeRule.onRoot().fetchSemanticsNode())
            val chinese = texts.filter { CJK.containsMatchIn(it) }
            assertTrue(
                "English capture surface '$label' still contains Chinese text: $chinese",
                chinese.isEmpty(),
            )
        }
    }

    @Test
    fun englishCaptureSurfacesDoNotExposeCapabilityOrFailureLanguage() {
        assertLocaleContainsNone(
            locale = Locale.ENGLISH,
            forbidden = Regex("action needed|not available|unavailable|unsupported|using sequential|degraded|failed|error code", RegexOption.IGNORE_CASE),
        )
    }

    @Test
    fun chineseCaptureSurfacesDoNotExposeCapabilityOrFailureLanguage() {
        assertLocaleContainsNone(
            locale = Locale.SIMPLIFIED_CHINESE,
            forbidden = Regex("能力不足|不支持|不可用|已降级|已切换|失败|错误码"),
        )
    }

    private fun assertLocaleContainsNone(locale: Locale, forbidden: Regex) {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val localizedContext = context.createConfigurationContext(config)
        var state by mutableStateOf(states.first().second)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalResources provides localizedContext.resources,
                LocalConfiguration provides config,
            ) {
                UltraCamTheme {
                    CaptureContent(
                        state = state,
                        host = PreviewHost(localizedContext),
                        look = StyleComposer.compose(state.style, null),
                        onShutter = {}, onFlip = {}, onPreset = {}, onLayoutPreset = {},
                        onLayoutChange = {}, onFlash = {}, onSwap = {}, onVideoMode = {},
                        onRaw = {}, onOpenGallery = {}, onOpenSettings = {}, onRetry = {},
                        onToggleManual = {}, onManualEnabled = {},
                        onManualIso = {}, onManualShutter = {}, onManualFocus = {},
                    )
                }
            }
        }
        states.forEach { (label, next) ->
            composeRule.runOnIdle { state = next }
            composeRule.waitForIdle()
            val matches = semanticsTexts(composeRule.onRoot().fetchSemanticsNode())
                .filter { forbidden.containsMatchIn(it) }
            assertTrue("Capture surface '$label' contains forbidden language: $matches", matches.isEmpty())
        }
    }

    private fun semanticsTexts(node: SemanticsNode): List<String> {
        val texts = mutableListOf<String>()
        val config = node.config
        if (SemanticsProperties.Text in config) {
            config[SemanticsProperties.Text].forEach { texts += it.text }
        }
        if (SemanticsProperties.ContentDescription in config) {
            texts += config[SemanticsProperties.ContentDescription]
        }
        node.children.forEach { child -> texts += semanticsTexts(child) }
        return texts
    }

    private companion object {
        val CJK = Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff]")
    }
}
