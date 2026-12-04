package com.ultracam.app.feature.capture

import android.Manifest
import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraHandoff
import com.ultracam.app.core.camera.ConcurrentStillCapture
import com.ultracam.app.core.camera.DualVideoProcessingFailure
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.ui.theme.UltraCamTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureRoutePermissionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() = CameraCapabilityState.reset()

    @After
    fun tearDown() = CameraCapabilityState.reset()

    @Test
    fun routeConsumesAndRestoresPermissionLaunchesBeforeStartingOnce() {
        val harness = Harness(context)
        val registry = RecordingActivityResultRegistry()
        val owner = RegistryOwner(registry)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                UltraCamTheme {
                    CaptureRoute(harness.viewModel, {}, {}, {})
                }
            }
        }
        composeRule.waitUntil(5_000) { harness.viewModel.state.value.capabilities != null }
        composeRule.runOnIdle { harness.viewModel.setVideoMode(true) }
        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled().performClick()

        composeRule.waitUntil(5_000) { registry.launches.size == 1 }
        assertEquals(Manifest.permission.RECORD_AUDIO, registry.launches.single().input)
        assertNull(harness.viewModel.state.value.recordingPermissionLaunch)

        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        assertEquals("restored composition must not relaunch consumed microphone event", 1, registry.launches.size)

        composeRule.runOnIdle { registry.respond(0, granted = false) }
        composeRule.waitUntil(5_000) { registry.launches.size == 2 }
        assertEquals(Manifest.permission.POST_NOTIFICATIONS, registry.launches[1].input)

        composeRule.runOnIdle { registry.respond(1, granted = false) }
        composeRule.waitUntil(5_000) { harness.launchCount.get() == 1 }
        composeRule.runOnIdle { registry.respond(1, granted = false) }
        assertEquals(1, harness.launchCount.get())
        harness.close()
    }

    @Test
    fun startingShutterTouchesDoNotStopOrLaunchPermissions() {
        val harness = Harness(context)
        val registry = RecordingActivityResultRegistry()
        val owner = RegistryOwner(registry)
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                UltraCamTheme {
                    CaptureRoute(harness.viewModel, {}, {}, {})
                }
            }
        }
        composeRule.waitUntil(5_000) { harness.viewModel.state.value.capabilities != null }
        composeRule.runOnIdle {
            harness.viewModel.setVideoMode(true)
            harness.coordinatorState.value = RecordingState(RecordingPhase.STARTING, 0L, null, null)
        }

        val shutter = composeRule.onNodeWithTag("capture_shutter").assertIsNotEnabled()
        shutter.performTouchInput { click() }
        shutter.performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(0, harness.stopCount.get())
        assertEquals(0, harness.launchCount.get())
        assertEquals(emptyList<String>(), registry.launches.map { it.input })
        harness.close()
    }

    private class RecordingActivityResultRegistry : ActivityResultRegistry() {
        data class Launch(val requestCode: Int, val input: String)

        val launches = mutableListOf<Launch>()

        override fun <I : Any?, O : Any?> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launches += Launch(requestCode, input as String)
        }

        fun respond(index: Int, granted: Boolean) {
            check(dispatchResult(launches[index].requestCode, granted))
        }
    }

    private class RegistryOwner(
        override val activityResultRegistry: ActivityResultRegistry,
    ) : ActivityResultRegistryOwner

    private class Harness(context: Context) {
        val coordinatorState = MutableStateFlow(
            RecordingState(RecordingPhase.IDLE, 0L, null, null),
        )
        val launchCount = AtomicInteger(0)
        val stopCount = AtomicInteger(0)
        val viewModel: CaptureViewModel

        init {
            val capabilities = CameraCapabilities(
                hasBack = true,
                hasFront = false,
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
            every { coordinator.state } returns coordinatorState
            every { coordinator.launch(any(), any(), any(), any()) } answers { launchCount.incrementAndGet() }
            coEvery { coordinator.stop() } answers { stopCount.incrementAndGet() }
            val controller = mockk<CameraController>(relaxed = true)
            every { controller.videoProcessingFailure } returns MutableStateFlow<DualVideoProcessingFailure?>(null)
            coEvery {
                controller.openPhoto(any(), any(), any(), anyNullable(), any(), any(), any())
            } returns CaptureMode.SINGLE_BACK
            val styleRepository = mockk<StyleRepository>(relaxed = true)
            every { styleRepository.importedLuts() } returns emptyList()
            coEvery { styleRepository.preload(any()) } returns emptyMap()

            viewModel = CaptureViewModel(
                probe = probe,
                controller = controller,
                watchdog = mockk<SessionWatchdog>(relaxed = true),
                pipeline = mockk<ImagePipeline>(relaxed = true),
                styleRepository = styleRepository,
                gallery = mockk<MediaStoreGallery>(relaxed = true),
                persistence = mockk<PhotoPersistence>(relaxed = true),
                storage = mockk<CaptureStorage>(relaxed = true),
                settings = settings,
                heifExporter = mockk<HeifExporter>(relaxed = true),
                rawCapturer = mockk<RawCapturer>(relaxed = true),
                handoff = mockk<CameraHandoff>(relaxed = true),
                concurrentStill = mockk<ConcurrentStillCapture>(relaxed = true),
                coordinator = coordinator,
                appContext = context,
                savedStateHandle = SavedStateHandle(),
                audioPermissionGranted = { false },
            )
        }

        fun close() = viewModel.viewModelScope.cancel()
    }
}
