package com.ultracam.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultracam.app.ui.theme.generated.GeneratedQzFoundations

/**
 * UltraCam's semantic mapping over the generated Quetzalcoatl foundations.
 * Feature code consumes these roles and never imports the generated layer.
 */
object Qz {

    val mediaSurface = GeneratedQzFoundations.Void
    val mediaWell = GeneratedQzFoundations.Well
    val mediaElevated = GeneratedQzFoundations.SurfaceElevated

    val contentPrimary = GeneratedQzFoundations.Ink
    val contentBody = GeneratedQzFoundations.InkSoft
    val contentSupporting = GeneratedQzFoundations.InkSupport
    val contentSecondary = GeneratedQzFoundations.InkSecondary
    val contentDisabled = GeneratedQzFoundations.InkMuted

    val statusAutomatic = GeneratedQzFoundations.Ice
    val statusNeedsHuman = GeneratedQzFoundations.Amber

    val structuralHairline = GeneratedQzFoundations.Hairline
    val structuralControl = GeneratedQzFoundations.LineControl
    val structuralStrong = GeneratedQzFoundations.BorderStrong

    val controlMinimum = GeneratedQzFoundations.ControlMinimum
    val primaryActionShape = RoundedCornerShape(GeneratedQzFoundations.RadiusMd)
    val selectedControlShape = RoundedCornerShape(GeneratedQzFoundations.RadiusSm)
    val selectedControlColor = statusAutomatic

    // Compatibility names retained while feature screens migrate to semantic roles.
    val Void = mediaSurface
    val Well = mediaWell
    val Elevated = mediaElevated
    val Ink = contentPrimary
    val InkSoft = contentBody
    val InkSupport = contentSupporting
    val InkSubtle = GeneratedQzFoundations.InkSubtle
    val InkSecondary = contentSecondary
    val InkQuiet = contentSecondary
    val InkMuted = contentDisabled
    val Hairline = structuralHairline
    val HairlineStrong = structuralHairline
    val LineControl = structuralControl
    val BorderStrong = structuralStrong
    val Ice = statusAutomatic
    val Amber = statusNeedsHuman

    object Space {
        val xxs = 4.dp
        val xs = 7.dp
        val sm = 12.dp
        val md = 17.dp
        val lg = 22.dp
        val xl = 26.dp
        val xxl = 39.dp
        val section = 57.dp
        val breath = 79.dp
    }

    object Radius {
        val xs = GeneratedQzFoundations.RadiusXs
        val sm = GeneratedQzFoundations.RadiusSm
        val md = GeneratedQzFoundations.RadiusMd
        val lg = GeneratedQzFoundations.RadiusLg
        val xl = GeneratedQzFoundations.RadiusXl
        val stage = GeneratedQzFoundations.RadiusStage
        val device = GeneratedQzFoundations.RadiusDevice
        val dot = GeneratedQzFoundations.RadiusDot
        val xxl = device
    }

    object Stroke {
        val hair = 1.dp
        val accent = 1.5.dp
        val spine = 1.8.dp
    }

    object Motion {
        const val fast = GeneratedQzFoundations.DurationInstant
        const val base = GeneratedQzFoundations.DurationFast
        const val slow = GeneratedQzFoundations.DurationSettle
        const val feedback = GeneratedQzFoundations.DurationFeedback
    }

    object TypeScale {
        val display = 32.sp
        val title = 22.sp
        val body = 17.sp
        val supporting = 15.sp
        val control = 16.sp
        val mono = 13.sp
        val monoLarge = 14.sp
        val index = 13.sp
    }

    val shutterSize = 68.dp
    val controlHeight = controlMinimum
    val led = 6.dp
}
