package com.ultracam.app.feature.capture

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.render.PreviewGrade
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.ui.theme.UltraCamTheme
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 取景页 LUT 契约：
 * 1. `CaptureRoute` 组合时绝不调用 `StyleRepository.lut()`（主线程不读盘）；
 * 2. 预加载完成后重组将 LUT 送到 PreviewGrade 的输入；取景仍是矩阵近似。
 */
@RunWith(AndroidJUnit4::class)
class LutPreloadTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val lut = CubeLut.identity(33)
    private val repository = RecordingStyleRepository(lut)
    private lateinit var viewModel: CaptureViewModel

    @Before
    fun setUp() {
        CameraCapabilityState.reset()
        viewModel = buildViewModel(repository)
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        CameraCapabilityState.reset()
    }

    @Test
    fun routeComposesWithoutReadingLutsOnMainThread() {
        composeRule.setContent {
            UltraCamTheme {
                CaptureRoute(
                    viewModel = viewModel,
                    onOpenGallery = {},
                    onOpenSettings = {},
                    onOpenCapabilities = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "composition must not resolve LUTs on the main thread",
            0,
            repository.mainThreadLutCalls(),
        )
        composeRule.waitUntil(5_000L) {
            viewModel.state.value.styleEntries.any { it.id == StyleStripEntries.LUT_PREFIX + LUT_ID }
        }
        assertTrue("off-screen LUT was requested before scrolling", !repository.requestedLut.isCompleted)
        composeRule.onNodeWithTag("capture_style_strip").performScrollToKey(StyleStripEntries.LUT_PREFIX + LUT_ID)
        repository.allowPreload.complete(Unit)
        composeRule.waitUntil(5_000L) {
            viewModel.state.value.loadedLuts.containsKey(LUT_ID)
        }
        assertTrue("preload must be requested for the visible window", repository.preloadCalls() > 0)
        assertEquals(StylePresets.NATURAL_ID, viewModel.state.value.selectedEntryId)
        assertEquals(0, repository.mainThreadLutCalls())
    }

    @Test
    fun delayedPreloadRecomposesPreviewGradeInput() {
        val observed = CopyOnWriteArrayList<StyleLook>()
        mockkObject(PreviewGrade)
        try {
            every { PreviewGrade.colorMatrix(any()) } answers {
                observed.add(firstArg())
                callOriginal()
            }
            assertDelayedPreview(observed)
        } finally {
            unmockkObject(PreviewGrade)
        }
    }

    private fun assertDelayedPreview(observed: List<StyleLook>) {
        composeRule.setContent {
            UltraCamTheme {
                CaptureRoute(
                    viewModel = viewModel,
                    onOpenGallery = {},
                    onOpenSettings = {},
                    onOpenCapabilities = {},
                )
            }
        }
        composeRule.waitUntil(5_000L) {
            !viewModel.state.value.busy && observed.isNotEmpty() &&
                viewModel.state.value.styleEntries.any { it.id == StyleStripEntries.LUT_PREFIX + LUT_ID }
        }

        composeRule.runOnUiThread {
            viewModel.setPreset(StyleStripEntries.LUT_PREFIX + LUT_ID)
        }
        composeRule.waitForIdle()
        assertEquals(LUT_ID, viewModel.state.value.style.lutId)
        assertTrue(repository.requestedLut.isCompleted)
        assertTrue(observed.all { it.lut == null })
        repository.allowPreload.complete(Unit)
        composeRule.waitUntil(5_000L) { observed.any { it.lut === lut } }
        assertEquals(0, repository.mainThreadLutCalls())
    }

    private fun buildViewModel(repository: StyleRepository): CaptureViewModel {
        val capabilities = CameraCapabilities(
            hasBack = true,
            hasFront = true,
            concurrentPair = null,
            supportsRealtimeEffect = true,
            supportsUltraHdr = false,
            supportsRaw = false,
            supportsHeif = false,
            cameras = emptyList(),
        )
        val probe = object : CameraCapabilityProbe {
            override suspend fun probe(): CameraCapabilities = capabilities

            override suspend fun refresh(): CameraCapabilities = capabilities
        }
        val settings = mockk<AppSettings>(relaxed = true)
        every { settings.snapshot } returns MutableStateFlow(SettingsSnapshot())
        val coordinator = mockk<RecordingSessionCoordinator>(relaxed = true)
        every { coordinator.state } returns MutableStateFlow(
            RecordingState(RecordingPhase.IDLE, 0L, null, null),
        )
        val controller = mockk<CameraController>(relaxed = true)
        coEvery {
            controller.openPhoto(any(), any(), any(), anyNullable(), any(), any(), any())
        } returns CaptureMode.SINGLE_BACK
        return CaptureViewModel(
            probe = probe,
            controller = controller,
            watchdog = mockk<SessionWatchdog>(relaxed = true),
            pipeline = mockk<ImagePipeline>(relaxed = true),
            styleRepository = repository,
            gallery = mockk<MediaStoreGallery>(relaxed = true),
            persistence = mockk<PhotoPersistence>(relaxed = true),
            storage = mockk<CaptureStorage>(relaxed = true),
            settings = settings,
            heifExporter = mockk<HeifExporter>(relaxed = true),
            rawCapturer = mockk<RawCapturer>(relaxed = true),
            handoff = mockk(relaxed = true) { every { current(any()) } returns true },
            concurrentStill = mockk(relaxed = true),
            coordinator = coordinator,
            appContext = context,
            compositionRecorder = object : CompositionSettingsRecorder {
                override suspend fun record(layout: com.ultracam.app.core.model.CompositeLayout) = Unit
            },
        )
    }

    private class RecordingStyleRepository(private val lut: CubeLut) : StyleRepository {
        private val mainThreadCalls = AtomicInteger(0)
        private val preloads = AtomicInteger(0)
        val allowPreload = CompletableDeferred<Unit>()
        val requestedLut = CompletableDeferred<Unit>()

        fun mainThreadLutCalls(): Int = mainThreadCalls.get()

        fun preloadCalls(): Int = preloads.get()

        override fun presets(): List<StylePreset> = StylePresets.ALL

        override fun lut(id: String?): CubeLut? {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                mainThreadCalls.incrementAndGet()
            }
            return lut.takeIf { id == LUT_ID }
        }

        override fun importedLuts(): List<LutEntry> =
            (1..40).map {
                if (it == 20) LutEntry(LUT_ID, "preload.cube", 33, 1L)
                else LutEntry("filler$it", "Filter $it", 33, 0L)
            }

        override suspend fun importCube(source: CubeSource): LutEntry = error("not used")

        override fun deleteImported(id: String) = Unit

        override suspend fun preload(ids: Set<String>): Map<String, CubeLut> {
            preloads.incrementAndGet()
            if (LUT_ID in ids) requestedLut.complete(Unit)
            allowPreload.await()
            return ids.filter { it == LUT_ID }.associateWith { lut }
        }
    }

    private companion object {
        const val LUT_ID = "preload123"
    }
}
