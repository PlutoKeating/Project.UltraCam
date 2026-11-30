package com.ultracam.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * 只有一套主题：纯黑画布。没有浅色模式，也不跟随系统深色开关——
 * 这套设计系统的第一条规则就是页面永远是 #000000。
 */
private val UltraCamColors = darkColorScheme(
    primary = Qz.Ink,
    onPrimary = Qz.Void,
    secondary = Qz.Ice,
    onSecondary = Qz.Void,
    tertiary = Qz.Amber,
    onTertiary = Qz.Void,
    background = Qz.Void,
    onBackground = Qz.Ink,
    surface = Qz.Void,
    onSurface = Qz.Ink,
    surfaceVariant = Qz.Well,
    onSurfaceVariant = Qz.InkSupport,
    surfaceContainer = Qz.Well,
    surfaceContainerHigh = Qz.Elevated,
    outline = Qz.LineControl,
    outlineVariant = Qz.Hairline,
    error = Qz.Amber,
    onError = Qz.Void,
)

@Composable
fun UltraCamTheme(content: @Composable () -> Unit) {
    // 系统深色开关不影响本应用：颜色体系是固定的。
    MaterialTheme(
        colorScheme = UltraCamColors,
        typography = UltraCamTypography,
        content = content,
    )
}
