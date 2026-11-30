package com.ultracam.app.core.camera

import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraSessionLeaseTest {

    @Test
    fun `两个协程并发进入 lease 时最大活跃数为一`() = runBlocking {
        val lease = CameraSessionLease()
        var active = 0
        var maxActive = 0
        val order = mutableListOf<Int>()

        val jobs = (1..2).map { id ->
            launch {
                lease.withLease {
                    active++
                    maxActive = maxOf(maxActive, active)
                    yield()
                    order += id
                    active--
                }
            }
        }
        jobs.joinAll()

        assertEquals(1, maxActive)
        assertEquals(listOf(1, 2), order)
        assertEquals(0, active)
    }
}
