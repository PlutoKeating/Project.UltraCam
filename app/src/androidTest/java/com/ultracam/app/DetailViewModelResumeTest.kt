package com.ultracam.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.feature.gallery.DetailViewModel
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 详情页 ViewModel 的返回刷新与重试：
 * - 从分享面板/旋转回来不能把已显示的预览清空或重渲染；
 * - 渲染失败后的重试必须保留用户当前风格，不得回退到 sidecar 重新载入。
 */
@RunWith(AndroidJUnit4::class)
class DetailViewModelResumeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gallery = MediaStoreGallery(context)
    private val storage = CaptureStorage(context)

    private class FakeStyleRepository(
        private val failLut: Boolean = false,
    ) : StyleRepository {
        val lutCalls = AtomicInteger(0)

        override fun presets(): List<StylePreset> = StylePresets.ALL

        override fun lut(id: String?): CubeLut? {
            lutCalls.incrementAndGet()
            if (failLut) throw IllegalStateException("simulated LUT failure")
            return null
        }

        override suspend fun preload(ids: Set<String>): Map<String, CubeLut> = emptyMap()

        override fun importedLuts(): List<LutEntry> = emptyList()

        override suspend fun importCube(source: CubeSource): LutEntry = error("not used")

        override fun deleteImported(id: String) = Unit
    }

    private object NoopPersistence : PhotoPersistence {
        override suspend fun savePhoto(
            jpeg: ByteArray,
            captureId: String,
            sidecar: CaptureSidecar,
            originals: RoleOriginals?,
        ): Uri = Uri.EMPTY

        override suspend fun saveAsNew(
            jpeg: ByteArray,
            captureId: String,
            sidecar: CaptureSidecar,
            originalSetId: String,
        ): Uri = Uri.EMPTY
    }

    private data class Published(
        val uri: Uri,
        val captureId: String,
    )

    private fun jpegBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            stream.toByteArray()
        }
    }

    private fun publish(style: StyleParams = StyleParams()): Published {
        val jpeg = jpegBytes()
        val captureId = storage.newCaptureId()
        val sidecar = CaptureSidecar(
            capturedAtMillis = System.currentTimeMillis(),
            style = style,
            layout = CompositeLayout.DEFAULT,
            width = 8,
            height = 8,
            hasSecondary = false,
            lensLabel = "back",
        )
        val uri = runBlocking { gallery.savePhoto(jpeg, captureId, sidecar) }
        val staged = storage.photoStore.stage(
            captureId,
            RoleOriginals(backJpeg = jpeg, frontJpeg = null),
            sidecar,
        )
        storage.photoStore.commit(staged)
        return Published(uri, captureId)
    }

    private fun viewModel(repository: StyleRepository): DetailViewModel = DetailViewModel(
        gallery = gallery,
        storage = storage,
        persistence = NoopPersistence,
        pipeline = ImagePipeline(repository),
        styleRepository = repository,
        appContext = context,
    )

    private fun await(timeoutMillis: Long = 8_000, message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError(message)
    }

    @Test
    fun onResumeKeepsVisiblePreviewAndDoesNotRerender() {
        val repository = FakeStyleRepository()
        val published = publish()
        try {
            val viewModel = viewModel(repository)
            viewModel.load(published.uri)
            await(message = "initial preview did not load") {
                viewModel.state.value.preview != null && !viewModel.state.value.loading
            }
            val preview = viewModel.state.value.preview
            val lutCalls = repository.lutCalls.get()

            viewModel.onResume()
            Thread.sleep(300)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            assertEquals("onResume must not re-render the visible photo", lutCalls, repository.lutCalls.get())
            assertSame("onResume must keep the same preview bitmap", preview, viewModel.state.value.preview)
            assertFalse("onResume must not blank the screen with a loading state", viewModel.state.value.loading)
            assertEquals(published.uri, viewModel.state.value.shareUri)
        } finally {
            runBlocking {
                runCatching { gallery.delete(published.uri) }
                runCatching { storage.deleteReference(published.captureId) }
            }
        }
    }

    @Test
    fun onResumeKeepsCaptureWhenMetadataLookupFails() {
        val repository = FakeStyleRepository()
        val published = publish()
        try {
            val viewModel = viewModel(repository)
            viewModel.load(published.uri)
            await(message = "initial preview did not load") {
                viewModel.state.value.preview != null && !viewModel.state.value.loading
            }
            val preview = viewModel.state.value.preview
            assertTrue(viewModel.state.value.canReEdit)

            // 媒体行消失后 captureIdOf 解析不到；这次刷新不能把已有原图与可编辑能力清掉。
            runBlocking { gallery.delete(published.uri) }
            viewModel.onResume()
            Thread.sleep(300)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            assertTrue(
                "a transient metadata miss must not orphan the loaded originals",
                viewModel.state.value.canReEdit,
            )
            assertSame(preview, viewModel.state.value.preview)
        } finally {
            runBlocking {
                runCatching { gallery.delete(published.uri) }
                runCatching { storage.deleteReference(published.captureId) }
            }
        }
    }

    @Test
    fun retryRerendersCurrentStyleInsteadOfReloadingSidecar() {
        val repository = FakeStyleRepository(failLut = true)
        val published = publish(style = StyleParams(intensity = 0.85f))
        try {
            val viewModel = viewModel(repository)
            viewModel.load(published.uri)
            await(message = "initial render failure was not surfaced") {
                viewModel.state.value.error != null && !viewModel.state.value.loading
            }

            viewModel.setIntensity(0.5f)
            await(message = "edited style was not applied") {
                viewModel.state.value.style.intensity == 0.5f && viewModel.state.value.error != null
            }
            val callsBeforeRetry = repository.lutCalls.get()

            viewModel.retry()
            await(message = "retry did not attempt a render") {
                repository.lutCalls.get() > callsBeforeRetry
            }

            assertEquals(
                "retry must keep the user's current style instead of reloading the sidecar",
                0.5f,
                viewModel.state.value.style.intensity,
            )
            assertTrue(viewModel.state.value.canReEdit)
        } finally {
            runBlocking {
                runCatching { gallery.delete(published.uri) }
                runCatching { storage.deleteReference(published.captureId) }
            }
        }
    }
}
