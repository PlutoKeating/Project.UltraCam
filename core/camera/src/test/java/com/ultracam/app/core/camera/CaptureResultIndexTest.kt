package com.ultracam.app.core.camera

import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget
import com.ultracam.app.core.model.RawCaptureResult
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CaptureResultIndex] 是 RAW 配对的核心：`ImageProxy.getImageInfo().getTimestamp()`
 * 必须精确命中同一帧的 `TotalCaptureResult` 的 `SENSOR_TIMESTAMP`，不能退化成
 * “拿最近一次回调”。泛型参数让 JVM 测试不必构造 Android 框架的
 * `TotalCaptureResult`，生产代码仍以 `CaptureResultIndex<TotalCaptureResult>` 使用。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureResultIndexTest {

    @Test
    fun `乱序到达的 101 与 102 都能按自身时间戳取回`() = runTest {
        val index = CaptureResultIndex<String>()
        assertEquals(CaptureResultAdmission.STORED, index.put("back", 102, "frame-102"))
        assertEquals(CaptureResultAdmission.STORED, index.put("back", 101, "frame-101"))

        assertEquals("frame-101", index.await("back", 101, 1_000))
        assertEquals("frame-102", index.await("back", 102, 1_000))
    }

    @Test
    fun `等待中的时间戳被精确唤醒且不同帧互不串扰`() = runTest {
        val index = CaptureResultIndex<String>()
        val first = async { index.await("back", 101, 1_000) }
        runCurrent()
        assertEquals(listOf(CaptureFrameKey("back", 101)), index.pendingKeys())

        assertEquals(CaptureResultAdmission.STORED, index.put("back", 102, "frame-102"))
        assertEquals(CaptureResultAdmission.STORED, index.put("back", 101, "frame-101"))

        assertEquals("frame-101", first.await())
        assertEquals("frame-102", index.await("back", 102, 1_000))
    }

    @Test
    fun `重复结果被诊断为 DUPLICATE 且保留第一次的帧`() = runTest {
        val index = CaptureResultIndex<String>()
        assertEquals(CaptureResultAdmission.STORED, index.put("back", 101, "first"))
        assertEquals(CaptureResultAdmission.DUPLICATE, index.put("back", 101, "second"))

        assertEquals("first", index.await("back", 101, 1_000))

        // 已经交付过的帧再回来仍是重复，不能冒充新帧。
        assertEquals(CaptureResultAdmission.DUPLICATE, index.put("back", 101, "third"))
    }

    @Test
    fun `超时后的迟到结果被诊断为 LATE 而不生成可用帧`() = runTest {
        val index = CaptureResultIndex<String>()
        val error = runCatching { index.await("back", 101, 25) }.exceptionOrNull()

        assertTrue("超时必须抛 CaptureResultTimeoutException", error is CaptureResultTimeoutException)
        error as CaptureResultTimeoutException
        assertEquals("back", error.cameraId)
        assertEquals(101L, error.timestampNanos)
        assertEquals(25L, error.timeoutMillis)
        assertTrue("超时后不能留下等待者", index.pendingKeys().isEmpty())
        assertTrue("超时不能产生已存帧", index.storedKeys().isEmpty())

        assertEquals(CaptureResultAdmission.LATE, index.put("back", 101, "late"))
        assertEquals(CaptureResultAdmission.LATE, index.put("back", 101, "late-again"))
    }

    @Test
    fun `错误 cameraId 不能取走另一台相机的同时间戳结果`() = runTest {
        val index = CaptureResultIndex<String>()
        assertEquals(CaptureResultAdmission.STORED, index.put("back", 101, "back-frame"))

        val error = runCatching { index.await("front", 101, 25) }.exceptionOrNull()
        assertTrue(error is CaptureResultTimeoutException)
        assertTrue("错误 cameraId 等待失败后不能残留等待者", index.pendingKeys().isEmpty())

        // 原始结果没有被错误相机消费。
        assertEquals("back-frame", index.await("back", 101, 1_000))
    }

    @Test
    fun `取消等待会移除等待者并继续向上传播取消`() = runTest {
        val index = CaptureResultIndex<String>()
        val job = launch { index.await("back", 101, 60_000) }
        runCurrent()
        assertEquals(listOf(CaptureFrameKey("back", 101)), index.pendingKeys())

        job.cancel()
        job.join()

        assertTrue("取消后不能留下等待者", index.pendingKeys().isEmpty())
        assertTrue("取消不等于超时，不能把帧标记为迟到", index.put("back", 101, "arrived") == CaptureResultAdmission.STORED)
    }

    @Test
    fun `顺序双 RAW 第一路成功第二路失败时保留已成功结果`() = runTest {
        val back = RawCameraTarget("0", LensRole.BACK)
        val front = RawCameraTarget("1", LensRole.FRONT)
        val captured = RawCaptureResult(
            dng = byteArrayOf(1, 2, 3),
            cameraId = "0",
            role = LensRole.BACK,
            timestampNanos = 101,
            size = ImageSize(4, 3),
        )

        val error = runCatching {
            captureRawSequentially(
                targets = listOf(back, front),
                capture = { target ->
                    if (target.role == LensRole.FRONT) error("前置 RAW 失败")
                    captured
                },
            )
        }.exceptionOrNull()

        assertTrue("部分失败必须是 RawCaptureBatchFailure", error is RawCaptureBatchFailure)
        error as RawCaptureBatchFailure
        assertEquals(listOf(captured), error.captured)
        assertEquals(front, error.failedTarget)
        assertEquals(RawCaptureFailureStage.CAPTURE, error.stage)
        assertEquals("前置 RAW 失败", error.cause?.message)
    }

    @Test
    fun `顺序双 RAW 每成功一路立即交给调用方保存`() = runTest {
        val back = RawCameraTarget("0", LensRole.BACK)
        val front = RawCameraTarget("1", LensRole.FRONT)
        val saved = mutableListOf<String>()
        val results = captureRawSequentially(
            targets = listOf(back, front),
            capture = { target ->
                RawCaptureResult(
                    dng = byteArrayOf(target.role.ordinal.toByte()),
                    cameraId = target.cameraId,
                    role = target.role,
                    timestampNanos = 100L + target.role.ordinal,
                    size = ImageSize(2, 2),
                )
            },
            onCaptured = { result -> saved += result.cameraId },
        )

        assertEquals(listOf("0", "1"), saved)
        assertEquals(listOf("0", "1"), results.map { it.cameraId })
    }

    @Test
    fun `第二路保存失败时报告已经保存的第一路`() = runTest {
        val back = RawCameraTarget("0", LensRole.BACK)
        val front = RawCameraTarget("1", LensRole.FRONT)
        val saved = mutableListOf<LensRole>()

        val error = runCatching {
            captureRawSequentially(
                targets = listOf(back, front),
                capture = { target ->
                    RawCaptureResult(
                        dng = byteArrayOf(target.role.ordinal.toByte()),
                        cameraId = target.cameraId,
                        role = target.role,
                        timestampNanos = 200L + target.role.ordinal,
                        size = ImageSize(2, 2),
                    )
                },
                onCaptured = { result ->
                    if (result.role == LensRole.FRONT) error("第二路落库失败")
                    saved += result.role
                },
            )
        }.exceptionOrNull()

        assertTrue("保存失败必须包成批次失败，实际：$error", error is RawCaptureBatchFailure)
        error as RawCaptureBatchFailure
        assertEquals("只有第一路真正保存成功", listOf(LensRole.BACK), saved)
        assertEquals(1, error.captured.size)
        assertEquals(LensRole.BACK, error.captured.single().role)
        assertEquals(front, error.failedTarget)
        assertEquals(RawCaptureFailureStage.SAVE, error.stage)
        assertEquals("第二路落库失败", error.cause?.message)
    }
}
