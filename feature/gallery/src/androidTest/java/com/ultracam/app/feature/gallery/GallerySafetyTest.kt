package com.ultracam.app.feature.gallery

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.UltraCamTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 相册与详情页的安全交互契约：
 * - 删除必须二次确认，取消不删；
 * - 没有原图时整块编辑区禁用，只保留查看/分享/删除；
 * - 读取失败给出重试入口；
 * - 相册只把实际布局出来的区间交给缩略图加载器。
 */
@RunWith(AndroidJUnit4::class)
class GallerySafetyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderDetail(
        state: DetailUiState,
        onDelete: () -> Unit = {},
        onRetry: () -> Unit = {},
        onDismissError: () -> Unit = {},
    ) {
        composeRule.setContent {
            UltraCamTheme {
                DetailContent(
                    state = state,
                    onBack = {},
                    onShare = {},
                    onDelete = onDelete,
                    onRetry = onRetry,
                    onDismissError = onDismissError,
                    onSelectStyle = {},
                    onIntensity = {},
                    onLayoutPreset = {},
                    onSwapPrimary = {},
                    onSaveAsNew = {},
                )
            }
        }
    }

    @Test
    fun deleteRequiresConfirmationAndCancelKeepsPhoto() {
        val deletes = AtomicInteger(0)
        renderDetail(
            state = DetailUiState(loading = false, canReEdit = true),
            onDelete = { deletes.incrementAndGet() },
        )

        composeRule.onNodeWithTag("detail_delete").performClick()
        composeRule.onNodeWithTag("detail_delete_dialog").assertExists()
        composeRule.onNodeWithTag("detail_delete_cancel").performClick()
        composeRule.onNodeWithTag("detail_delete_dialog").assertDoesNotExist()
        assertEquals("cancel must not delete", 0, deletes.get())

        composeRule.onNodeWithTag("detail_delete").performClick()
        composeRule.onNodeWithTag("detail_delete_confirm").performClick()
        assertEquals("confirm deletes exactly once", 1, deletes.get())
        composeRule.onNodeWithTag("detail_delete_dialog").assertDoesNotExist()
    }

    @Test
    fun editableDetailKeepsToolbarAndInlineDockInTaskOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        renderDetail(state = DetailUiState(loading = false, canReEdit = true))

        composeRule.onNodeWithText(context.getString(R.string.detail_title)).assertDoesNotExist()
        listOf(R.string.action_back, R.string.action_share, R.string.action_delete).forEach { label ->
            composeRule.onNodeWithContentDescription(context.getString(label)).assertExists()
        }

        val orderedTags = listOf(
            "detail_style_strip",
            "detail_intensity",
            "detail_layout",
            "detail_swap",
            "detail_save",
        )
        val tops = orderedTags.map { tag ->
            composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
        }
        assertTrue(
            "edit dock order must be Style → Intensity → Layout → Primary → Save",
            tops.zipWithNext().all { (first, second) -> first < second },
        )
        composeRule.onAllNodesWithText(context.getString(R.string.detail_save_as_new)).assertCountEquals(1)
    }

    @Test
    fun readOnlyDetailDoesNotComposeAnyEditControl() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        renderDetail(state = DetailUiState(loading = false, canReEdit = false))

        listOf(
            "detail_style_strip",
            "detail_intensity",
            "detail_layout",
            "detail_swap",
            "detail_save",
        ).forEach { tag ->
            composeRule.onAllNodesWithTag(tag).assertCountEquals(0)
        }
        composeRule.onNodeWithTag("detail_read_only")
            .assertTextEquals(context.getString(R.string.detail_no_original))
        composeRule.onAllNodesWithText(context.getString(R.string.detail_save_as_new)).assertCountEquals(0)
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_share)).assertExists()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_delete)).assertExists()
    }

    @Test
    fun readOnlyNoticeAppearsOnlyAfterLoadingFinishes() {
        val state = mutableStateOf(DetailUiState())
        composeRule.setContent {
            UltraCamTheme {
                DetailContent(
                    state = state.value,
                    onBack = {},
                    onShare = {},
                    onDelete = {},
                    onRetry = {},
                    onDismissError = {},
                    onSelectStyle = {},
                    onIntensity = {},
                    onLayoutPreset = {},
                    onSwapPrimary = {},
                    onSaveAsNew = {},
                )
            }
        }

        composeRule.onNodeWithTag("detail_read_only").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_missing").assertDoesNotExist()

        composeRule.runOnIdle {
            state.value = state.value.copy(loading = false)
        }
        composeRule.onNodeWithTag("detail_read_only").assertExists()
    }

    @Test
    fun savingDisablesDeleteAndAnOpenConfirmationCannotDelete() {
        val state = mutableStateOf(DetailUiState(loading = false, canReEdit = true))
        val deletes = AtomicInteger(0)
        composeRule.setContent {
            UltraCamTheme {
                DetailContent(
                    state = state.value,
                    onBack = {},
                    onShare = {},
                    onDelete = { deletes.incrementAndGet() },
                    onRetry = {},
                    onDismissError = {},
                    onSelectStyle = {},
                    onIntensity = {},
                    onLayoutPreset = {},
                    onSwapPrimary = {},
                    onSaveAsNew = {},
                )
            }
        }

        composeRule.onNodeWithTag("detail_delete").performClick()
        composeRule.onNodeWithTag("detail_delete_dialog").assertExists()

        composeRule.runOnIdle {
            state.value = state.value.copy(saving = true)
        }
        composeRule.onNodeWithTag("detail_delete").assertIsNotEnabled()
        composeRule.onNodeWithTag("detail_delete_confirm").assertIsNotEnabled()
        assertEquals("saving must not invoke delete", 0, deletes.get())
    }

    @Test
    fun narrowEditableDetailKeepsSaveFixedWhileControlsScroll() {
        val saves = AtomicInteger(0)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
                UltraCamTheme {
                    Box(Modifier.width(320.dp).height(640.dp)) {
                        DetailContent(
                            state = DetailUiState(
                                loading = false,
                                preview = android.graphics.Bitmap.createBitmap(
                                    240,
                                    320,
                                    android.graphics.Bitmap.Config.ARGB_8888,
                                ),
                                canReEdit = true,
                            ),
                            onBack = {},
                            onShare = {},
                            onDelete = {},
                            onRetry = {},
                            onDismissError = {},
                            onSelectStyle = {},
                            onIntensity = {},
                            onLayoutPreset = {},
                            onSwapPrimary = {},
                            onSaveAsNew = { saves.incrementAndGet() },
                        )
                    }
                }
            }
        }

        val photoHeight = composeRule.onNodeWithTag("detail_photo_viewport")
            .fetchSemanticsNode().boundsInRoot.height
        val editorHeight = composeRule.onNodeWithTag("detail_editor_region")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue("photo viewport must remain larger than the editor", photoHeight > editorHeight)

        val initialSaveBounds = composeRule.onNodeWithTag("detail_save")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("detail_save")
            .performClick()
        assertEquals(1, saves.get())

        val dockBounds = composeRule.onNodeWithTag("detail_edit_dock")
            .fetchSemanticsNode().boundsInRoot
        val initialLayoutBounds = composeRule.onNodeWithTag("detail_layout")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "initial viewport must end on a complete section boundary",
            initialLayoutBounds.top >= dockBounds.bottom,
        )

        composeRule.onNodeWithTag("detail_swap")
            .performScrollTo()
            .assertIsDisplayed()
        val scrolledSaveBounds = composeRule.onNodeWithTag("detail_save")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertEquals(initialSaveBounds.top, scrolledSaveBounds.top, 0.5f)
        assertEquals(initialSaveBounds.bottom, scrolledSaveBounds.bottom, 0.5f)
    }

    @Test
    fun operationFailureStaysVisibleAfterDockScrolledToSave() {
        val state = mutableStateOf(
            DetailUiState(
                loading = false,
                preview = android.graphics.Bitmap.createBitmap(
                    240,
                    320,
                    android.graphics.Bitmap.Config.ARGB_8888,
                ),
                canReEdit = true,
            ),
        )
        val saves = AtomicInteger(0)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
                UltraCamTheme {
                    Box(Modifier.width(320.dp).height(640.dp)) {
                        DetailContent(
                            state = state.value,
                            onBack = {},
                            onShare = {},
                            onDelete = {},
                            onRetry = {},
                            onDismissError = {},
                            onSelectStyle = {},
                            onIntensity = {},
                            onLayoutPreset = {},
                            onSwapPrimary = {},
                            onSaveAsNew = { saves.incrementAndGet() },
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("detail_swap")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("detail_save")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, saves.get())

        composeRule.runOnIdle {
            state.value = state.value.copy(error = "保存失败", errorRetryable = true)
        }
        composeRule.onNodeWithTag("detail_error").assertIsDisplayed().assertTextEquals("保存失败")
        composeRule.onNodeWithTag("detail_retry").assertIsDisplayed()

        val photoHeight = composeRule.onNodeWithTag("detail_photo_viewport")
            .fetchSemanticsNode().boundsInRoot.height
        val dockHeight = composeRule.onNodeWithTag("detail_editor_region")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue("error rail must keep the photo larger than the dock", photoHeight > dockHeight)

        composeRule.runOnIdle {
            state.value = state.value.copy(error = "删除失败", errorRetryable = false)
        }
        composeRule.onNodeWithTag("detail_error").assertIsDisplayed().assertTextEquals("删除失败")
        composeRule.onNodeWithTag("detail_dismiss").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_save").assertIsDisplayed()
    }

    @Test
    fun errorFeedbackReplacesSavedFeedbackForRenderAndDeleteFailures() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = mutableStateOf(
            DetailUiState(
                loading = false,
                canReEdit = true,
                saved = true,
                error = "渲染失败",
            ),
        )
        composeRule.setContent {
            UltraCamTheme {
                DetailContent(
                    state = state.value,
                    onBack = {},
                    onShare = {},
                    onDelete = {},
                    onRetry = {},
                    onDismissError = {},
                    onSelectStyle = {},
                    onIntensity = {},
                    onLayoutPreset = {},
                    onSwapPrimary = {},
                    onSaveAsNew = {},
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.detail_saved)).assertDoesNotExist()
        composeRule.onNodeWithTag("detail_error").assertTextEquals("渲染失败")

        composeRule.runOnIdle {
            state.value = state.value.copy(error = "删除失败", errorRetryable = false)
        }
        composeRule.onNodeWithText(context.getString(R.string.detail_saved)).assertDoesNotExist()
        composeRule.onNodeWithTag("detail_error").assertTextEquals("删除失败")
        composeRule.onNodeWithTag("detail_dismiss").assertExists()
    }

    @Test
    fun loadFailureOffersRetry() {
        val retries = AtomicInteger(0)
        renderDetail(
            state = DetailUiState(loading = false, canReEdit = false, error = "读取失败"),
            onRetry = { retries.incrementAndGet() },
        )

        composeRule.onNodeWithTag("detail_error").assertExists()
        composeRule.onNodeWithTag("detail_retry").performClick()
        assertEquals(1, retries.get())

        // 载入失败时不能再同时显示“照片不可读”或“缺少原图”两种互相矛盾的原因。
        composeRule.onNodeWithTag("detail_missing").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_read_only").assertDoesNotExist()
    }

    @Test
    fun deleteIsDisabledWhileDeleteIsInFlight() {
        renderDetail(state = DetailUiState(loading = false, canReEdit = true, deleting = true))

        composeRule.onNodeWithTag("detail_delete").assertIsNotEnabled()
        composeRule.onNodeWithTag("detail_delete").assertExists()
        composeRule.onNodeWithTag("detail_save").assertIsNotEnabled()
    }

    @Test
    fun deleteFailureOffersDismissInsteadOfRetry() {
        val dismissals = AtomicInteger(0)
        renderDetail(
            state = DetailUiState(
                loading = false,
                canReEdit = true,
                error = "删除失败",
                errorRetryable = false,
            ),
            onDismissError = { dismissals.incrementAndGet() },
        )

        composeRule.onNodeWithTag("detail_dismiss").performClick()
        assertEquals(1, dismissals.get())
        composeRule.onNodeWithTag("detail_retry").assertDoesNotExist()
    }

    @Test
    fun galleryLoadFailureOffersRetry() {
        val retries = AtomicInteger(0)
        composeRule.setContent {
            UltraCamTheme {
                GalleryContent(
                    state = GalleryUiState(loading = false, error = "读取失败"),
                    onBack = {},
                    onOpen = {},
                    onRetry = { retries.incrementAndGet() },
                )
            }
        }

        composeRule.onNodeWithTag("gallery_retry").performClick()
        assertEquals(1, retries.get())
    }

    @Test
    fun galleryEmptyStateShowsOneFact() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        composeRule.setContent {
            UltraCamTheme {
                GalleryContent(
                    state = GalleryUiState(loading = false),
                    onBack = {},
                    onOpen = {},
                )
            }
        }

        composeRule.onNodeWithTag("gallery_empty_fact")
            .assertTextEquals(context.getString(R.string.gallery_empty_title))
        composeRule.onNodeWithText("拍下的成片会出现在这里").assertDoesNotExist()
        composeRule.onNodeWithText("Finished photos show up here").assertDoesNotExist()
    }

    @Test
    fun galleryRefreshFailureKeepsExistingGridAndRetry() {
        val item = GalleryItem(
            uri = Uri.parse("content://preview/existing-photo"),
            displayName = "Existing photo",
            addedAtMillis = 1L,
            width = 1000,
            height = 1000,
            captureId = null,
        )
        val retries = AtomicInteger(0)
        composeRule.setContent {
            UltraCamTheme {
                GalleryContent(
                    state = GalleryUiState(
                        loading = false,
                        items = listOf(item),
                        error = "刷新失败",
                    ),
                    onBack = {},
                    onOpen = {},
                    onRetry = { retries.incrementAndGet() },
                )
            }
        }

        composeRule.onNodeWithTag("gallery_grid").assertExists()
        composeRule.onNodeWithTag("gallery_item_${item.uri}").assertExists()
        composeRule.onNodeWithTag("gallery_error").assertExists()
        composeRule.onNodeWithTag("gallery_retry").performClick()
        assertEquals(1, retries.get())
    }

    @Test
    fun galleryReportsOnlyLaidOutItems() {
        val items = (0 until 9).map { index ->
            GalleryItem(
                uri = Uri.parse("content://preview/photo-$index"),
                displayName = "Photo $index",
                addedAtMillis = index.toLong(),
                width = 1000,
                height = 1000,
                captureId = null,
            )
        }
        val firstVisible = AtomicInteger(-1)
        val visibleCount = AtomicInteger(0)

        composeRule.setContent {
            UltraCamTheme {
                Box(Modifier.width(360.dp).height(240.dp)) {
                    GalleryContent(
                        state = GalleryUiState(loading = false, items = items),
                        onBack = {},
                        onOpen = {},
                        onVisibleRange = { first, count ->
                            firstVisible.set(first)
                            visibleCount.set(count)
                        },
                    )
                }
            }
        }

        composeRule.waitUntil(5_000) { visibleCount.get() > 0 }
        assertEquals(0, firstVisible.get())
        assertTrue(
            "only laid-out cells should be reported, got ${visibleCount.get()}",
            visibleCount.get() < items.size,
        )

        composeRule.onNodeWithTag("gallery_grid").performScrollToIndex(8)
        composeRule.waitUntil(5_000) { firstVisible.get() > 0 }
    }
}
