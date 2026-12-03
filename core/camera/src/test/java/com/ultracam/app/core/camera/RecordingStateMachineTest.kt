package com.ultracam.app.core.camera

import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 录像状态机纯 JVM 测试：覆盖停止/Finalize 的幂等性、超时、错误与
 * 页面 detach 不打断录制。不依赖 Android 或 CameraX。
 */
class RecordingStateMachineTest {

    private val partial = File("recordings/partial/uc_1.mp4")
    private val ready = File("recordings/ready/uc_1.mp4")

    private fun startedMachine(): RecordingMachine {
        var machine = RecordingStateReducer.reduce(RecordingStateReducer.initial(), RecordingEvent.Start)
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(partial))
        return RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
    }

    private fun stoppingMachine(): RecordingMachine =
        RecordingStateReducer.reduce(startedMachine(), RecordingEvent.Stop)

    @Test
    fun `完整链路 IDLE STARTING RECORDING FINALIZING SAVED`() {
        var machine = RecordingStateReducer.initial()
        assertEquals(RecordingPhase.IDLE, machine.state.phase)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        assertEquals(RecordingPhase.STARTING, machine.state.phase)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(partial))
        assertSame(partial, machine.state.outputFile)

        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Status(1_250_000_000L)),
        )
        assertEquals(RecordingPhase.STARTING, machine.state.phase)
        assertEquals(0L, machine.state.elapsedNanos)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        assertEquals(RecordingPhase.RECORDING, machine.state.phase)

        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Status(2_500_000_000L)),
        )
        assertEquals(2_500_000_000L, machine.state.elapsedNanos)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
        assertEquals(RecordingPhase.FINALIZING, machine.state.phase)

        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertEquals(RecordingPhase.FINALIZING, machine.state.phase)
        assertSame(partial, machine.state.outputFile)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, machine.state.phase)
        assertSame(ready, machine.state.outputFile)
        assertEquals(null, machine.state.error)
    }

    @Test
    fun `重复 start 与 stop 不重启也不重复 Finalize`() {
        val recording = startedMachine()
        val repeatedStart = RecordingStateReducer.reduce(recording, RecordingEvent.Start)
        assertEquals(RecordingPhase.RECORDING, repeatedStart.state.phase)

        val firstStop = RecordingStateReducer.reduce(recording, RecordingEvent.Stop)
        val secondStop = RecordingStateReducer.reduce(firstStop, RecordingEvent.Stop)
        assertEquals(RecordingPhase.FINALIZING, secondStop.state.phase)
        assertFalse(secondStop.finalizeSeen)

        val firstFinalize = RecordingStateReducer.reduce(
            secondStop,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertTrue(firstFinalize.finalizeSeen)
        val duplicateFinalize = RecordingStateReducer.reduce(
            firstFinalize,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertSame(firstFinalize.state, duplicateFinalize.state)

        val saved = RecordingStateReducer.reduce(firstFinalize, RecordingEvent.Persisted(ready))
        val extraPersist = RecordingStateReducer.reduce(saved, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, extraPersist.state.phase)
        assertSame(saved.state, extraPersist.state)
    }

    @Test
    fun `停止超时进入 FAILED 且 outputFile 保留可恢复 partial`() {
        val timedOut = RecordingStateReducer.reduce(stoppingMachine(), RecordingEvent.FinalizeTimedOut)
        assertEquals(RecordingPhase.FAILED, timedOut.state.phase)
        assertSame(partial, timedOut.state.outputFile)
        assertNotNull(timedOut.state.error)
        assertEquals(RecordingFailure.FinalizeTimeout, timedOut.state.failure)

        // 迟到的 Finalize 不得把 FAILED 改写回终态。
        val late = RecordingStateReducer.reduce(
            timedOut,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertEquals(RecordingPhase.FAILED, late.state.phase)
    }

    @Test
    fun `Finalize 错误进入 FAILED 且 outputFile 保留 partial`() {
        val failed = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 7)),
        )
        assertEquals(RecordingPhase.FAILED, failed.state.phase)
        assertSame(partial, failed.state.outputFile)
        assertNotNull(failed.state.error)
        assertEquals(RecordingFailure.Camera(7), failed.state.failure)
    }

    @Test
    fun `处理失败先发生时成功 Finalize 仍以处理失败终止`() {
        var machine = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(RecordingSignal.ProcessingFailed),
        )
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )

        assertEquals(RecordingPhase.FAILED, machine.state.phase)
        assertSame(partial, machine.state.outputFile)
        assertEquals(RecordingFailure.Processing, machine.state.failure)
        assertTrue(machine.state.error!!.contains("处理"))
    }

    @Test
    fun `Finalize 携带处理失败快照时直接进入 FAILED`() {
        val machine = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(
                RecordingSignal.Finalized(partial, 0, processingFailed = true),
            ),
        )

        assertEquals(RecordingPhase.FAILED, machine.state.phase)
        assertSame(partial, machine.state.outputFile)
        assertEquals(RecordingFailure.Processing, machine.state.failure)
        assertTrue(machine.finalizeSeen)
    }

    @Test
    fun `Finalize 映射在回调时读取处理失败快照且正常路径保持 false`() {
        var processingFailure: Throwable? = null

        val normal = recordingFinalizedSignal(partial, errorCode = 0) { processingFailure }
        processingFailure = IllegalStateException("GL failure")
        val failed = recordingFinalizedSignal(partial, errorCode = 0) { processingFailure }

        assertFalse(normal.processingFailed)
        assertTrue(failed.processingFailed)
    }

    @Test
    fun `首个处理失败不被重复信号或迟到的 CameraX 错误覆盖`() {
        var machine = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(RecordingSignal.ProcessingFailed),
        )
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.ProcessingFailed),
        )
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 7)),
        )

        assertEquals(RecordingPhase.FAILED, machine.state.phase)
        assertEquals(RecordingFailure.Processing, machine.state.failure)
        assertTrue(machine.state.error!!.contains("处理"))
    }

    @Test
    fun `持久化失败进入 FAILED 且 outputFile 回到 partial`() {
        val finalized = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        val failed = RecordingStateReducer.reduce(
            finalized,
            RecordingEvent.PersistenceFailed("发布失败"),
        )
        assertEquals(RecordingPhase.FAILED, failed.state.phase)
        assertSame(partial, failed.state.outputFile)
        assertEquals("发布失败", failed.state.error)
        assertEquals(RecordingFailure.Persistence, failed.state.failure)
    }

    @Test
    fun `乱序与重复 Signal 被忽略`() {
        var machine = RecordingStateReducer.initial()

        // 未开始时 Status / Finalize / Started 都不生效。
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Status(5L)),
        )
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertEquals(RecordingPhase.IDLE, machine.state.phase)
        assertEquals(0L, machine.state.elapsedNanos)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        assertEquals(RecordingPhase.IDLE, machine.state.phase)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        val duplicate = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Started),
        )
        assertSame(machine.state, duplicate.state)

        // Finalize 早于停止请求不得生效。
        val earlyFinalize = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertSame(machine.state, earlyFinalize.state)
        assertFalse(earlyFinalize.finalizeSeen)
    }

    @Test
    fun `页面 detach 与 attach 不改变 RECORDING 状态`() {
        val recording = startedMachine()
        val detached = RecordingStateReducer.reduce(recording, RecordingEvent.PageDetached)
        assertSame(recording.state, detached.state)
        assertEquals(RecordingPhase.RECORDING, detached.state.phase)
        assertFalse(detached.pageAttached)

        val attached = RecordingStateReducer.reduce(detached, RecordingEvent.PageAttached)
        assertSame(recording.state, attached.state)
        assertTrue(attached.pageAttached)
    }

    @Test
    fun `通知停止与页面停止共用同一终态`() {
        // 两个入口都只发 Stop：第二次停止不会开启新的 Finalize。
        val notificationStop = RecordingStateReducer.reduce(startedMachine(), RecordingEvent.Stop)
        val pageStop = RecordingStateReducer.reduce(notificationStop, RecordingEvent.Stop)

        val finalized = RecordingStateReducer.reduce(
            pageStop,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        val saved = RecordingStateReducer.reduce(finalized, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, saved.state.phase)

        val againViaNotification = RecordingStateReducer.reduce(saved, RecordingEvent.Stop)
        val againViaPage = RecordingStateReducer.reduce(againViaNotification, RecordingEvent.Stop)
        assertSame(saved.state, againViaPage.state)
    }

    @Test
    fun `终态后重新 start 开启新一局并清空上一局数据`() {
        var machine = RecordingStateReducer.reduce(
            stoppingMachine(),
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, machine.state.phase)

        val next = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        assertEquals(RecordingPhase.STARTING, next.state.phase)
        assertEquals(0L, next.state.elapsedNanos)
        assertEquals(null, next.state.outputFile)
        assertEquals(null, next.state.error)
        assertFalse(next.finalizeSeen)
    }

    // ------------------------------------------------------- fix round 1 回归

    @Test
    fun `Finalize 早于 Stop 且错误码非零时 Stop 后进入 FAILED 并保留 partial`() {
        val recording = startedMachine()

        // CameraX 自发 Finalize（存储满/相机错误）：先暂存，不改变 RECORDING。
        val early = RecordingStateReducer.reduce(
            recording,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 8)),
        )
        assertEquals(RecordingPhase.RECORDING, early.state.phase)
        assertFalse(early.finalizeSeen)
        assertSame(recording.state, early.state)

        // 用户点停止后重放暂存的 Finalize：必须立即进入 FAILED 且 finalizeSeen。
        val stopped = RecordingStateReducer.reduce(early, RecordingEvent.Stop)
        assertEquals(RecordingPhase.FAILED, stopped.state.phase)
        assertTrue(stopped.finalizeSeen)
        assertSame(partial, stopped.state.outputFile)
        assertNotNull(stopped.state.error)

        // 重复停止/迟到 Finalize 都不改变终态。
        val again = RecordingStateReducer.reduce(stopped, RecordingEvent.Stop)
        val late = RecordingStateReducer.reduce(
            again,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertSame(stopped.state, late.state)
        assertSame(partial, late.state.outputFile)
    }

    @Test
    fun `Finalize 早于 Stop 且成功时 Stop 后可持久化到 SAVED`() {
        val recording = startedMachine()
        val early = RecordingStateReducer.reduce(
            recording,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        assertEquals(RecordingPhase.RECORDING, early.state.phase)
        assertFalse(early.finalizeSeen)

        val stopped = RecordingStateReducer.reduce(early, RecordingEvent.Stop)
        assertEquals(RecordingPhase.FINALIZING, stopped.state.phase)
        assertTrue(stopped.finalizeSeen)

        val saved = RecordingStateReducer.reduce(stopped, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, saved.state.phase)
        assertSame(ready, saved.state.outputFile)
    }

    @Test
    fun `Start 保留 pageAttached 以便终态由页面重开预览`() {
        var machine = RecordingStateReducer.reduce(
            RecordingStateReducer.initial(),
            RecordingEvent.PageAttached,
        )
        assertTrue(machine.pageAttached)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        assertTrue("STARTING 必须记住页面仍附着", machine.pageAttached)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(partial))
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        assertEquals(RecordingPhase.RECORDING, machine.state.phase)
        assertTrue("RECORDING 必须记住页面仍附着", machine.pageAttached)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
        machine = RecordingStateReducer.reduce(
            machine,
            RecordingEvent.Signal(RecordingSignal.Finalized(partial, 0)),
        )
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Persisted(ready))
        assertEquals(RecordingPhase.SAVED, machine.state.phase)
        assertTrue("终态必须保留 pageAttached，供页面 owner 重开预览", machine.pageAttached)
    }
}
