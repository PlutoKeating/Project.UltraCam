package com.ultracam.app.core.camera

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.PartialRecording
import com.ultracam.app.core.model.RecordingMetadata
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.VideoPlaybackInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * 录像会话的进程级协调者：Service 是绑定 owner，页面只是 Surface 的提供者。
 *
 * - start/stop 由同一把 Mutex 串行化，Finalize 只消费一次；
 * - 停止请求先进入 FINALIZING，只有 CameraX Finalize 与持久化都结束才进入终态并释放资源；
 * - 自发 Finalize（存储满/相机错误）无需等待用户点停止，也会走到终态并释放 Service；
 * - pending request 留在进程内，不塞进 Intent；null intent 不会恢复录制。
 */
class RecordingSessionCoordinator(
    private val controller: CameraController,
    private val persistence: RecordingPersistence,
    private val notifications: RecordingNotificationFactory,
    private val wakeLock: RecordingWakeLock,
    private val inspector: VideoPlaybackInspector? = null,
) {

    private data class PendingRequest(
        val pair: ConcurrentPair?,
        val layout: CompositeLayout,
        val withAudio: Boolean,
    )

    private data class ActiveSession(
        val partial: PartialRecording,
        val capturedAtMillis: Long,
        val request: PendingRequest,
        val owner: LifecycleOwner,
        val finalize: CompletableDeferred<RecordingSignal.Finalized>,
    )

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var machine = RecordingStateReducer.initial()
    private val mutableState = MutableStateFlow(machine.state)
    val state: StateFlow<RecordingState> = mutableState.asStateFlow()

    @Volatile
    private var pending: PendingRequest? = null
    private var active: ActiveSession? = null
    private var collectJob: Job? = null
    private var stopRequested = false
    private var completionLaunched = false

    /** 从可见页面调用：保存进程内请求并启动前台 Service。 */
    fun launch(context: Context, pair: ConcurrentPair?, layout: CompositeLayout, withAudio: Boolean) {
        val phase = mutableState.value.phase
        if (phase != RecordingPhase.IDLE && !RecordingStateReducer.isTerminal(phase)) return
        pending = PendingRequest(pair, layout, withAudio)
        ContextCompat.startForegroundService(
            context.applicationContext,
            Intent(context.applicationContext, CameraRecordingService::class.java),
        )
    }

    suspend fun onPageAttached() = mutex.withLock {
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PageAttached)
    }

    suspend fun onPageDetached() = mutex.withLock {
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PageDetached)
    }

    /** 由前台 Service 在 startForeground 之后调用；没有 pending request 时不恢复任何录制。 */
    suspend fun start(owner: LifecycleOwner) {
        val request = pending ?: return
        pending = null
        val finalize = CompletableDeferred<RecordingSignal.Finalized>()
        val capturedAtMillis = System.currentTimeMillis()
        val partial = try {
            mutex.withLock {
                val phase = machine.state.phase
                if (phase != RecordingPhase.IDLE && !RecordingStateReducer.isTerminal(phase)) {
                    return@withLock null
                }
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
                stopRequested = false
                completionLaunched = false
                publish()
                wakeLock.acquire()
                notifications.update(machine.state)
                val created = persistence.newPartial(capturedAtMillis, request.withAudio)
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(created.file))
                publish()
                // Service 是 LifecycleOwner；页面仍附着时 Controller 自动复用它的 SurfaceProvider。
                controller.openVideo(owner, request.pair, request.layout)
                created
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failStart(error)
            return
        } ?: return

        val session = ActiveSession(partial, capturedAtMillis, request, owner, finalize)
        mutex.withLock { active = session }
        collectJob = scope.launch {
            try {
                controller.startRecording(partial.file, request.withAudio).collect { signal ->
                    mutex.withLock {
                        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(signal))
                        publish()
                    }
                    if (signal is RecordingSignal.Finalized) onFinalizedFromCollector(session, signal)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutex.withLock {
                    machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
                    machine = RecordingStateReducer.reduce(
                        machine,
                        RecordingEvent.PersistenceFailed(error.message ?: "开始录制失败"),
                    )
                    publish()
                }
                onFinalizedFromCollector(session, RecordingSignal.Finalized(partial.file, errorCode = 1))
            }
        }
    }

    /**
     * 采集端收到 Finalize：deferred 一律完成（供 stop() 等待）。
     * 若此前没有停止请求，则自发结束也必须走到终态并释放资源，不能等用户再点一次。
     */
    private suspend fun onFinalizedFromCollector(
        session: ActiveSession,
        signal: RecordingSignal.Finalized,
    ) {
        session.finalize.complete(signal)
        val proactive = mutex.withLock {
            if (stopRequested || completionLaunched) {
                false
            } else {
                completionLaunched = true
                true
            }
        }
        if (proactive) scope.launch { completeAfterFinalize(session, signal) }
    }

    /** 通知停止与页面停止共用这一个入口；重复调用只会产生一次 Finalize。 */
    suspend fun stop() {
        val session = mutex.withLock {
            val phase = machine.state.phase
            if (phase != RecordingPhase.STARTING && phase != RecordingPhase.RECORDING) {
                return@withLock null
            }
            stopRequested = true
            machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
            publish()
            notifications.update(machine.state)
            active
        } ?: return

        val mine = mutex.withLock {
            if (completionLaunched) false else { completionLaunched = true; true }
        }
        if (!mine) return // 自发 Finalize 已启动终态流程，不重复 Finalize。
        runCompletion(session)
    }

    /** 发出停止请求并等待 Finalize；等待超时按 FAILED 保留 partial。 */
    private suspend fun runCompletion(session: ActiveSession) {
        try {
            controller.stopRecording()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // 自发 Finalize 已把 recording 置空；停止请求失败也继续走终态，保住 partial。
        }

        val finalized = try {
            withTimeout(FINALIZE_TIMEOUT_MS) { session.finalize.await() }
        } catch (error: TimeoutCancellationException) {
            mutex.withLock {
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.FinalizeTimedOut)
                publish()
            }
            finish()
            return
        } catch (error: CancellationException) {
            throw error
        }
        completeAfterFinalize(session, finalized)
    }

    /** 唯一的 Finalize 落盘/终态出口；重放早到 Finalize，然后持久化或进入 FAILED。 */
    private suspend fun completeAfterFinalize(
        session: ActiveSession,
        finalized: RecordingSignal.Finalized,
    ) {
        mutex.withLock {
            val phase = machine.state.phase
            if (phase == RecordingPhase.STARTING || phase == RecordingPhase.RECORDING) {
                // 自发 Finalize 早于 Stop：Stop 会重放暂存的信号（错误→FAILED，成功→FINALIZING）。
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
                publish()
            }
        }

        if (finalized.errorCode != 0) {
            // reducer 已据 errorCode 进入 FAILED，outputFile 仍指向可恢复的 partial。
            finish()
            return
        }

        val ready = try {
            persistence.finalizeReady(finalized.file)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failPersistence(error)
            return
        }

        try {
            val info = inspector?.inspect(ready)
            val metadata = RecordingMetadata(
                captureId = session.partial.captureId,
                capturedAtMillis = session.capturedAtMillis,
                width = info?.width ?: 0,
                height = info?.height ?: 0,
                hasAudio = session.request.withAudio,
            )
            persistence.publishReady(ready, metadata)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failPersistence(error)
            return
        }

        // 先释放相机，再发布终态；页面观察终态后用自己的 owner 重开预览。
        finish()
        mutex.withLock {
            machine = RecordingStateReducer.reduce(machine, RecordingEvent.Persisted(ready))
            publish()
        }
    }

    private suspend fun failPersistence(error: Throwable) {
        mutex.withLock {
            machine = RecordingStateReducer.reduce(
                machine,
                RecordingEvent.PersistenceFailed(error.message ?: "录像发布失败"),
            )
            publish()
        }
        finish()
    }

    /** 绑定或创建 partial 失败：同样进入终态并释放资源，不留悬挂的 wake lock。 */
    private suspend fun failStart(error: Throwable) {
        mutex.withLock {
            if (machine.state.phase == RecordingPhase.STARTING) {
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
            }
            if (machine.state.phase == RecordingPhase.FINALIZING) {
                machine = RecordingStateReducer.reduce(
                    machine,
                    RecordingEvent.PersistenceFailed(error.message ?: "无法开始录制"),
                )
            }
            publish()
            wakeLock.release()
            notifications.hide()
        }
        controller.release()
    }

    /** 只在终态释放 wake lock/通知/Service 并解绑相机。 */
    private suspend fun finish() {
        mutex.withLock {
            active = null
            pending = null
            wakeLock.release()
            notifications.hide()
        }
        collectJob?.cancel()
        collectJob = null
        controller.release()
        // 不在这里用 Service owner 重绑：CaptureViewModel 观察终态后会用页面 owner 调
        // openSession()，避免把预览挂在正要 stopSelf 的 Service 上。
    }

    private fun publish() {
        mutableState.value = machine.state
    }

    private companion object {
        const val FINALIZE_TIMEOUT_MS = 20_000L
    }
}
