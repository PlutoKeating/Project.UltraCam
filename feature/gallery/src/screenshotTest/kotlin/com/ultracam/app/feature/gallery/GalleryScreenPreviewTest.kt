package com.ultracam.app.feature.gallery

import android.graphics.Bitmap
import android.graphics.Color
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

private fun previewBitmap(index: Int): Bitmap {
    val size = 96
    val palettes = arrayOf(
        intArrayOf(31, 45, 52, 181, 142, 105),
        intArrayOf(35, 33, 46, 119, 150, 166),
        intArrayOf(45, 38, 30, 196, 177, 137),
        intArrayOf(24, 38, 34, 116, 145, 126),
        intArrayOf(43, 35, 38, 165, 119, 112),
        intArrayOf(24, 31, 45, 112, 130, 171),
        intArrayOf(39, 39, 39, 184, 184, 176),
        intArrayOf(32, 42, 48, 130, 159, 171),
        intArrayOf(42, 34, 28, 177, 143, 112),
    )
    val palette = palettes[index % palettes.size]
    val pixels = IntArray(size * size) { pixelIndex ->
        val x = pixelIndex % size
        val y = pixelIndex / size
        val mix = ((x + y + index * 11) % size).toFloat() / (size - 1)
        val subject = x in (20 + index % 9)..(61 + index % 11) && y in 22..78
        val lift = if (subject) 24 else 0
        Color.rgb(
            (palette[0] + (palette[3] - palette[0]) * mix).toInt().plus(lift).coerceAtMost(255),
            (palette[1] + (palette[4] - palette[1]) * mix).toInt().plus(lift).coerceAtMost(255),
            (palette[2] + (palette[5] - palette[2]) * mix).toInt().plus(lift).coerceAtMost(255),
        )
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private val previewState = GalleryUiState(
    loading = false,
    items = previewItems,
    thumbnails = previewItems.mapIndexed { index, item ->
        item.uri.toString() to previewBitmap(index)
    }.toMap(),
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

@PreviewTest
@Preview(
    name = "empty 360dp en",
    widthDp = 360,
    heightDp = 740,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun galleryEmptyPreview() {
    UltraCamTheme {
        GalleryContent(
            state = GalleryUiState(loading = false),
            onBack = {},
            onOpen = {},
        )
    }
}

@PreviewTest
@Preview(
    name = "blocking error 320dp zh font 1.3",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun galleryBlockingErrorPreview() {
    UltraCamTheme {
        GalleryContent(
            state = GalleryUiState(loading = false, error = "读取相册失败"),
            onBack = {},
            onOpen = {},
        )
    }
}

@PreviewTest
@Preview(
    name = "refresh error keeps grid 360dp en",
    widthDp = 360,
    heightDp = 740,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun galleryRefreshErrorPreview() {
    UltraCamTheme {
        GalleryContent(
            state = previewState.copy(error = "Could not refresh photos"),
            onBack = {},
            onOpen = {},
        )
    }
}
