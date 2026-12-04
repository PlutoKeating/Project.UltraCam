package com.ultracam.app.feature.capture

import androidx.lifecycle.SavedStateHandle

enum class RecordingPermissionRequest {
    MICROPHONE,
    NOTIFICATIONS,
}

data class RecordingPermissionLaunchEvent(
    val id: Long,
    val request: RecordingPermissionRequest,
)

internal sealed interface RecordingPermissionBeginResult {
    data class Launch(val event: RecordingPermissionLaunchEvent) : RecordingPermissionBeginResult
    data object ReadyToStart : RecordingPermissionBeginResult
}

enum class RecordingPermissionPhase {
    IDLE,
    MICROPHONE,
    NOTIFICATIONS,
}

/** Persists only the pending recording-permission protocol, not capture UI state. */
internal class RecordingPermissionCoordinator(
    private val savedStateHandle: SavedStateHandle,
) {
    val phase: RecordingPermissionPhase
        get() = RecordingPermissionPhase.valueOf(
            savedStateHandle[KEY_PHASE] ?: RecordingPermissionPhase.IDLE.name,
        )

    private val launchConsumed: Boolean
        get() = savedStateHandle[KEY_LAUNCH_CONSUMED] ?: false

    private val promptingCompleted: Boolean
        get() = savedStateHandle[KEY_PROMPTING_COMPLETED] ?: false

    val awaitingResult: Boolean
        get() = phase != RecordingPermissionPhase.IDLE

    val launchEvent: RecordingPermissionLaunchEvent?
        get() {
            if (!awaitingResult || launchConsumed) return null
            return RecordingPermissionLaunchEvent(
                id = savedStateHandle[KEY_EVENT_ID] ?: error("permission event id missing"),
                request = phase.request,
            )
        }

    fun begin(): RecordingPermissionBeginResult? {
        if (awaitingResult) return null
        if (promptingCompleted) return RecordingPermissionBeginResult.ReadyToStart
        transitionTo(RecordingPermissionPhase.MICROPHONE)
        return RecordingPermissionBeginResult.Launch(requireNotNull(launchEvent))
    }

    fun consume(eventId: Long): RecordingPermissionRequest? {
        val event = launchEvent ?: return null
        if (event.id != eventId) return null
        savedStateHandle[KEY_LAUNCH_CONSUMED] = true
        return event.request
    }

    fun onMicrophoneResult(): RecordingPermissionLaunchEvent? {
        if (phase != RecordingPermissionPhase.MICROPHONE || !launchConsumed) return null
        transitionTo(RecordingPermissionPhase.NOTIFICATIONS)
        return launchEvent
    }

    fun onNotificationResult(): Boolean {
        if (phase != RecordingPermissionPhase.NOTIFICATIONS || !launchConsumed) return false
        savedStateHandle[KEY_PROMPTING_COMPLETED] = true
        savedStateHandle[KEY_PHASE] = RecordingPermissionPhase.IDLE.name
        savedStateHandle[KEY_LAUNCH_CONSUMED] = false
        return true
    }

    private fun transitionTo(next: RecordingPermissionPhase) {
        savedStateHandle[KEY_PHASE] = next.name
        savedStateHandle[KEY_EVENT_ID] = (savedStateHandle[KEY_EVENT_ID] ?: 0L) + 1L
        savedStateHandle[KEY_LAUNCH_CONSUMED] = false
    }

    private val RecordingPermissionPhase.request: RecordingPermissionRequest
        get() = when (this) {
            RecordingPermissionPhase.MICROPHONE -> RecordingPermissionRequest.MICROPHONE
            RecordingPermissionPhase.NOTIFICATIONS -> RecordingPermissionRequest.NOTIFICATIONS
            RecordingPermissionPhase.IDLE -> error("idle phase has no permission request")
        }

    private companion object {
        const val KEY_PHASE = "recording_permission_phase"
        const val KEY_EVENT_ID = "recording_permission_event_id"
        const val KEY_LAUNCH_CONSUMED = "recording_permission_launch_consumed"
        const val KEY_PROMPTING_COMPLETED = "recording_permission_prompting_completed"
    }
}
