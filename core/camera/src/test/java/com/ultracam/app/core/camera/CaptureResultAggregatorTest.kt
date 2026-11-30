package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Shot
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureResultAggregatorTest {

    private fun shot(role: LensRole, tag: String) = Shot(
        jpeg = tag.toByteArray(),
        size = ImageSize(8, 6),
        role = role,
    )

    private val primary = shot(LensRole.BACK, "primary")
    private val secondary = shot(LensRole.FRONT, "secondary")
    private val failure = IllegalStateException("camera failed")

    @Test
    fun `两路成功保留两张且 singleOf 给出主画面`() {
        val result = CaptureResultAggregator.aggregate(
            Result.success(primary),
            Result.success(secondary),
        )
        assertTrue(result is CapturePairResult.Both)
        val both = result as CapturePairResult.Both
        assertSame(primary, both.primary)
        assertSame(secondary, both.secondary)
        assertSame(primary, CaptureResultAggregator.singleOf(result))
    }

    @Test
    fun `副路失败保留主画面`() {
        val result = CaptureResultAggregator.aggregate(
            Result.success(primary),
            Result.failure(failure),
        )
        assertTrue(result is CapturePairResult.PrimaryOnly)
        assertSame(primary, CaptureResultAggregator.singleOf(result))
    }

    @Test
    fun `主路失败保留副画面`() {
        val result = CaptureResultAggregator.aggregate(
            Result.failure(failure),
            Result.success(secondary),
        )
        assertTrue(result is CapturePairResult.SecondaryOnly)
        assertSame(secondary, CaptureResultAggregator.singleOf(result))
    }

    @Test
    fun `两路失败没有可用帧`() {
        val result = CaptureResultAggregator.aggregate(
            Result.failure(failure),
            Result.failure(failure),
        )
        assertSame(CapturePairResult.Failed, result)
        assertNull(CaptureResultAggregator.singleOf(result))
    }

    @Test
    fun `主路取消不被转成 Failed`() {
        val cancellation = CancellationException("cancelled")
        val thrown = assertThrows(CancellationException::class.java) {
            CaptureResultAggregator.aggregate(
                Result.failure(cancellation),
                Result.success(secondary),
            )
        }
        assertSame(cancellation, thrown)
    }

    @Test
    fun `副路取消不被转成 Failed`() {
        val cancellation = CancellationException("cancelled")
        val thrown = assertThrows(CancellationException::class.java) {
            CaptureResultAggregator.aggregate(
                Result.success(primary),
                Result.failure(cancellation),
            )
        }
        assertSame(cancellation, thrown)
    }
}
