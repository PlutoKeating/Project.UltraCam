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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 录像会话的进程级协调者：Service 是绑定 owner，页面只是 Surface 的提供者。
 *
 * - start/stop 由同一把 Mutex 串行化，Finalize 只消费一次；
 * - 停止请求先进入 FINALIZING，只有 CameraX Finalize 与持久化都结束才进入终态并释放资源；
 * - 终态流程在协调者自己的 [scope] 中运行，调用方 job 被取消也不会打断收尾；
 * - 自发 Finalize（存储满/相机错误）无需等待用户点停止，也会走到终态并释放 Service；
 * - pending request 留在进程内，不塞进 Intent；null intent 不会恢复录制。
 */
class RecordingSessionCoordinator(
    private val controller: RecordingCameraPort,
    private val persistence: RecordingPersistence,
    private val notifications: RecordingNotificationFactory,
    private val wakeLock: RecordingWakeLockPort,
    private val inspector: VideoPlaybackInspector? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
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

    private data class StartResult(
        val session: ActiveSession,
        val completionPending: Boolean,
    )

    private val mutex = Mutex()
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
        if (!enqueue(pair, layout, withAudio)) return
        ContextCompat.startForegroundService(
            context.applicationContext,
            Intent(context.applicationContext, CameraRecordingService::class.java),
        )
    }

    /** 只保存请求、不启动 Service；Service 重启后的 start 与 JVM 单测共用这段入口。 */
    internal fun enqueue(pair: ConcurrentPair?, layout: CompositeLayout, withAudio: Boolean): Boolean {
        val phase = mutableState.value.phase
        if (phase != RecordingPhase.IDLE && !RecordingStateReducer.isTerminal(phase)) return false
        pending = PendingRequest(pair, layout, withAudio)
        return true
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
        // active、采集 job 与 Stop 补发判断必须在同一把锁里完成：
        // 否则 stop() 可能落在「setup 已解锁、active 尚未赋值」的窗口里而丢失。
        val started = try {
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
                val created = withContext(NonCancellable) {
                    persistence.newPartial(capturedAtMillis, request.withAudio).also {
                        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(it.file))
                        publish()
                    }
                }
                currentCoroutineContext().ensureActive()
                // Service 是 LifecycleOwner；页面仍附着时 Controller 自动复用它的 SurfaceProvider。
                controller.openVideo(owner, request.pair, request.layout)
                val session = ActiveSession(created, capturedAtMillis, request, owner, finalize)
                active = session
                collectJob = scope.launch { collectSignals(session) }
                val pendingCompletion = stopRequested && !completionLaunched
                if (pendingCompletion) completionLaunched = true
                StartResult(session, pendingCompletion)
            }
        } catch (error: CancellationException) {
            failStart(error)
            throw error
        } catch (error: Throwable) {
            failStart(error)
            return
        } ?: return

        if (started.completionPending) scope.launch { runCompletion(started.session) }
    }

    private suspend fun collectSignals(session: ActiveSession) {
        val request = session.request
        try {
            controller.startRecording(session.partial.file, request.withAudio).collect { signal ->
                mutex.withLock {
                    machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(signal))
                    // 终态不在这里发布：统一由 finishAndPublish 在释放资源之后发布。
                    if (!RecordingStateReducer.isTerminal(machine.state.phase)) publish()
                }
                if (signal is RecordingSignal.Finalized) onFinalizedFromCollector(session, signal)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            stopAfterCollectorFailure(session)
        }
    }

    /** 处理器/信号流失败只请求 CameraX 停止；真正的 Finalize 仍须由 CameraX 发出。 */
    private suspend fun stopAfterCollectorFailure(session: ActiveSession) {
        val launchCompletion = mutex.withLock {
            if (active !== session || RecordingStateReducer.isTerminal(machine.state.phase)) {
                false
            } else {
                stopRequested = true
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
                publish()
                notifications.update(machine.state)
                if (completionLaunched) false else { completionLaunched = true; true }
            }
        }
        if (launchCompletion) scope.launch { runCompletion(session) }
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
            // 早到的自发 Finalize 可能已把这次 Stop 直接裁决成 FAILED；
            // 终态必须等 finish() 释放资源之后才发布。
            if (!RecordingStateReducer.isTerminal(machine.state.phase)) {
                publish()
                notifications.update(machine.state)
            }
            active
        } ?: return

        launchCompletion(session)
    }

    /** 在协调者自己的作用域启动终态流程；重复 stop 不会重复 Finalize。 */
    private suspend fun launchCompletion(session: ActiveSession) {
        val mine = mutex.withLock {
            if (completionLaunched) false else { completionLaunched = true; true }
        }
        if (mine) scope.launch { runCompletion(session) }
    }

    /** 发出停止请求并等待 Finalize；等待超时按 FAILED 保留 partial。 */
    private suspend fun runCompletion(session: ActiveSession) {
        try {
            controller.stopRecording()
        } catch (error: CancellationException) {
            // 调用方取消不能中断终态；收尾在 finish() 的 NonCancellable 中完成。
        } catch (error: Throwable) {
            // 自发 Finalize 已把 recording 置空；停止请求失败也继续走终态，保住 partial。
        }

        val finalized = try {
            withTimeout(FINALIZE_TIMEOUT_MS) { session.finalize.await() }
        } catch (error: TimeoutCancellationException) {
            finishAndPublish(RecordingEvent.FinalizeTimedOut)
            return
        } catch (error: CancellationException) {
            finishAndPublish(
                RecordingEvent.PersistenceFailed("录像结束被中断，原始片段已保留"),
            )
            return
        }
        completeAfterFinalize(session, finalized)
    }

    /** 唯一的 Finalize 落盘/终态出口；重放早到 Finalize，然后持久化或进入 FAILED。 */
    private suspend fun completeAfterFinalize(
        session: ActiveSession,
        finalized: RecordingSignal.Finalized,
    ) {
        val failed = mutex.withLock {
            val phase = machine.state.phase
            if (phase == RecordingPhase.STARTING || phase == RecordingPhase.RECORDING) {
                // 自发 Finalize 早于 Stop：Stop 会重放暂存的信号（错误→FAILED，成功→FINALIZING）。
                // 只改记忆，不在此发布终态。
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
            }
            if (
                !RecordingStateReducer.isTerminal(machine.state.phase) &&
                finalized.errorCode != 0 &&
                machine.state.phase == RecordingPhase.FINALIZING
            ) {
                machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(finalized))
            }
            machine.state.phase == RecordingPhase.FAILED
        }

        if (failed) {
            // reducer 已按首个失败原因进入 FAILED，outputFile 仍指向可恢复的 partial。
            finishAndPublish()
            return
        }

        val ready = try {
            persistence.finalizeReady(finalized.file)
        } catch (error: CancellationException) {
            finishAndPublish(RecordingEvent.PersistenceFailed("录像发布被中断，原始片段已保留"))
            return
        } catch (error: Throwable) {
            finishAndPublish(RecordingEvent.PersistenceFailed(error.message ?: "录像发布失败"))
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
            finishAndPublish(RecordingEvent.PersistenceFailed("录像发布被中断，原始片段已保留"))
            return
        } catch (error: Throwable) {
            finishAndPublish(RecordingEvent.PersistenceFailed(error.message ?: "录像发布失败"))
            return
        }

        finishAndPublish(RecordingEvent.Persisted(ready))
    }

    /**
     * 终态统一出口：先落定状态机、再释放 wake lock/通知/相机，最后才发布 SAVED/FAILED。
     * 页面只有看到终态才会用自己的 owner 重开预览，因此发布顺序就是资源所有权交接点。
     */
    private suspend fun finishAndPublish(event: RecordingEvent? = null) = withContext(NonCancellable) {
        if (event != null) {
            mutex.withLock { machine = RecordingStateReducer.reduce(machine, event) }
        }
        finish()
        mutex.withLock { publish() }
    }

    /** 绑定或创建 partial 失败：同样进入终态并释放资源，不留悬挂的 wake lock。 */
    private suspend fun failStart(error: Throwable) = withContext(NonCancellable) {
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
        }
        finishAndPublish()
    }

    /** 只在终态释放 wake lock/通知/Service 并解绑相机。 */
    private suspend fun finish() = withContext(NonCancellable) {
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
