package com.ultracam.app.core.camera

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DualVideoLifecycleTest {

    @Test
    fun `first frame failure is published before recording and retained across rebind`() {
        val state = DualVideoFailureState()
        val session = state.beginSession()
        val contextLost = IllegalStateException("first frame failed")
        val producer = DualVideoFailure { error -> state.report(session, error) }

        producer.record(contextLost)

        val event = state.failure.value!!
        assertEquals(session, event.sessionId)
        assertSame(contextLost, event.cause)
        state.beginSession()
        assertSame(event, state.failure.value)
        assertTrue(state.acknowledge(event))
        assertNull(state.failure.value)
    }

    @Test
    fun `EGL initialization failure rejects input exactly once and reaches failure callback`() {
        val contextLost = IllegalStateException("eglInitialize failed")
        var rejections = 0
        var observed: Throwable? = null

        runDualVideoCallback(onFailure = { observed = it }) {
            runDualVideoInputProvision(reject = { rejections++ }) {
                throw contextLost
            }
        }

        assertEquals(1, rejections)
        assertSame(contextLost, observed)
    }

    @Test
    fun `GL cleanup returns every resource and reports context loss without escaping callback`() {
        val contextLost = IllegalStateException("EGL context lost")
        val released = mutableListOf<String>()
        var observed: Throwable? = null

        runDualVideoCallback(onFailure = { observed = it }) {
            releaseDualVideoResources(
                { released += "egl"; throw contextLost },
                { released += "surface" },
                { released += "texture" },
                { released += "count" },
            )
        }

        assertEquals(listOf("egl", "surface", "texture", "count"), released)
        assertSame(contextLost, observed)
    }

    @Test
    fun `processor failure remains observable when it happens before recording`() = runTest {
        val failures = DualVideoFailure()
        val contextLost = IllegalStateException("EGL context lost")

        assertTrue(failures.record(contextLost))

        assertSame(contextLost, failures.current())
        assertSame(contextLost, failures.await())
    }

    @Test
    fun `late finalize cannot clear a newer recording`() {
        val recordings = CurrentRecording<String>()
        val old = recordings.reserve()
        assertTrue(recordings.attach(old, "old"))
        val replacement = recordings.reserve()
        assertTrue(recordings.attach(replacement, "replacement"))

        assertFalse(recordings.clear(old))

        assertEquals("replacement", recordings.current)
        assertTrue(recordings.clear(replacement))
        assertEquals(null, recordings.current)
    }

    @Test
    fun `processing failure requests stop but keeps recording until real finalize`() {
        val recordings = CurrentRecording<FakeRecording>()
        val token = recordings.reserve()
        val recording = FakeRecording()
        recordings.attach(token, recording)

        assertTrue(recordings.requestStop(token) { it.stop() })

        assertEquals(1, recording.stopCalls)
        assertSame(recording, recordings.current)
        assertTrue(recordings.clear(token))
        assertEquals(null, recordings.current)
    }

    private class FakeRecording {
        var stopCalls = 0
        fun stop() { stopCalls++ }
    }
}
