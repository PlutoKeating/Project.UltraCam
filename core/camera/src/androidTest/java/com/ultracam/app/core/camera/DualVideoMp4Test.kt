package com.ultracam.app.core.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.CameraInternal
import androidx.core.util.Consumer
import androidx.test.core.app.ApplicationProvider
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.*
import org.junit.Test

/** No dual-camera HAL required: inject the same packed surface normally produced by CameraX. */
@SuppressLint("RestrictedApi") // Construct a real SurfaceRequest; only the lens is synthetic.
class DualVideoMp4Test {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val size = Size(320, 240)
    private val paint = Paint()

    @Test fun decodedSplitsPreserveCircleCropRolesAndContinueAfterPreviewCloses() = record(
        CompositeLayout(preset = LayoutPreset.LEFT_RIGHT),
        CompositeLayout(preset = LayoutPreset.TOP_BOTTOM, primaryIsBack = false),
    ) { first, last ->
        // Cropped vertical green edge stripes disappear only in left/right layout.
        assertRed(first.getPixel(3, 120)); assertBlue(first.getPixel(317, 120))
        val horizontal = (0 until 160).count { white(first.getPixel(it, 120)) }
        val vertical = (0 until 240).count { white(first.getPixel(80, it)) }
        assertTrue("Encoded circle is ${horizontal}x$vertical", horizontal in 37..43 && vertical in 37..43)
        assertBlue(last.getPixel(100, 60)); assertRed(last.getPixel(100, 180))
        assertTrue("Green source edge lost", Color.green(last.getPixel(4, 60)) > 180)
        val marker = last.getPixel(240, 30)
        assertTrue("Front orientation marker: $marker", Color.red(marker)>180 && Color.green(marker)>180)
    }

    @Test fun rotatedMirroredOutputShowsPipAndFullBlendInTheEncodedFrames() = record(
        CompositeLayout(secondaryScale = .5f, marginRatio = 0f),
        CompositeLayout(preset = LayoutPreset.FULL_BLEND, blendOpacity = .5f),
        transpose = true,
    ) { first, last ->
        // 90° plus horizontal mirror transposes the finished image; (x,y) becomes (y,x).
        assertEquals(240, first.width); assertEquals(320, first.height)
        assertRed(first.getPixel(30, 60)); assertBlue(first.getPixel(165, 220))
        val marker = first.getPixel(165, 280) // original front (240,90), in PiP at (280,165)
        assertTrue("Rotated front marker: $marker", Color.red(marker)>180 && Color.green(marker)>180)
        val mixed = last.getPixel(40, 80)
        assertTrue("Full blend: $mixed", Color.red(mixed) in 90..165 && Color.blue(mixed) in 90..165 && Color.green(mixed)<50)
    }

    private fun record(start: CompositeLayout, end: CompositeLayout, transpose: Boolean = false,
                       verify: (Bitmap, Bitmap) -> Unit) {
        val processor = DualVideoProcessor(start)
        val effect = DualVideoEffect(processor)
        assertEquals(CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE, effect.targets)
        val camera = Proxy.newProxyInstance(CameraInternal::class.java.classLoader, arrayOf(CameraInternal::class.java)) {
            _, method, _ -> error("Unexpected camera operation: $method")
        } as CameraInternal
        val request = SurfaceRequest(size, camera) {}
        val file = File.createTempFile("dual-video-", ".mp4", context.cacheDir)
        val recorder = MediaRecorder(context)
        // SurfaceProcessor outputs are opaque RGBX; RGBA readers can reject this EGL window format.
        val reader = ImageReader.newInstance(size.width, size.height, PixelFormat.RGBX_8888, 3)
        val previewFrame = CountDownLatch(1)
        reader.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { previewFrame.countDown() }
        }, Handler(Looper.getMainLooper()))
        var encoderSurface: Surface? = null
        try {
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            val encodedSize = if (transpose) Size(size.height, size.width) else size
            recorder.setVideoSize(encodedSize.width, encodedSize.height)
            recorder.setVideoFrameRate(25)
            recorder.setVideoEncodingBitRate(2_000_000)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            val encode = Output(recorder.surface.also { encoderSurface = it }, CameraEffect.VIDEO_CAPTURE, encodedSize, transpose)
            val preview = Output(reader.surface, CameraEffect.PREVIEW)
            gl {
                processor.onInputSurface(request)
                processor.onOutputSurface(preview)
                processor.onOutputSurface(encode)
            }
            val input = request.deferrableSurface.surface.get(5, SECONDS)
            recorder.start()
            frames(input)
            assertTrue("No preview frame", previewFrame.await(3, SECONDS))
            gl { preview.detach() }
            processor.layout = end
            frames(input)
            gl { encode.detach() }
            recorder.stop()

            val times = sampleTimes(file)
            assertTrue("Encoder stopped when preview detached: $times", times.last()-times.first() > 900_000)
            MediaMetadataRetriever().use { decoder ->
                decoder.setDataSource(file.absolutePath)
                val first = decoder.getFrameAtIndex(2)!!
                val last = decoder.getFrameAtIndex(times.size-2)!!
                try {
                    verify(first, last)
                } finally { first.recycle(); last.recycle() }
            }
        } finally {
            request.deferrableSurface.close()
            processor.close()
            gl { } // Drain surface releases before abandoning the producer/consumer objects.
            encoderSurface?.release()
            reader.close()
            recorder.release()
            file.delete()
        }
    }

    private fun frames(input: Surface) {
        repeat(20) {
            val c = input.lockCanvas(null)
            try {
                c.drawColor(Color.RED)
                paint.color = Color.BLUE; c.drawRect(160f, 0f, 320f, 240f, paint)
                paint.color = Color.GREEN
                for (x in listOf(0f, 150f, 160f, 310f)) c.drawRect(x, 0f, x+10f, 240f, paint)
                paint.color = Color.WHITE; c.drawOval(70f, 100f, 90f, 140f, paint)
                paint.color = Color.YELLOW; c.drawRect(270f, 80f, 290f, 100f, paint)
            } finally { input.unlockCanvasAndPost(c) }
            SystemClock.sleep(40) // Pace the input producer at the recorder's frame rate.
        }
    }

    private fun sampleTimes(file: File): List<Long> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            extractor.selectTrack(0)
            return buildList { do { add(extractor.sampleTime) } while (extractor.advance()) }
        } finally { extractor.release() }
    }

    private fun white(c: Int) = Color.red(c)>200 && Color.green(c)>200 && Color.blue(c)>200
    private fun assertRed(c: Int) = assertTrue("Expected red: $c", Color.red(c)>180 && Color.blue(c)<70)
    private fun assertBlue(c: Int) = assertTrue("Expected blue: $c", Color.blue(c)>180 && Color.red(c)<70)
    private fun gl(block: () -> Unit) = FutureTask(block).also { DualVideoProcessor.executor.execute(it) }.get(5, SECONDS)

    private inner class Output(private val target: Surface, private val mask: Int,
                               private val dimensions: Size = this@DualVideoMp4Test.size,
                               private val transpose: Boolean = false) : SurfaceOutput {
        private lateinit var listener: Consumer<SurfaceOutput.Event>
        override fun getTargets() = mask
        override fun getSize(): Size = dimensions
        override fun getSurface(executor: Executor, listener: Consumer<SurfaceOutput.Event>): Surface {
            this.listener = listener
            return target
        }
        override fun updateTransformMatrix(result: FloatArray, original: FloatArray) {
            original.copyInto(result)
            if (transpose) {
                Matrix.translateM(result, 0, 1f, 1f, 0f)
                Matrix.rotateM(result, 0, 90f, 0f, 0f, 1f)
                Matrix.scaleM(result, 0, -1f, 1f, 1f)
            }
        }
        fun detach() = listener.accept(SurfaceOutput.Event.of(SurfaceOutput.Event.EVENT_REQUEST_CLOSE, this))
        override fun close() = Unit
    }
}
