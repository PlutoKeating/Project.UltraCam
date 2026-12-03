package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.ConcurrentStillFrame
import com.ultracam.app.core.camera.ConcurrentStillResult
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Shot
import com.ultracam.app.core.render.HdrInspection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

enum class OriginalIssue { MISSING, NO_GAIN_MAP, INSPECT_FAILED, SAVE_FAILED }

/** A callback can start settlement before camera close; the eventual capture return only joins it. */
internal class DurableSettlement<T>(
    private val scope: CoroutineScope,
    private val onFailure: (Throwable) -> Unit = {},
    private val settle: suspend (T) -> Unit,
) {
    private val claimed = AtomicBoolean(false)
    private val completion = CompletableDeferred<Result<Unit>>()
    private val settlementContext = scope.coroutineContext.minusKey(Job)

    fun launch(value: T): Boolean {
        if (!claimed.compareAndSet(false, true)) return false
        val owner = SupervisorJob()
        val task = CoroutineScope(settlementContext + owner).launch {
            val outcome = runCatching {
                withContext(NonCancellable) { settle(value) }
            }
            outcome.exceptionOrNull()?.let(onFailure)
            completion.complete(outcome)
        }
        task.invokeOnCompletion { owner.complete() }
        return true
    }

    suspend fun launchOrAwait(value: T) {
        launch(value)
        completion.await()
    }
}

internal suspend fun routeStill(
    result: ConcurrentStillResult, onUnsubmitted: suspend () -> Unit,
    onSubmitted: suspend (Map<LensRole, ConcurrentStillFrame>) -> Unit,
    onCloseUnconfirmed: suspend () -> Unit,
) {
    when {
        result.canFallback -> onUnsubmitted()
        result.submittedRoles.isNotEmpty() -> withContext(NonCancellable) { onSubmitted(result.frames) }
        else -> onCloseUnconfirmed()
    }
}

internal data class HdrSettlement(
    val shots: Map<LensRole, Shot>, val issues: Map<LensRole, OriginalIssue>,
)

internal suspend fun settleHdr(
    frames: Map<LensRole, ConcurrentStillFrame>, inspect: suspend (ByteArray) -> HdrInspection,
    save: suspend (ConcurrentStillFrame) -> Unit,
): HdrSettlement {
    val shots = mutableMapOf<LensRole, Shot>()
    val issues = mutableMapOf<LensRole, OriginalIssue>()
    for (role in LensRole.entries) {
        val frame = frames[role]
        if (frame == null) {
            issues[role] = OriginalIssue.MISSING
            continue
        }
        val inspection = try {
            inspect(frame.bytes)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            issues[role] = OriginalIssue.INSPECT_FAILED
            continue
        }
        if (inspection.width <= 0 || inspection.height <= 0) {
            issues[role] = OriginalIssue.MISSING
            continue
        }
        shots[role] = Shot(frame.bytes, frame.size, role)
        if (!inspection.hasGainMap) issues[role] = OriginalIssue.NO_GAIN_MAP
        else if (!saveOriginal { save(frame) }) issues[role] = OriginalIssue.SAVE_FAILED
    }
    return HdrSettlement(shots, issues)
}

internal suspend fun saveOriginal(save: suspend () -> Unit): Boolean = try {
    save(); true
} catch (cancel: CancellationException) { throw cancel }
catch (_: Exception) { false }
