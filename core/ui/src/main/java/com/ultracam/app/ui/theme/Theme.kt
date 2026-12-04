package com.ultracam.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * 只有一套主题：纯黑画布。没有浅色模式，也不跟随系统深色开关——
 * 这套设计系统的第一条规则就是页面永远是 #000000。
 */
internal val UltraCamColors = darkColorScheme(
    primary = Qz.contentPrimary,
    onPrimary = Qz.mediaSurface,
    primaryContainer = Qz.mediaElevated,
    onPrimaryContainer = Qz.contentPrimary,
    inversePrimary = Qz.mediaSurface,
    secondary = Qz.statusAutomatic,
    onSecondary = Qz.mediaSurface,
    secondaryContainer = Qz.mediaWell,
    onSecondaryContainer = Qz.statusAutomatic,
    tertiary = Qz.statusNeedsHuman,
    onTertiary = Qz.mediaSurface,
    tertiaryContainer = Qz.mediaWell,
    onTertiaryContainer = Qz.statusNeedsHuman,
    background = Qz.mediaSurface,
    onBackground = Qz.contentPrimary,
    surface = Qz.mediaSurface,
    onSurface = Qz.contentPrimary,
    surfaceVariant = Qz.mediaWell,
    onSurfaceVariant = Qz.contentSupporting,
    surfaceTint = Qz.mediaSurface,
    inverseSurface = Qz.contentPrimary,
    inverseOnSurface = Qz.mediaSurface,
    surfaceContainer = Qz.mediaWell,
    surfaceContainerHigh = Qz.mediaElevated,
    surfaceContainerHighest = Qz.mediaElevated,
    surfaceContainerLow = Qz.mediaWell,
    surfaceContainerLowest = Qz.mediaSurface,
    surfaceBright = Qz.mediaElevated,
    surfaceDim = Qz.mediaSurface,
    outline = Qz.structuralControl,
    outlineVariant = Qz.structuralHairline,
    error = Qz.statusNeedsHuman,
    onError = Qz.mediaSurface,
    errorContainer = Qz.mediaWell,
    onErrorContainer = Qz.statusNeedsHuman,
    scrim = Qz.mediaSurface,
    primaryFixed = Qz.contentPrimary,
    primaryFixedDim = Qz.contentBody,
    onPrimaryFixed = Qz.mediaSurface,
    onPrimaryFixedVariant = Qz.mediaSurface,
    secondaryFixed = Qz.statusAutomatic,
    secondaryFixedDim = Qz.statusAutomatic,
    onSecondaryFixed = Qz.mediaSurface,
    onSecondaryFixedVariant = Qz.mediaSurface,
    tertiaryFixed = Qz.statusNeedsHuman,
    tertiaryFixedDim = Qz.statusNeedsHuman,
    onTertiaryFixed = Qz.mediaSurface,
    onTertiaryFixedVariant = Qz.mediaSurface,
)

private val UltraCamShapes = Shapes(
    extraSmall = RoundedCornerShape(Qz.Radius.xs),
    small = Qz.selectedControlShape,
    medium = Qz.primaryActionShape,
    large = RoundedCornerShape(Qz.Radius.stage),
    extraLarge = RoundedCornerShape(Qz.Radius.stage),
)

@Composable
fun UltraCamTheme(content: @Composable () -> Unit) {
    // 系统深色开关不影响本应用：颜色体系是固定的。
    MaterialTheme(
        colorScheme = UltraCamColors,
        typography = UltraCamTypography,
        shapes = UltraCamShapes,
        content = content,
    )
}
