package com.ultracam.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ultracam.app.core.ui.R

/**
 * 字体：Sora 负责拉丁字形，中文回落到系统字体（PingFang / Noto Sans SC）；
 * 技术信息与编号一律 JetBrains Mono。
 */
val SoraFamily = FontFamily(
    Font(R.font.sora_regular, FontWeight.Normal),
    Font(R.font.sora_medium, FontWeight.Medium),
    Font(R.font.sora_semibold, FontWeight.SemiBold),
)

val MonoFamily = FontFamily(
    Font(R.font.jbmono_regular, FontWeight.Normal),
    Font(R.font.jbmono_medium, FontWeight.Medium),
)

private val tightLineHeight = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

val UltraCamTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Medium,
        fontSize = Qz.TypeScale.display,
        lineHeight = 40.sp,
        letterSpacing = (-0.04).em,
        lineHeightStyle = tightLineHeight,
    ),
    titleLarge = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Medium,
        fontSize = Qz.TypeScale.title,
        lineHeight = 28.sp,
        letterSpacing = (-0.035).em,
    ),
    headlineSmall = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Medium,
        fontSize = Qz.TypeScale.title,
        lineHeight = 28.sp,
        letterSpacing = (-0.035).em,
    ),
    bodyLarge = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Normal,
        fontSize = Qz.TypeScale.body,
        lineHeight = 28.sp,
        letterSpacing = 0.em,
    ),
    bodyMedium = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Normal,
        fontSize = Qz.TypeScale.supporting,
        lineHeight = 24.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = SoraFamily,
        fontWeight = FontWeight.Medium,
        fontSize = Qz.TypeScale.control,
        lineHeight = 24.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = MonoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = Qz.TypeScale.mono,
        lineHeight = 18.sp,
        letterSpacing = 0.04.em,
    ),
)

/** 等宽元信息：状态、编号、参数。 */
val MonoStyle = TextStyle(
    fontFamily = MonoFamily,
    fontWeight = FontWeight.Normal,
    fontSize = Qz.TypeScale.mono,
    lineHeight = 18.sp,
    letterSpacing = 0.04.em,
)

val MonoLargeStyle = TextStyle(
    fontFamily = MonoFamily,
    fontWeight = FontWeight.Normal,
    fontSize = Qz.TypeScale.monoLarge,
    lineHeight = 20.sp,
    letterSpacing = 0.04.em,
)

internal fun monoTextStyle(
    size: TextUnit,
    weight: FontWeight,
    letterSpacing: TextUnit,
): TextStyle = (if (size.value >= Qz.TypeScale.monoLarge.value) MonoLargeStyle else MonoStyle).copy(
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
)

val MonoLabelStyle = TextStyle(
    fontFamily = MonoFamily,
    fontWeight = FontWeight.Medium,
    fontSize = Qz.TypeScale.index,
    lineHeight = 18.sp,
    letterSpacing = 0.08.em,
)
