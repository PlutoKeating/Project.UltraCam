package com.ultracam.app.core.storage

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 验证 coroutines-test 在 core:storage 的 JVM 测试源集中可用。 */
class StorageTestInfrastructureSmokeTest {

    @Test
    fun coroutinesTestAdvancesVirtualTimeWithoutWaiting() = runTest {
        val startedAt = currentTime
        delay(1_000L)
        assertEquals(startedAt + 1_000L, currentTime)
    }
}
