package com.ultracam.app.core.camera

import android.annotation.SuppressLint
import androidx.camera.video.Quality
import org.junit.Assert.assertEquals
import org.junit.Test

class DualVideoQualityTest {
    @SuppressLint("RestrictedApi") // Query the actual ordered CameraX candidates.
    @Test fun hdOnlyEncoderIsEligibleWhenFullHdIsUnavailable() {
        assertEquals(listOf(Quality.HD), recordingQualitySelector().getPrioritizedQualities(listOf(Quality.HD)))
    }
}
