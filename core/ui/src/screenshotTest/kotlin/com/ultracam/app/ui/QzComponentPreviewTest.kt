package com.ultracam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.ui.components.CameraShutter
import com.ultracam.app.ui.components.ModeSelector
import com.ultracam.app.ui.components.PermissionScreen
import com.ultracam.app.ui.components.PermissionUiState
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.SliderRow
import com.ultracam.app.ui.components.StatusSignal
import com.ultracam.app.ui.components.StatusTone
import com.ultracam.app.ui.components.StyleStrip
import com.ultracam.app.ui.components.ToggleRow
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTheme

private val specimenStyles = listOf(
    StylePreset("natural", "自然", "Natural", "自然", "Natural"),
    StylePreset("quiet", "安静长曝光", "Quiet long exposure", "安静", "Quiet"),
    StylePreset("warm", "温暖人像", "Warm portrait", "温暖", "Warm"),
)

@Composable
private fun ComponentSpecimen(chinese: Boolean, disabled: Boolean) {
    UltraCamTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Qz.mediaSurface)
                .padding(horizontal = Qz.Space.lg),
            verticalArrangement = Arrangement.spacedBy(Qz.Space.xs),
        ) {
            ScreenHeader(
                title = if (chinese) "共享组件与长标题" else "Shared components and long title",
                onBack = {},
            )
            StatusSignal(
                label = if (chinese) "需要用户检查相机设置" else "AUTOMATIC · READY",
                tone = if (chinese) StatusTone.NEEDS_HUMAN else StatusTone.AUTOMATIC,
            )
            ToggleRow(
                label = if (chinese) "前后镜头同时拍摄" else "Front and back together",
                description = if (chinese) "当前设备需要先完成一次人工确认" else null,
                checked = !disabled,
                onCheckedChange = {},
                enabled = !disabled,
            )
            SliderRow(
                label = if (chinese) "风格强度" else "Style intensity",
                value = 0.64f,
                formatted = "64%",
                onValueChange = {},
                enabled = !disabled,
            )
            ModeSelector(
                options = if (chinese) {
                    listOf("照片", "视频", "长时间曝光")
                } else {
                    listOf("Photo", "Video", "Long exposure")
                },
                selectedIndex = 1,
                onSelect = {},
                enabled = !disabled,
            )
            StyleStrip(
                presets = specimenStyles,
                selectedId = "quiet",
                chinese = chinese,
                onSelect = {},
                enabled = !disabled,
            )
            CameraShutter(
                onClick = {},
                label = if (chinese) "拍照" else "Take photo",
                enabled = !disabled,
            )
        }
    }
}

@PreviewTest
@Preview(
    name = "shared components en",
    widthDp = 360,
    heightDp = 760,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun sharedComponentsEnglishPreview() = ComponentSpecimen(chinese = false, disabled = false)

@PreviewTest
@Preview(
    name = "shared components 320 zh disabled",
    widthDp = 320,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun sharedComponentsNarrowChinesePreview() = ComponentSpecimen(chinese = true, disabled = true)

@PreviewTest
@Preview(
    name = "dialog actions 320 en",
    widthDp = 320,
    heightDp = 480,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun dialogActionsNarrowEnglishPreview() {
    UltraCamTheme {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Delete this photo?") },
            text = { Text("The photo leaves UltraCam and cannot be restored.") },
            dismissButton = {
                TextButton(onClick = {}) { Text("Cancel") }
            },
            confirmButton = {
                Button(onClick = {}, shape = Qz.primaryActionShape) { Text("Delete") }
            },
        )
    }
}

@PreviewTest
@Preview(
    name = "permission explain 360 en",
    widthDp = 360,
    heightDp = 760,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun permissionExplainEnglishPreview() {
    UltraCamTheme {
        PermissionScreen(
            state = PermissionUiState.EXPLAIN,
            onRequest = {},
            onOpenSettings = {},
        )
    }
}

@PreviewTest
@Preview(
    name = "permission denied 320 zh",
    widthDp = 320,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "zh-rCN",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun permissionDeniedNarrowChinesePreview() {
    UltraCamTheme {
        PermissionScreen(
            state = PermissionUiState.DENIED,
            onRequest = {},
            onOpenSettings = {},
        )
    }
}

@PreviewTest
@Preview(
    name = "permission permanently denied 412 en",
    widthDp = 412,
    heightDp = 800,
    fontScale = 1.3f,
    locale = "en",
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun permissionPermanentlyDeniedEnglishPreview() {
    UltraCamTheme {
        PermissionScreen(
            state = PermissionUiState.PERMANENTLY_DENIED,
            onRequest = {},
            onOpenSettings = {},
        )
    }
}
