package com.ultracam.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.feature.gallery.GalleryDataSource
import com.ultracam.app.feature.gallery.GalleryScreen
import com.ultracam.app.feature.gallery.GalleryViewModel
import com.ultracam.app.feature.gallery.ThumbnailSource
import com.ultracam.app.feature.gallery.WindowThumbnailSource
import com.ultracam.app.feature.settings.LutUiState
import com.ultracam.app.feature.settings.SettingsScreen
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.UltraCamTheme
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 相册与设置的真实流程：ViewModel 刷新/重试/可见缩略图窗口，以及设置页的
 * 破坏性操作确认与产品说明。
 *
 * 只用公开 API 构造 ViewModel 与 Composable，证明导航层拿到的就是这些入口。
 */
@RunWith(AndroidJUnit4::class)
class GallerySettingsFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val items = (0 until 10).map { index ->
        GalleryItem(
            uri = Uri.parse("content://preview/ultracam-$index"),
            displayName = "UltraCam_$index.jpg",
            addedAtMillis = index.toLong(),
            width = 1000,
            height = 1000,
            captureId = "capture-$index",
        )
    }

    private class FakeGallerySource(
        var available: List<GalleryItem>,
        var failing: Boolean = false,
    ) : GalleryDataSource {
        val itemCalls = AtomicInteger(0)
        val deleteCalls = AtomicInteger(0)
        var deleteGate: CompletableDeferred<Unit>? = null

        override suspend fun items(
            limit: Int,
            knownCaptureIds: Map<String, String>,
        ): List<GalleryItem> {
            itemCalls.incrementAndGet()
            if (failing) throw IllegalStateException("simulated gallery failure")
            return available.take(limit)
        }

        override suspend fun captureIdOf(uri: Uri): String? = null

        override suspend fun delete(uri: Uri): Int {
            deleteCalls.incrementAndGet()
            deleteGate?.await()
            return 1
        }
    }

    private fun galleryViewModel(
        source: GalleryDataSource,
        thumbnails: ThumbnailSource,
    ): GalleryViewModel = GalleryViewModel(
        gallery = source,
        storage = CaptureStorage(context),
        thumbnailSource = thumbnails,
        appContext = context,
    )

    @Test
    fun galleryRefreshesWhenResumedAfterDetail() {
        val source = FakeGallerySource(items)
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }
        val afterInitialLoad = source.itemCalls.get()

        viewModel.onResume()
        composeRule.waitUntil(5_000) { source.itemCalls.get() > afterInitialLoad }
        assertEquals(items.size, viewModel.state.value.items.size)
    }

    @Test
    fun galleryScreenRefreshesWhenLifecycleReturnsToResumed() {
        val source = FakeGallerySource(items)
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                UltraCamTheme {
                    GalleryScreen(viewModel = viewModel, onBack = {}, onOpen = {})
                }
            }
        }
        composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }
        val beforeReturn = source.itemCalls.get()

        composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.waitUntil(5_000) { source.itemCalls.get() > beforeReturn }
    }

    @Test
    fun loadFailureIsRetryableAndThenShowsThePhotos() {
        val source = FakeGallerySource(items, failing = true)
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })

        composeRule.setContent {
            UltraCamTheme {
                GalleryScreen(viewModel = viewModel, onBack = {}, onOpen = {})
            }
        }
        composeRule.waitUntil(5_000) { viewModel.state.value.error != null }
        composeRule.onNodeWithTag("gallery_retry").assertExists()

        source.failing = false
        composeRule.onNodeWithTag("gallery_retry").performClick()
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }
        composeRule.onNodeWithTag("gallery_item_${items[0].uri}").assertExists()
    }

    @Test
    fun visibleWindowLoadsOnlyVisibleThumbnailsAndCancelsLeavingJobs() {
        val source = FakeGallerySource(items)
        val loads = CopyOnWriteArrayList<String>()
        val gates = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val thumbnailSource = WindowThumbnailSource(prefetch = 1) { key ->
            loads += key
            val gate = CompletableDeferred<Bitmap?>()
            gates[key] = gate
            gate.await()
        }
        val viewModel = galleryViewModel(source, thumbnailSource)

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }

        val key: (Int) -> String = { index -> items[index].uri.toString() }
        viewModel.onVisibleRange(0, 2)
        composeRule.waitUntil(5_000) { gates.keys.containsAll(listOf(key(0), key(1), key(2))) }
        assertFalse("nothing is cached before loads finish", viewModel.state.value.thumbnails.isNotEmpty())

        viewModel.onVisibleRange(5, 2)
        composeRule.waitUntil(5_000) { gates.keys.containsAll(listOf(key(5), key(6), key(7))) }

        // 离开窗口的任务被取消：完成后也不能写回缩略图。
        gates.getValue(key(0)).complete(bitmap)
        composeRule.waitForIdle()
        assertFalse(viewModel.state.value.thumbnails.containsKey(key(0)))

        gates.getValue(key(5)).complete(bitmap)
        gates.getValue(key(6)).complete(bitmap)
        gates.getValue(key(7)).complete(bitmap)
        composeRule.waitUntil(5_000) { viewModel.state.value.thumbnails.size == 3 }
        assertEquals(
            setOf(key(5), key(6), key(7)),
            viewModel.state.value.thumbnails.keys,
        )

        // 回到同一窗口复用缓存，不重复解码。
        val loadsBefore = loads.size
        viewModel.onVisibleRange(5, 2)
        composeRule.waitForIdle()
        assertEquals(loadsBefore, loads.size)
    }

    @Test
    fun thumbnailCacheIsBoundedAndEvictedKeysLeaveState() {
        val manyItems = (0 until 40).map { index ->
            GalleryItem(
                uri = Uri.parse("content://preview/ultracam-many-$index"),
                displayName = "UltraCam_$index.jpg",
                addedAtMillis = index.toLong(),
                width = 1000,
                height = 1000,
                captureId = "capture-$index",
            )
        }
        val source = FakeGallerySource(manyItems)
        val loads = CopyOnWriteArrayList<String>()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val viewModel = galleryViewModel(
            source,
            WindowThumbnailSource(prefetch = 0) { key ->
                loads += key
                bitmap
            },
        )

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == manyItems.size }

        var start = 0
        while (start < manyItems.size) {
            viewModel.onVisibleRange(start, 3)
            composeRule.waitForIdle()
            start += 3
        }
        composeRule.waitUntil(5_000) { loads.size == manyItems.size }
        composeRule.waitUntil(5_000) {
            viewModel.state.value.thumbnails.size == GalleryViewModel.THUMBNAIL_CACHE_LIMIT
        }

        val thumbnails = viewModel.state.value.thumbnails
        assertEquals(GalleryViewModel.THUMBNAIL_CACHE_LIMIT, thumbnails.size)
        assertFalse(
            "oldest thumbnails must be evicted from state",
            thumbnails.containsKey(manyItems[0].uri.toString()),
        )
        assertTrue(
            "every state thumbnail must still be backed by the cache",
            thumbnails.keys.all { key -> manyItems.any { it.uri.toString() == key } },
        )
    }

    @Test
    fun thumbnailLoadFailureDoesNotBreakOtherThumbnails() {
        val source = FakeGallerySource(items)
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val failingKey = items[0].uri.toString()
        val viewModel = galleryViewModel(
            source,
            WindowThumbnailSource(prefetch = 0) { key ->
                if (key == failingKey) throw IllegalStateException("decode failed")
                bitmap
            },
        )

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }

        viewModel.onVisibleRange(0, 3)
        composeRule.waitUntil(5_000) { viewModel.state.value.thumbnails.size == 2 }
        assertFalse(viewModel.state.value.thumbnails.containsKey(failingKey))
        assertTrue(viewModel.state.value.thumbnails.containsKey(items[1].uri.toString()))
        assertTrue(viewModel.state.value.thumbnails.containsKey(items[2].uri.toString()))
    }

    @Test
    fun galleryResumeRetriesAfterFailedInitialLoad() {
        val source = FakeGallerySource(items, failing = true)
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.error != null }

        source.failing = false
        viewModel.onResume()
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }
    }

    @Test
    fun galleryDeleteIgnoresDuplicateCalls() {
        val source = FakeGallerySource(items)
        source.deleteGate = CompletableDeferred()
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })

        composeRule.setContent { UltraCamTheme { } }
        composeRule.waitUntil(5_000) { viewModel.state.value.items.size == items.size }

        viewModel.delete(items[0].uri)
        composeRule.waitUntil(5_000) { source.deleteCalls.get() == 1 }
        viewModel.delete(items[0].uri)
        composeRule.waitForIdle()
        assertEquals("in-flight delete must be single-flight", 1, source.deleteCalls.get())

        source.deleteGate?.complete(Unit)
        composeRule.waitUntil(5_000) { source.itemCalls.get() >= 2 }
        assertEquals(1, source.deleteCalls.get())
    }

    @Test
    fun lutRemovalRequiresConfirmationAndCancelKeepsIt() {
        val deleted = mutableListOf<String>()
        val entry = LutEntry(id = "cube-1", displayName = "My Film", size = 33, importedAtMillis = 0)

        composeRule.setContent {
            UltraCamTheme {
                SettingsScreen(
                    settings = SettingsSnapshot(),
                    lutState = LutUiState(entries = listOf(entry)),
                    onChange = {},
                    onImportLut = {},
                    onDeleteLut = { deleted += it },
                    onBack = {},
                    onOpenCapabilities = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings_scroll")
            .performScrollToNode(hasTestTag("settings_lut_remove_cube-1"))
        composeRule.onNodeWithTag("settings_lut_remove_cube-1").performClick()
        composeRule.onNodeWithTag("settings_lut_remove_dialog").assertExists()
        composeRule.onNodeWithTag("settings_lut_remove_cancel").performClick()
        composeRule.onNodeWithTag("settings_lut_remove_dialog").assertDoesNotExist()
        assertTrue("cancel must keep the LUT", deleted.isEmpty())

        composeRule.onNodeWithTag("settings_lut_remove_cube-1").performClick()
        composeRule.onNodeWithTag("settings_lut_remove_confirm").performClick()
        assertEquals(listOf("cube-1"), deleted)
    }

    @Test
    fun settingsExplainsSystemGalleryAndDeviceDependentFormats() {
        composeRule.setContent {
            UltraCamTheme {
                SettingsScreen(
                    settings = SettingsSnapshot(),
                    lutState = LutUiState(),
                    onChange = {},
                    onImportLut = {},
                    onDeleteLut = {},
                    onBack = {},
                    onOpenCapabilities = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings_scroll")
            .performScrollToNode(hasTestTag("settings_formats_note"))
        composeRule.onNodeWithTag("settings_formats_note")
            .assertTextEquals(context.getString(R.string.settings_formats_note))
        composeRule.onNodeWithTag("gallery_system_note").assertDoesNotExist()
    }

    @Test
    fun galleryExplainsWhereRawAndVideoLive() {
        val source = FakeGallerySource(emptyList())
        val viewModel = galleryViewModel(source, WindowThumbnailSource { null })

        composeRule.setContent {
            UltraCamTheme {
                GalleryScreen(viewModel = viewModel, onBack = {}, onOpen = {})
            }
        }
        composeRule.waitUntil(5_000) { !viewModel.state.value.loading }

        composeRule.onNodeWithTag("gallery_system_note")
            .assertTextEquals(context.getString(R.string.gallery_system_note))
        composeRule.onNodeWithText(context.getString(R.string.gallery_empty_title)).assertExists()
    }
}
