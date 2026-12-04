package com.ultracam.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class QzSemanticTokenTest {

    @Test
    fun typeScaleKeepsPrimaryContentReadable() {
        assertEquals(22.sp, Qz.TypeScale.title)
        assertEquals(17.sp, Qz.TypeScale.body)
        assertEquals(15.sp, Qz.TypeScale.supporting)
        assertEquals(16.sp, Qz.TypeScale.control)
        assertEquals(13.sp, Qz.TypeScale.mono)
        assertEquals(14.sp, Qz.TypeScale.monoLarge)
    }

    @Test
    fun semanticRolesMeetContrastAndShapeContracts() {
        val mediaSurface = Qz.mediaSurface
        val contentPrimary = Qz.contentPrimary
        val contentSupporting = Qz.contentSupporting
        val statusAutomatic = Qz.statusAutomatic
        val statusNeedsHuman = Qz.statusNeedsHuman
        val structuralHairline = Qz.structuralHairline

        assertTrue(contrast(contentPrimary, mediaSurface) >= 4.5)
        assertTrue(contrast(contentSupporting, mediaSurface) >= 4.5)
        assertTrue(contrast(statusAutomatic, mediaSurface) >= 3.0)
        assertTrue(contrast(statusNeedsHuman, mediaSurface) >= 3.0)
        assertTrue(contrast(structuralHairline.compositeOver(mediaSurface), mediaSurface) < 3.0)
        assertEquals(48.dp, Qz.controlMinimum)
        assertEquals(RoundedCornerShape(8.dp), Qz.primaryActionShape)
        assertEquals(statusAutomatic, Qz.selectedControlColor)
        assertNotNull(Qz.selectedControlShape)
    }

    @Test
    fun fixedDarkMaterialRolesUseSemanticTokens() {
        val source = source("theme/Theme.kt")
        assertTrue(source.contains("primary = Qz.contentPrimary"))
        assertTrue(source.contains("background = Qz.mediaSurface"))
        assertTrue(source.contains("surface = Qz.mediaSurface"))
        assertTrue(source.contains("onSurface = Qz.contentPrimary"))
        assertTrue(source.contains("outline = Qz.structuralControl"))
        assertTrue(source.contains("error = Qz.statusNeedsHuman"))
        assertFalse(source.contains("isSystemInDarkTheme"))
    }

    @Test
    fun sharedComponentsUseSemanticTokensAndRedundantSelection() {
        val sources = listOf(
            source("components/Atoms.kt"),
            source("components/Controls.kt"),
            source("components/ScreenHeader.kt"),
        ).joinToString("\n")

        assertTrue(sources.contains("fun StatusSignal("))
        assertTrue(sources.contains("fun CameraShutter("))
        assertTrue(sources.contains("fun ModeSelector("))
        assertTrue(sources.contains("fun StyleStrip("))
        assertTrue(sources.contains("fun ScreenHeader("))
        assertTrue(sources.contains("Qz.selectedControlColor"))
        assertTrue(sources.contains("Qz.selectedControlShape"))
        assertTrue(sources.contains("minimumTouchTarget()"))
        assertFalse(sources.contains("Color(0x"))
        assertFalse(sources.contains("GeneratedQzFoundations"))
        assertFalse(sources.contains("fun QzBox("))
        assertFalse(sources.contains("fun QzRow("))
        assertFalse(sources.contains("fun QzButton("))
    }

    private fun source(relativePath: String): String =
        File("src/main/java/com/ultracam/app/ui/$relativePath").readText()

    private fun contrast(foreground: Color, background: Color): Double {
        val first = relativeLuminance(foreground)
        val second = relativeLuminance(background)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)

    private fun linear(channel: Float): Double {
        val value = channel.toDouble()
        return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }

    private fun Color.compositeOver(background: Color): Color {
        val outAlpha = alpha + background.alpha * (1f - alpha)
        return Color(
            red = (red * alpha + background.red * background.alpha * (1f - alpha)) / outAlpha,
            green = (green * alpha + background.green * background.alpha * (1f - alpha)) / outAlpha,
            blue = (blue * alpha + background.blue * background.alpha * (1f - alpha)) / outAlpha,
            alpha = outAlpha,
        )
    }
}
