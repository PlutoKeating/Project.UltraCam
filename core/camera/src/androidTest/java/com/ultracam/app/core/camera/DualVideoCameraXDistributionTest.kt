package com.ultracam.app.core.camera

import android.Manifest
import android.content.Context
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.lifecycle.asFlow
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.CompositeLayout
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises CameraX's production Preview + Recorder fan-out through the shared CameraEffect. */
@RunWith(AndroidJUnit4::class)
class DualVideoCameraXDistributionTest {

    @Test
    fun recorderKeepsEncodingAfterPreviewSurfaceProviderIsRemoved() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val session = CameraSession(context)
        val provider = session.provider()
        val output = File.createTempFile("dual-video-camerax-", ".mp4", context.cacheDir)
        val events = Channel<VideoRecordEvent>(Channel.UNLIMITED)
        val processor = DualVideoProcessor(CompositeLayout.DEFAULT)
        var detachDurationNanos = 0L

        ActivityScenario.launch(CapturePreviewActivity::class.java).use { scenario ->
            lateinit var activity: CapturePreviewActivity
            scenario.onActivity { activity = it }
            val preview = Preview.Builder().build()
            preview.setSurfaceProviderOnMain { activity.preview.surfaceProvider }
            val recorder = Recorder.Builder().setQualitySelector(recordingQualitySelector()).build()
            val video = VideoCapture.withOutput(recorder)
            val effect = DualVideoEffect(processor)
            val group = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(video)
                .addEffect(effect)
                .build()
            var recording: androidx.camera.video.Recording? = null
            try {
                val camera = withContext(Dispatchers.Main) {
                    provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, group)
                }
                withTimeout(15_000) {
                    camera.cameraInfo.cameraState.asFlow().first { it.type == CameraState.Type.OPEN }
                    activity.preview.previewStreamState.asFlow().first { it == PreviewView.StreamState.STREAMING }
                    processor.awaitWiring()
                }

                recording = video.output
                    .prepareRecording(context, FileOutputOptions.Builder(output).build())
                    .start(context.mainExecutor) { events.trySend(it) }
                events.await<VideoRecordEvent.Start>()
                val beforeDetach = events.awaitStatusAfter(0).recordingStats.recordedDurationNanos
                detachDurationNanos = beforeDetach

                preview.setSurfaceProviderOnMain { null }

                val afterDetach = events.awaitStatusAfter(beforeDetach + 700_000_000L)
                val later = events.awaitStatusAfter(afterDetach.recordingStats.recordedDurationNanos)
                assertTrue(
                    later.recordingStats.recordedDurationNanos >
                        afterDetach.recordingStats.recordedDurationNanos,
                )
                recording.stop()
                val finalized = events.await<VideoRecordEvent.Finalize>()
                assertFalse("CameraX finalize error ${finalized.error}", finalized.hasError())
            } finally {
                recording?.close()
                withContext(Dispatchers.Main) { provider.unbindAll() }
                processor.close()
                FutureTask(Callable { Unit }).also { DualVideoProcessor.executor.execute(it) }.get(5, SECONDS)
                events.close()
            }
        }

        try {
            val times = videoSampleTimes(output)
            assertTrue("Expected multiple encoded PTS after Preview detached: $times", times.size >= 5)
            assertTrue("Encoded PTS did not advance: $times", times.last() - times.first() > 700_000L)
            val afterDetachTimes = times.filter { it > detachDurationNanos / 1_000L }
            assertTrue("Expected multiple encoded PTS after Preview detached: $times", afterDetachTimes.size >= 2)
            android.media.MediaMetadataRetriever().use { decoder ->
                decoder.setDataSource(output.absolutePath)
                val frame = decoder.getFrameAtTime(afterDetachTimes.last(), android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: error("CameraX recording has no decodable video frame")
                try {
                    val colors = buildSet {
                        for (y in 0 until frame.height step (frame.height / 8).coerceAtLeast(1)) {
                            for (x in 0 until frame.width step (frame.width / 8).coerceAtLeast(1)) {
                                val pixel = frame.getPixel(x, y)
                                add(Color.rgb(Color.red(pixel), Color.green(pixel), Color.blue(pixel)))
                            }
                        }
                    }
                    assertTrue("Decoded CameraX frame is uniform", colors.size > 1)
                } finally {
                    frame.recycle()
                }
            }
        } finally {
            output.delete()
        }
    }

    private suspend inline fun <reified T : VideoRecordEvent> Channel<VideoRecordEvent>.await(): T =
        withTimeout(15_000) { receiveAsFlow().filterIsInstance<T>().first() }

    private suspend fun Preview.setSurfaceProviderOnMain(provider: () -> Preview.SurfaceProvider?) {
        withContext(Dispatchers.Main.immediate) { setSurfaceProvider(provider()) }
    }

    private suspend fun Channel<VideoRecordEvent>.awaitStatusAfter(
        durationNanos: Long,
    ): VideoRecordEvent.Status = withTimeout(15_000) {
        receiveAsFlow().filterIsInstance<VideoRecordEvent.Status>()
            .first { it.recordingStats.recordedDurationNanos > durationNanos }
    }

    private fun videoSampleTimes(file: File): List<Long> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val videoTrack = (0 until extractor.trackCount).first { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(videoTrack)
            return buildList {
                while (extractor.sampleTime >= 0) {
                    add(extractor.sampleTime)
                    if (!extractor.advance()) break
                }
            }
        } finally {
            extractor.release()
        }
    }
}
