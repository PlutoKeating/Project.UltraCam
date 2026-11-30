package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.Negotiation

/**
 * 会话状态的纯 reducer：降级阶梯与持久降级的唯一裁决点。
 *
 * 这里不接触 Android/CameraX 类型，可以被 JVM 单测完整钉死。
 */
object CaptureSessionReducer {

    fun negotiate(
        state: CaptureSessionState,
        capabilities: CameraCapabilities,
        dualEnabled: Boolean,
    ): CaptureSessionState {
        val negotiation = if (state.runtimeDegraded) {
            degradedNegotiation(state.videoMode, capabilities)
        } else {
            CaptureModeNegotiator.negotiate(capabilities, dualEnabled)
        }
        return state.copy(negotiation = negotiation)
    }

    fun degrade(
        state: CaptureSessionState,
        reason: DegradeReason,
        capabilities: CameraCapabilities,
    ): CaptureSessionState = state.copy(
        negotiation = degradedNegotiation(state.videoMode, capabilities),
        runtimeDegraded = true,
        degradedReason = reason,
    )

    fun setVideoMode(
        state: CaptureSessionState,
        enabled: Boolean,
        capabilities: CameraCapabilities,
        dualEnabled: Boolean,
    ): CaptureSessionState = negotiate(
        state.copy(videoMode = enabled),
        capabilities,
        dualEnabled,
    )

    private fun degradedNegotiation(
        videoMode: Boolean,
        capabilities: CameraCapabilities,
    ): Negotiation = if (videoMode || !capabilities.hasFront) {
        Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, degradedFromConcurrent = true)
    } else {
        Negotiation(CaptureMode.SEQUENTIAL, CaptureHint.SEQUENTIAL, degradedFromConcurrent = true)
    }
}
