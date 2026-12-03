package com.ultracam.app.core.camera

import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import java.io.File

/**
 * 驱动录像状态机的输入。Signal 来自 CameraX，其余来自 coordinator 的
 * 请求与持久化结果；页面 attach/detach 只改页面附着标记，不改阶段。
 */
sealed interface RecordingEvent {
    data object Start : RecordingEvent
    data class PartialReady(val file: File) : RecordingEvent
    data class Signal(val signal: RecordingSignal) : RecordingEvent
    data object Stop : RecordingEvent
    data class Persisted(val file: File) : RecordingEvent
    data class PersistenceFailed(val error: String) : RecordingEvent
    data object FinalizeTimedOut : RecordingEvent
    data object PageDetached : RecordingEvent
    data object PageAttached : RecordingEvent
}

/** 状态机内部记忆；公开的可观测投影是 [state]。 */
data class RecordingMachine(
    val state: RecordingState = RecordingState(RecordingPhase.IDLE, 0L, null, null),
    val partial: File? = null,
    val finalizeSeen: Boolean = false,
    /** Finalize 前收到的双摄处理失败；终态必须保留这个首因。 */
    val processingFailureSeen: Boolean = false,
    val pageAttached: Boolean = false,
    /**
     * 早于停止请求到达的 Finalize（存储满、相机错误等自发结束）。暂存而不改 phase，
     * 等 Stop 时重放：否则 deferred 已完成但 reducer 从未记住，会永久停在 FINALIZING。
     */
    val bufferedFinalize: RecordingSignal.Finalized? = null,
)

/** 纯函数 reducer：只依赖输入，不触碰 Android、IO 或时钟；重复/乱序输入一律幂等。 */
object RecordingStateReducer {

    fun initial(): RecordingMachine = RecordingMachine()

    fun isTerminal(phase: RecordingPhase): Boolean =
        phase == RecordingPhase.SAVED || phase == RecordingPhase.FAILED

    fun reduce(machine: RecordingMachine, event: RecordingEvent): RecordingMachine = when (event) {
        RecordingEvent.Start -> onStart(machine)
        is RecordingEvent.PartialReady -> onPartialReady(machine, event.file)
        is RecordingEvent.Signal -> onSignal(machine, event.signal)
        RecordingEvent.Stop -> onStop(machine)
        is RecordingEvent.Persisted -> onPersisted(machine, event.file)
        is RecordingEvent.PersistenceFailed -> onPersistenceFailed(machine, event.error)
        RecordingEvent.FinalizeTimedOut -> onFinalizeTimedOut(machine)
        RecordingEvent.PageDetached -> machine.copy(pageAttached = false)
        RecordingEvent.PageAttached -> machine.copy(pageAttached = true)
    }

    private fun onStart(machine: RecordingMachine): RecordingMachine {
        val phase = machine.state.phase
        if (phase != RecordingPhase.IDLE && !isTerminal(phase)) return machine
        // 保留 pageAttached：普通录制期间页面一直附着，终态才能用它决定由谁重开预览。
        return machine.copy(
            state = RecordingState(RecordingPhase.STARTING, 0L, null, null),
            partial = null,
            finalizeSeen = false,
            processingFailureSeen = false,
            bufferedFinalize = null,
        )
    }

    private fun onPartialReady(machine: RecordingMachine, file: File): RecordingMachine {
        if (machine.state.phase != RecordingPhase.STARTING || machine.partial != null) return machine
        return machine.copy(
            state = machine.state.copy(outputFile = file),
            partial = file,
        )
    }

    private fun onSignal(machine: RecordingMachine, signal: RecordingSignal): RecordingMachine =
        when (signal) {
            RecordingSignal.Started -> if (machine.state.phase == RecordingPhase.STARTING) {
                machine.copy(state = machine.state.copy(phase = RecordingPhase.RECORDING))
            } else {
                machine
            }

            is RecordingSignal.Status -> if (machine.state.phase == RecordingPhase.RECORDING) {
                machine.copy(
                    state = machine.state.copy(
                        elapsedNanos = maxOf(machine.state.elapsedNanos, signal.elapsedNanos),
                    ),
                )
            } else {
                machine
            }

            RecordingSignal.ProcessingFailed -> onProcessingFailed(machine)
            is RecordingSignal.Finalized -> onFinalized(machine, signal)
        }

    private fun onProcessingFailed(machine: RecordingMachine): RecordingMachine {
        if (
            machine.processingFailureSeen ||
            machine.finalizeSeen ||
            machine.bufferedFinalize != null ||
            isTerminal(machine.state.phase)
        ) return machine
        return when (machine.state.phase) {
            RecordingPhase.STARTING, RecordingPhase.RECORDING, RecordingPhase.FINALIZING ->
                machine.copy(processingFailureSeen = true)

            else -> machine
        }
    }

    private fun onFinalized(machine: RecordingMachine, signal: RecordingSignal.Finalized): RecordingMachine {
        if (
            machine.finalizeSeen ||
            machine.bufferedFinalize != null ||
            isTerminal(machine.state.phase)
        ) return machine
        return when (machine.state.phase) {
            RecordingPhase.FINALIZING -> applyFinalized(machine, signal)
            RecordingPhase.STARTING, RecordingPhase.RECORDING ->
                // 自发 Finalize 早于停止请求：暂存，Stop 时重放，绝不悄悄丢弃。
                machine.copy(bufferedFinalize = signal)

            else -> machine
        }
    }

    private fun applyFinalized(
        machine: RecordingMachine,
        signal: RecordingSignal.Finalized,
    ): RecordingMachine {
        val partial = machine.partial ?: signal.file
        val state = machine.state.copy(outputFile = signal.file)
        return if (machine.processingFailureSeen || signal.processingFailed) {
            processingFailed(machine, state, partial).copy(
                finalizeSeen = true,
                bufferedFinalize = null,
            )
        } else if (signal.errorCode != 0) {
            machine.copy(
                state = state.copy(
                    phase = RecordingPhase.FAILED,
                    error = "录制未能完成（错误码 ${signal.errorCode}）",
                    failure = RecordingFailure.Camera(signal.errorCode),
                ),
                partial = partial,
                finalizeSeen = true,
                bufferedFinalize = null,
            )
        } else {
            // 还在 FINALIZING：等 finalizeReady + publishReady 完成后才进入终态。
            machine.copy(
                state = state,
                partial = partial,
                finalizeSeen = true,
                bufferedFinalize = null,
            )
        }
    }

    private fun onStop(machine: RecordingMachine): RecordingMachine {
        val phase = machine.state.phase
        if (phase != RecordingPhase.STARTING && phase != RecordingPhase.RECORDING) return machine
        var next = machine.copy(
            state = machine.state.copy(
                phase = RecordingPhase.FINALIZING,
                error = null,
                failure = null,
            ),
        )
        // 重放早到的 Finalize：错误直接进 FAILED，成功则标记 finalizeSeen 让持久化继续。
        machine.bufferedFinalize?.let { next = applyFinalized(next, it) }
        return next
    }

    private fun onPersisted(machine: RecordingMachine, file: File): RecordingMachine {
        if (machine.state.phase != RecordingPhase.FINALIZING || !machine.finalizeSeen) return machine
        return machine.copy(
            state = machine.state.copy(
                phase = RecordingPhase.SAVED,
                outputFile = file,
                error = null,
                failure = null,
            ),
        )
    }

    private fun onPersistenceFailed(machine: RecordingMachine, error: String): RecordingMachine {
        if (machine.state.phase != RecordingPhase.FINALIZING) return machine
        if (machine.processingFailureSeen) {
            return processingFailed(machine, machine.state, machine.partial)
        }
        return machine.copy(
            state = machine.state.copy(
                phase = RecordingPhase.FAILED,
                outputFile = machine.partial,
                error = error,
                failure = RecordingFailure.Persistence,
            ),
        )
    }

    private fun onFinalizeTimedOut(machine: RecordingMachine): RecordingMachine {
        if (machine.state.phase != RecordingPhase.FINALIZING) return machine
        if (machine.processingFailureSeen) {
            return processingFailed(machine, machine.state, machine.partial)
        }
        return machine.copy(
            state = machine.state.copy(
                phase = RecordingPhase.FAILED,
                outputFile = machine.partial,
                error = "结束录制超时，原始片段已保留",
                failure = RecordingFailure.FinalizeTimeout,
            ),
        )
    }

    private fun processingFailed(
        machine: RecordingMachine,
        state: RecordingState,
        partial: File?,
    ): RecordingMachine = machine.copy(
        state = state.copy(
            phase = RecordingPhase.FAILED,
            outputFile = partial,
            error = "双摄视频处理失败，原始片段已保留",
            failure = RecordingFailure.Processing,
        ),
        partial = partial,
    )
}
