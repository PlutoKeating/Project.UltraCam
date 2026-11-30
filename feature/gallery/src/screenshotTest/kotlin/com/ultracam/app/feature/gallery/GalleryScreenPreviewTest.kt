package com.ultracam.app.feature.gallery

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.ui.theme.UltraCamTheme

private val previewItems = (0 until 9).map { index ->
    GalleryItem(
        uri = Uri.parse("content://preview/ultracam-$index"),
        displayName = "UltraCam_2026_$index.jpg",
        addedAtMillis = index.toLong(),
        width = 2560,
        height = 1920,
        captureId = "preview-$index",
    )
}

private val previewState = GalleryUiState(
    loading = false,
    items = previewItems,
    thumbnails = emptyMap(),
)

@Composable
private fun GalleryPreview() {
    UltraCamTheme {
        GalleryContent(state = previewState, onBack = {}, onOpen = {})
    }
}

@PreviewTest
@Preview(
    name = "320dp zh font 1.0",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery320ZhFont100Preview() = GalleryPreview()

@PreviewTest
@Preview(
    name = "320dp en font 1.3",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery320EnFont130Preview() = GalleryPreview()

@PreviewTest
@Preview(
    name = "360dp en font 1.0",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.0f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery360EnFont100Preview() = GalleryPreview()

@PreviewTest
@Preview(
    name = "360dp zh font 1.3",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery360ZhFont130Preview() = GalleryPreview()

@PreviewTest
@Preview(
    name = "412dp zh font 1.0",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery412ZhFont100Preview() = GalleryPreview()

@PreviewTest
@Preview(
    name = "412dp en font 1.3",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun gallery412EnFont130Preview() = GalleryPreview()
