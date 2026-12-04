package com.ultracam.app.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.ui.theme.UltraCamTheme

@Composable
private fun SettingsPreview(
    settings: SettingsSnapshot = SettingsSnapshot(),
    heifSupported: Boolean = true,
    ultraHdrSupported: Boolean = true,
    lutState: LutUiState = LutUiState(),
    showBottom: Boolean = false,
) {
    UltraCamTheme {
        SettingsContent(
            settings = settings,
            lutState = lutState,
            heifSupported = heifSupported,
            ultraHdrSupported = ultraHdrSupported,
            versionName = "1.0.0",
            onChange = {},
            onImportLutClick = {},
            onDeleteLut = {},
            onBack = {},
            initialScrollPosition = if (showBottom) Int.MAX_VALUE else 0,
        )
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
fun settings320ZhFont100Preview() = SettingsPreview()

@PreviewTest
@Preview(
    name = "320dp en font 1.3",
    widthDp = 320,
    heightDp = 1100,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun settings320EnFont130Preview() = SettingsPreview(
    heifSupported = false,
    ultraHdrSupported = false,
    showBottom = true,
)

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
fun settings360EnFont100Preview() = SettingsPreview()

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
fun settings360ZhFont130Preview() = SettingsPreview()

@PreviewTest
@Preview(
    name = "412dp zh font 1.0",
    widthDp = 412,
    heightDp = 1200,
    fontScale = 1.0f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun settings412ZhFont100Preview() = SettingsPreview(
    lutState = LutUiState(
        entries = listOf(
            LutEntry(
                id = "city-night",
                displayName = "City Night 65",
                size = 65,
                importedAtMillis = 0,
            ),
        ),
    ),
)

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
fun settings412EnFont130Preview() = SettingsPreview()

@PreviewTest
@Preview(
    name = "320dp zh font 1.3 keep originals off",
    widthDp = 320,
    heightDp = 720,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun settings320ZhFont130KeepOriginalsOffPreview() = SettingsPreview(
    settings = SettingsSnapshot(keepOriginals = false),
)

@PreviewTest
@Preview(
    name = "320dp en font 1.3 keep originals off",
    widthDp = 320,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun settings320EnFont130KeepOriginalsOffPreview() = SettingsPreview(
    settings = SettingsSnapshot(keepOriginals = false),
)
