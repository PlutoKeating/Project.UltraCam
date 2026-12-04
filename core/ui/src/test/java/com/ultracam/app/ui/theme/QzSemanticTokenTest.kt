package com.ultracam.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ultracam.app.ui.components.SharedComponentContracts
import com.ultracam.app.ui.components.StyleStripVisualContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
    fun nativeTypographyRolesUseUltraCamType() {
        with(UltraCamTypography.headlineSmall) {
            assertEquals(SoraFamily, fontFamily)
            assertEquals(FontWeight.Medium, fontWeight)
            assertEquals(22.sp, fontSize)
            assertEquals(28.sp, lineHeight)
        }
        with(UltraCamTypography.bodyLarge) {
            assertEquals(SoraFamily, fontFamily)
            assertEquals(17.sp, fontSize)
            assertEquals(28.sp, lineHeight)
        }
        with(UltraCamTypography.labelLarge) {
            assertEquals(SoraFamily, fontFamily)
            assertEquals(16.sp, fontSize)
            assertEquals(24.sp, lineHeight)
        }
    }

    @Test
    fun monoRolesProvideReadableLineHeight() {
        with(monoTextStyle(Qz.TypeScale.mono, FontWeight.Normal, 0.04.em)) {
            assertEquals(MonoFamily, fontFamily)
            assertEquals(13.sp, fontSize)
            assertEquals(18.sp, lineHeight)
        }
        with(monoTextStyle(Qz.TypeScale.monoLarge, FontWeight.Medium, 0.08.em)) {
            assertEquals(MonoFamily, fontFamily)
            assertEquals(FontWeight.Medium, fontWeight)
            assertEquals(14.sp, fontSize)
            assertEquals(20.sp, lineHeight)
        }
    }

    @Test
    fun fixedDarkMaterialRolesAreFullySemantic() {
        val scheme = UltraCamColors
        val expected = linkedMapOf(
            "primary" to (scheme.primary to Qz.contentPrimary),
            "onPrimary" to (scheme.onPrimary to Qz.mediaSurface),
            "primaryContainer" to (scheme.primaryContainer to Qz.mediaElevated),
            "onPrimaryContainer" to (scheme.onPrimaryContainer to Qz.contentPrimary),
            "inversePrimary" to (scheme.inversePrimary to Qz.mediaSurface),
            "secondary" to (scheme.secondary to Qz.statusAutomatic),
            "onSecondary" to (scheme.onSecondary to Qz.mediaSurface),
            "secondaryContainer" to (scheme.secondaryContainer to Qz.mediaWell),
            "onSecondaryContainer" to (scheme.onSecondaryContainer to Qz.statusAutomatic),
            "tertiary" to (scheme.tertiary to Qz.statusNeedsHuman),
            "onTertiary" to (scheme.onTertiary to Qz.mediaSurface),
            "tertiaryContainer" to (scheme.tertiaryContainer to Qz.mediaWell),
            "onTertiaryContainer" to (scheme.onTertiaryContainer to Qz.statusNeedsHuman),
            "background" to (scheme.background to Qz.mediaSurface),
            "onBackground" to (scheme.onBackground to Qz.contentPrimary),
            "surface" to (scheme.surface to Qz.mediaSurface),
            "onSurface" to (scheme.onSurface to Qz.contentPrimary),
            "surfaceVariant" to (scheme.surfaceVariant to Qz.mediaWell),
            "onSurfaceVariant" to (scheme.onSurfaceVariant to Qz.contentSupporting),
            "surfaceTint" to (scheme.surfaceTint to Qz.mediaSurface),
            "inverseSurface" to (scheme.inverseSurface to Qz.contentPrimary),
            "inverseOnSurface" to (scheme.inverseOnSurface to Qz.mediaSurface),
            "error" to (scheme.error to Qz.statusNeedsHuman),
            "onError" to (scheme.onError to Qz.mediaSurface),
            "errorContainer" to (scheme.errorContainer to Qz.mediaWell),
            "onErrorContainer" to (scheme.onErrorContainer to Qz.statusNeedsHuman),
            "outline" to (scheme.outline to Qz.structuralControl),
            "outlineVariant" to (scheme.outlineVariant to Qz.structuralHairline),
            "scrim" to (scheme.scrim to Qz.mediaSurface),
            "surfaceBright" to (scheme.surfaceBright to Qz.mediaElevated),
            "surfaceDim" to (scheme.surfaceDim to Qz.mediaSurface),
            "surfaceContainer" to (scheme.surfaceContainer to Qz.mediaWell),
            "surfaceContainerHigh" to (scheme.surfaceContainerHigh to Qz.mediaElevated),
            "surfaceContainerHighest" to (scheme.surfaceContainerHighest to Qz.mediaElevated),
            "surfaceContainerLow" to (scheme.surfaceContainerLow to Qz.mediaWell),
            "surfaceContainerLowest" to (scheme.surfaceContainerLowest to Qz.mediaSurface),
            "primaryFixed" to (scheme.primaryFixed to Qz.contentPrimary),
            "primaryFixedDim" to (scheme.primaryFixedDim to Qz.contentBody),
            "onPrimaryFixed" to (scheme.onPrimaryFixed to Qz.mediaSurface),
            "onPrimaryFixedVariant" to (scheme.onPrimaryFixedVariant to Qz.mediaSurface),
            "secondaryFixed" to (scheme.secondaryFixed to Qz.statusAutomatic),
            "secondaryFixedDim" to (scheme.secondaryFixedDim to Qz.statusAutomatic),
            "onSecondaryFixed" to (scheme.onSecondaryFixed to Qz.mediaSurface),
            "onSecondaryFixedVariant" to (scheme.onSecondaryFixedVariant to Qz.mediaSurface),
            "tertiaryFixed" to (scheme.tertiaryFixed to Qz.statusNeedsHuman),
            "tertiaryFixedDim" to (scheme.tertiaryFixedDim to Qz.statusNeedsHuman),
            "onTertiaryFixed" to (scheme.onTertiaryFixed to Qz.mediaSurface),
            "onTertiaryFixedVariant" to (scheme.onTertiaryFixedVariant to Qz.mediaSurface),
        )

        expected.forEach { (role, colors) ->
            assertEquals("Material role $role escaped Qz semantics", colors.second, colors.first)
        }
        val actual = expected.values.map { it.first }.toSet()
        assertFalse(actual.contains(Color(0xFFD0BCFF)))
        assertFalse(actual.contains(Color(0xFF1C1B1F)))
    }

    @Test
    fun statusSignalContractKeeps48DpFloor() {
        assertTrue(SharedComponentContracts.statusSignal.minimumWidth >= 48.dp)
        assertTrue(SharedComponentContracts.statusSignal.minimumHeight >= 48.dp)
    }

    @Test
    fun cameraShutterContractKeeps48DpFloor() {
        assertTrue(SharedComponentContracts.cameraShutter.minimumWidth >= 48.dp)
        assertTrue(SharedComponentContracts.cameraShutter.minimumHeight >= 48.dp)
    }

    @Test
    fun modeSelectorContractAddsShapeAndColorToSelection() {
        with(SharedComponentContracts.modeSelector) {
            assertTrue(minimumWidth >= 48.dp)
            assertTrue(minimumHeight >= 48.dp)
            assertEquals(Qz.selectedControlShape, selectedShape)
            assertEquals(Qz.selectedControlColor, selectedColor)
        }
    }

    @Test
    fun styleStripContractAddsShapeAndColorToSelection() {
        with(SharedComponentContracts.styleStrip) {
            assertTrue(minimumWidth >= 48.dp)
            assertTrue(minimumHeight >= 48.dp)
            assertEquals(Qz.selectedControlColor, selectedColor)
            assertEquals(CircleShape, selectedShape)
        }
    }

    @Test
    fun styleStripFallbackUsesStatusDotsInsteadOfSolidDiscs() {
        with(StyleStripVisualContract) {
            assertEquals(6.dp, fallbackDotSize)
            assertEquals(32.dp, selectedRingSize)
            assertEquals(Qz.statusAutomatic, selectedFallbackColor)
            assertEquals(Qz.contentPrimary.copy(alpha = 0.22f), unselectedFallbackColor)
        }
    }

    @Test
    fun screenHeaderContractKeepsBackActionAt48Dp() {
        assertTrue(SharedComponentContracts.screenHeader.minimumWidth >= 48.dp)
        assertTrue(SharedComponentContracts.screenHeader.minimumHeight >= 48.dp)
    }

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
