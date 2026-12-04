package com.ultracam.app.feature.gallery

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 相册栅格在最窄屏 + 1.3 字体缩放时仍保持 3 列：
 * 前三格同一行，第四格换到下一行，且每格宽度一致。
 */
@RunWith(AndroidJUnit4::class)
class GalleryGridLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val items = (0 until 6).map { index ->
        GalleryItem(
            uri = Uri.parse("content://preview/photo-$index"),
            displayName = "Photo $index",
            addedAtMillis = index.toLong(),
            width = 1000,
            height = 1000,
            captureId = null,
        )
    }

    @Test
    fun galleryIsAnEdgeToEdgeThreeColumnHairlineGridAt320DpFontScale1_3() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, 1.3f),
            ) {
                UltraCamTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        GalleryContent(
                            state = GalleryUiState(
                                loading = false,
                                items = items,
                                thumbnails = emptyMap(),
                            ),
                            onBack = {},
                            onOpen = {},
                        )
                    }
                }
            }
        }

        val bounds = items.map { item ->
            composeRule.onNodeWithTag("gallery_item_${item.uri}")
                .fetchSemanticsNode()
                .boundsInRoot
        }

        val firstRowTop = bounds[0].top
        val gridBounds = composeRule.onNodeWithTag("gallery_grid")
            .fetchSemanticsNode()
            .boundsInRoot
        assertEquals(firstRowTop, bounds[1].top, 1f)
        assertEquals(firstRowTop, bounds[2].top, 1f)
        assertTrue(
            "fourth cell should start a new row, got top ${bounds[3].top} vs ${firstRowTop}",
            bounds[3].top > firstRowTop,
        )
        assertEquals(bounds[0].width, bounds[1].width, 1f)
        assertEquals(bounds[0].width, bounds[2].width, 1f)
        assertEquals("grid starts immediately after the header", gridBounds.top, bounds[0].top, 1f)
        assertEquals("grid reaches the left edge", gridBounds.left, bounds[0].left, 1f)
        assertEquals("grid reaches the right edge", gridBounds.right, bounds[2].right, 1f)

        val oneDp = with(composeRule.density) { 1.dp.toPx() }
        assertEquals("horizontal separator is one dp", oneDp, bounds[1].left - bounds[0].right, 1f)
        assertEquals("vertical separator is one dp", oneDp, bounds[3].top - bounds[0].bottom, 1f)

        composeRule.onNodeWithContentDescription(items.first().displayName)
            .assertHasClickAction()
        composeRule.onNodeWithText(items.first().displayName).assertDoesNotExist()
    }
}
