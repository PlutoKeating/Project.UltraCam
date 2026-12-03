package com.ultracam.app.core.camera

import android.app.Notification
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingRecovery
import com.ultracam.app.core.model.RecordingState
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 终态编排的 JVM 单测：用假相机/假锁/假通知取代 Android 端口，注入测试 dispatcher，
 * 验证重复 stop、STARTING 期间 stop 与调用方 job 取消都不会把 FINALIZING 挂死。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingCoordinatorCompletionTest {

    private val partial = File("recordings/partial/uc_2.mp4")
    private val ready = File("recordings/ready/uc_2.mp4")

    private class FakeOwner : LifecycleOwner {
        override val lifecycle: Lifecycle = object : Lifecycle() {
            override fun addObserver(observer: LifecycleObserver) = Unit
            override fun removeObserver(observer: LifecycleObserver) = Unit
            override val currentState: State get() = State.INITIALIZED
        }
    }

    private class FakeCamera(
        private val order: MutableList<String>,
        private val onOpenVideo: (suspend () -> Unit)? = null,
    ) : RecordingCameraPort {
        val signals = Channel<RecordingSignal>(Channel.UNLIMITED)
        var stopCalls = 0
        var stopBeforeActive = false
        var recordingActive = false
            private set

        override suspend fun openVideo(
            owner: LifecycleOwner,
            pair: ConcurrentPair?,
            layout: CompositeLayout,
        ): Boolean {
            order += "openVideo"
            recordingActive = true
            onOpenVideo?.invoke()
            return false
        }

        override fun startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal> =
            flow { for (signal in signals) emit(signal) }

        override suspend fun stopRecording() {
            if (!recordingActive) stopBeforeActive = true
            stopCalls++
            order += "stopRecording"
        }

        override suspend fun release() {
            kotlinx.coroutines.yield()
            recordingActive = false
            order += "releaseCamera"
        }
    }

    private class FakeWakeLock(private val order: MutableList<String>) : RecordingWakeLockPort {
        var held = false
            private set
        var releases = 0
            private set

        override fun acquire() {
            held = true
            order += "acquireWakeLock"
        }

        override fun release() {
            if (held) releases++
            held = false
            order += "releaseWakeLock"
        }
    }

    private class FakeNotifications(private val order: MutableList<String>) : RecordingNotificationFactory {
        override val notificationId = 1
        override fun create(state: RecordingState): Notification = throw UnsupportedOperationException()
        override fun update(state: RecordingState) {
            order += "notify:${state.phase}"
        }

        override fun hide() {
            order += "hideNotification"
        }
    }

    private class FakePersistence(
        private val order: MutableList<String>,
        private val partial: File,
        private val ready: File,
        private val beforePartialReturn: suspend (PartialRecording) -> Unit = {},
    ) : RecordingPersistence {
        var newPartialCalls = 0
            private set

        override suspend fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording {
            newPartialCalls++
            return PartialRecording("uc_2", partial).also { beforePartialReturn(it) }
        }

        override suspend fun finalizeReady(file: File): File {
            order += "finalizeReady"
            return ready
        }

        override suspend fun publishReady(file: File, metadata: RecordingMetadata): Uri {
            order += "publishReady"
            // android.jar 的 Uri 在纯 JVM 上是 Stub，无法构造；用发布失败驱动 FAILED 终态，
            // 从而验证「先 finish、后发布」的通用出口。
            throw IllegalStateException("发布失败")
        }

        override suspend fun recover(): List<RecordingRecovery> = emptyList()
    }

    private fun newCoordinator(
        order: MutableList<String>,
        camera: FakeCamera,
        wakeLock: FakeWakeLock,
        scope: CoroutineScope,
        persistence: RecordingPersistence = FakePersistence(order, partial, ready),
    ): RecordingSessionCoordinator = RecordingSessionCoordinator(
        controller = camera,
        persistence = persistence,
        notifications = FakeNotifications(order),
        wakeLock = wakeLock,
        inspector = null,
        scope = scope,
    ).also {
        it.enqueue(null, CompositeLayout.DEFAULT, false)
    }

    private fun CoroutineScope.observeTerminal(
        coordinator: RecordingSessionCoordinator,
        order: MutableList<String>,
        camera: FakeCamera,
        wakeLock: FakeWakeLock,
    ) = launch {
        coordinator.state.collect { state ->
            if (RecordingStateReducer.isTerminal(state.phase)) {
                order += "terminal:${state.phase}:wakeHeld=${wakeLock.held}:cameraReleased=${!camera.recordingActive}"
            }
        }
    }

    private fun assertTerminalReleasedOnce(
        order: List<String>,
        wakeLock: FakeWakeLock,
        camera: FakeCamera,
    ) {
        val terminals = order.filter { it.startsWith("terminal:") }
        assertEquals(1, terminals.size)
        assertTrue(terminals.single().contains("wakeHeld=false"))
        assertTrue(terminals.single().contains("cameraReleased=true"))
        assertEquals(1, wakeLock.releases)
        assertEquals(1, order.count { it == "releaseCamera" })
        val terminalIndex = order.indexOf(terminals.single())
        assertTrue(order.indexOf("releaseWakeLock") < terminalIndex)
        assertTrue(order.indexOf("hideNotification") < terminalIndex)
        assertTrue(order.indexOf("releaseCamera") < terminalIndex)
        assertFalse(camera.recordingActive)
    }

    @Test
    fun `取消等待 openVideo 的 Service 保留 partial 并允许再次开录`() = runTest {
        val order = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val camera = FakeCamera(order) { gate.await() }
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope)
        backgroundScope.observeTerminal(coordinator, order, camera, wakeLock)
        val service = launch { coordinator.start(FakeOwner()) }
        runCurrent()
        assertTrue(camera.recordingActive && wakeLock.held)
        assertEquals(partial, coordinator.state.value.outputFile)

        service.cancelAndJoin()
        runCurrent()
        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertFalse("finalizeReady" in order)
        assertTrue("hideNotification" in order)
        assertTerminalReleasedOnce(order, wakeLock, camera)

        gate.complete(Unit)
        assertTrue(coordinator.enqueue(null, CompositeLayout.DEFAULT, false))
        coordinator.start(FakeOwner())
        camera.signals.send(RecordingSignal.Started)
        runCurrent()
        assertEquals(RecordingPhase.RECORDING, coordinator.state.value.phase)
    }

    @Test
    fun `信号流失败不伪造 Finalize 请求停止后超时保留 partial`() = runTest {
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope)
        coordinator.start(FakeOwner())
        camera.signals.send(RecordingSignal.Started)
        camera.signals.close(IllegalStateException("surface processing failed"))
        runCurrent()
        assertEquals(RecordingPhase.FINALIZING, coordinator.state.value.phase)
        assertEquals(1, camera.stopCalls)
        assertTrue(wakeLock.held)
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(RecordingFailure.FinalizeTimeout, coordinator.state.value.failure)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertFalse("finalizeReady" in order)
        assertFalse(wakeLock.held)
        assertFalse(camera.recordingActive)
    }

    @Test
    fun `停止前重复 Finalize 只由首个错误裁决并允许再次开录`() = runTest {
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope)
        coordinator.start(FakeOwner())
        camera.signals.send(RecordingSignal.Started)
        runCurrent()

        camera.signals.send(RecordingSignal.Finalized(partial, 7))
        camera.signals.send(RecordingSignal.Finalized(partial, 0))
        runCurrent()
        coordinator.stop()
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(RecordingFailure.Camera(7), coordinator.state.value.failure)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertFalse("finalizeReady" in order)
        assertTrue(coordinator.enqueue(null, CompositeLayout.DEFAULT, false))
    }

    @Test
    fun `双摄处理失败后成功 Finalize 仍失败且不持久化并允许再次开录`() = runTest {
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope)
        coordinator.start(FakeOwner())
        camera.signals.send(RecordingSignal.Started)
        runCurrent()

        camera.signals.send(RecordingSignal.ProcessingFailed)
        camera.signals.send(RecordingSignal.Finalized(partial, 0))
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertEquals(RecordingFailure.Processing, coordinator.state.value.failure)
        assertFalse("finalizeReady" in order)
        assertFalse("publishReady" in order)
        assertTrue(coordinator.enqueue(null, CompositeLayout.DEFAULT, false))
    }

    @Test
    fun `Finalize 自带处理失败快照时不等待 watcher 且不发布`() = runTest {
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope)
        coordinator.start(FakeOwner())
        camera.signals.send(RecordingSignal.Started)
        runCurrent()

        camera.signals.send(RecordingSignal.Finalized(partial, 0, processingFailed = true))
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertEquals(RecordingFailure.Processing, coordinator.state.value.failure)
        assertFalse("finalizeReady" in order)
        assertFalse("publishReady" in order)
    }

    @Test
    fun `partial 创建后调用方取消仍记录唯一文件并进入 FAILED`() = runTest {
        val order = mutableListOf<String>()
        val partialCreated = CompletableDeferred<Unit>()
        val allowReturn = CompletableDeferred<Unit>()
        val persistence = FakePersistence(order, partial, ready) {
            partialCreated.complete(Unit)
            allowReturn.await()
        }
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, backgroundScope, persistence)
        val service = launch { coordinator.start(FakeOwner()) }
        runCurrent()
        assertTrue(partialCreated.isCompleted)

        service.cancel()
        runCurrent()
        allowReturn.complete(Unit)
        service.join()
        runCurrent()

        assertEquals(1, persistence.newPartialCalls)
        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(partial, coordinator.state.value.outputFile)
        assertFalse(wakeLock.held)
        assertFalse("openVideo" in order)
        assertTrue(coordinator.enqueue(null, CompositeLayout.DEFAULT, false))
    }

    @Test
    fun `FINALIZING 中重复 stop 只停止一次并在释放后发布终态`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, scope)
        scope.observeTerminal(coordinator, order, camera, wakeLock)

        coordinator.start(FakeOwner())
        runCurrent()
        camera.signals.send(RecordingSignal.Started)
        runCurrent()
        assertEquals(RecordingPhase.RECORDING, coordinator.state.value.phase)

        coordinator.stop()
        runCurrent()
        assertEquals(RecordingPhase.FINALIZING, coordinator.state.value.phase)
        coordinator.stop()
        runCurrent()

        assertEquals(1, camera.stopCalls)
        camera.signals.send(RecordingSignal.Finalized(partial, 0))
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertTerminalReleasedOnce(order, wakeLock, camera)
        scope.cancel()
    }

    @Test
    fun `STARTING 期间 stop 不丢且不在 active 之前调用 stopRecording`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val order = mutableListOf<String>()
        lateinit var coordinator: RecordingSessionCoordinator
        // 在 Controller 绑定相机、coordinator 尚未把请求标记为 active 时请求停止。
        val camera = FakeCamera(order, onOpenVideo = { scope.launch { coordinator.stop() } })
        val wakeLock = FakeWakeLock(order)
        coordinator = newCoordinator(order, camera, wakeLock, scope)
        scope.observeTerminal(coordinator, order, camera, wakeLock)

        coordinator.start(FakeOwner())
        runCurrent()

        assertFalse(camera.stopBeforeActive)
        assertEquals(1, camera.stopCalls)
        assertTrue(order.indexOf("openVideo") < order.indexOf("stopRecording"))
        camera.signals.send(RecordingSignal.Finalized(partial, 0))
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertTerminalReleasedOnce(order, wakeLock, camera)
        scope.cancel()
    }

    @Test
    fun `调用方 job 在 Finalize 中被取消仍发布终态并释放资源`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, scope)
        scope.observeTerminal(coordinator, order, camera, wakeLock)

        coordinator.start(FakeOwner())
        runCurrent()
        camera.signals.send(RecordingSignal.Started)
        runCurrent()

        val caller: Job = launch { coordinator.stop() }
        runCurrent()
        assertEquals(RecordingPhase.FINALIZING, coordinator.state.value.phase)
        caller.cancel()
        runCurrent()

        camera.signals.send(RecordingSignal.Finalized(partial, 0))
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertTerminalReleasedOnce(order, wakeLock, camera)
        scope.cancel()
    }

    @Test
    fun `协调者作用域在 Finalize 中被取消仍完成 NonCancellable 收尾`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val order = mutableListOf<String>()
        val camera = FakeCamera(order)
        val wakeLock = FakeWakeLock(order)
        val coordinator = newCoordinator(order, camera, wakeLock, scope)

        coordinator.start(FakeOwner())
        runCurrent()
        camera.signals.send(RecordingSignal.Started)
        runCurrent()
        coordinator.stop()
        runCurrent()
        assertEquals(RecordingPhase.FINALIZING, coordinator.state.value.phase)

        scope.cancel()
        runCurrent()

        assertEquals(RecordingPhase.FAILED, coordinator.state.value.phase)
        assertEquals(1, wakeLock.releases)
        assertEquals(1, order.count { it == "releaseCamera" })
        assertFalse(wakeLock.held)
        assertFalse(camera.recordingActive)
    }
}
