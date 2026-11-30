package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.Shot
import kotlinx.coroutines.CancellationException

/** 把两路独立拍照结果汇总成可落盘的产物；取消永远向上传递。 */
object CaptureResultAggregator {

    fun aggregate(primary: Result<Shot>, secondary: Result<Shot>): CapturePairResult {
        rethrowCancellation(primary)
        rethrowCancellation(secondary)
        val primaryShot = primary.getOrNull()
        val secondaryShot = secondary.getOrNull()
        return when {
            primaryShot != null && secondaryShot != null ->
                CapturePairResult.Both(primaryShot, secondaryShot)

            primaryShot != null -> CapturePairResult.PrimaryOnly(primaryShot)
            secondaryShot != null -> CapturePairResult.SecondaryOnly(secondaryShot)
            else -> CapturePairResult.Failed
        }
    }

    /** 单路落盘时取出的那一帧；Both 由调用方走双图合成，这里返回主画面。 */
    fun singleOf(result: CapturePairResult): Shot? = when (result) {
        is CapturePairResult.Both -> result.primary
        is CapturePairResult.PrimaryOnly -> result.primary
        is CapturePairResult.SecondaryOnly -> result.secondary
        CapturePairResult.Failed -> null
    }

    private fun rethrowCancellation(result: Result<Shot>) {
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
    }
}
