package com.ultracam.app.feature.gallery

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.ui.theme.UltraCamTheme

private fun previewBitmap(): Bitmap =
    Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF1B2A33.toInt())
    }

private val editableState = DetailUiState(
    loading = false,
    preview = previewBitmap(),
    canReEdit = true,
    shareUri = android.net.Uri.parse("content://preview/ultracam-detail"),
)

private val readOnlyState = DetailUiState(
    loading = false,
    preview = previewBitmap(),
    canReEdit = false,
    shareUri = android.net.Uri.parse("content://preview/ultracam-detail"),
)

private val errorState = DetailUiState(
    loading = false,
    canReEdit = false,
    error = "Could not load this photo",
    errorRetryable = true,
)

private val editableErrorState = DetailUiState(
    loading = false,
    preview = previewBitmap(),
    canReEdit = true,
    error = "Save failed",
    errorRetryable = true,
)

@Composable
private fun DetailPreview(state: DetailUiState) {
    UltraCamTheme {
        DetailContent(
            state = state,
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

@PreviewTest
@Preview(
    name = "412dp zh font 1.0 editable",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail412ZhEditablePreview() = DetailPreview(editableState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 sticky save",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail320EnEditableStickySavePreview() = DetailPreview(editableState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 editable error",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail320EnEditableErrorPreview() = DetailPreview(editableErrorState)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 read only",
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail320EnReadOnlyPreview() = DetailPreview(readOnlyState)

@PreviewTest
@Preview(
    name = "360dp en font 1.0 error",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.0f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail360EnErrorPreview() = DetailPreview(errorState)

@PreviewTest
@Preview(
    name = "360dp en font 1.0 delete confirmation",
    widthDp = 360,
    heightDp = 740,
    fontScale = 1.0f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun detail360EnDeleteConfirmationPreview() {
    UltraCamTheme {
        DeletePhotoDialog(
            confirmEnabled = true,
            onDismiss = {},
            onConfirm = {},
        )
    }
}
