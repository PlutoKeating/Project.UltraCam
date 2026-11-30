package com.ultracam.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Quetzalcoatl 颜色的 WCAG 2.1 对比度契约（纯 JVM 测试）。
 *
 * 设计规范要求正文对比度 >= 4.5:1。这里对真实 token 计算相对亮度，
 * 而不是照抄文档数值，避免 token 改动后规范悄悄失效。
 *
 * 分层：
 * - 正文与说明（Ink / InkSoft / InkSupport / InkSubtle / InkSecondary）在所有画布上 >= 4.5:1；
 * - 语义色（Ice / Amber）作为正文色同样 >= 4.5:1；
 * - InkQuiet 只用于分组标签，按大字号/非正文门槛 >= 3:1；
 * - InkMuted 只用于未激活控件与占位符，不承载正文，保留 >= 2.5:1 的下限。
 */
class ContrastTokenTest {

    private val surfaces = linkedMapOf(
        "Void" to Qz.Void,
        "Well" to Qz.Well,
        "Elevated" to Qz.Elevated,
    )

    private val bodyCopy = linkedMapOf(
        "Ink" to Qz.Ink,
        "InkSoft" to Qz.InkSoft,
        "InkSupport" to Qz.InkSupport,
        "InkSubtle" to Qz.InkSubtle,
        "InkSecondary" to Qz.InkSecondary,
    )

    private val accents = linkedMapOf(
        "Ice" to Qz.Ice,
        "Amber" to Qz.Amber,
    )

    @Test
    fun bodyCopyMeetsWcagAaOnEverySurface() {
        for ((surfaceName, surface) in surfaces) {
            for ((tokenName, token) in bodyCopy) {
                val ratio = contrast(token, surface)
                assertTrue(
                    "$tokenName on $surfaceName is ${"%.2f".format(ratio)}:1, expected >= 4.5:1",
                    ratio >= 4.5,
                )
            }
        }
    }

    @Test
    fun semanticAccentsMeetBodyCopyContrast() {
        for ((surfaceName, surface) in surfaces) {
            for ((tokenName, token) in accents) {
                val ratio = contrast(token, surface)
                assertTrue(
                    "$tokenName on $surfaceName is ${"%.2f".format(ratio)}:1, expected >= 4.5:1",
                    ratio >= 4.5,
                )
            }
        }
    }

    @Test
    fun quietGroupLabelKeepsLargeTextContrast() {
        for ((surfaceName, surface) in surfaces) {
            val ratio = contrast(Qz.InkQuiet, surface)
            assertTrue(
                "InkQuiet on $surfaceName is ${"%.2f".format(ratio)}:1, expected >= 3:1",
                ratio >= 3.0,
            )
        }
    }

    @Test
    fun mutedTokenStaysAboveDisabledFloor() {
        val ratio = contrast(Qz.InkMuted, Qz.Void)
        assertTrue(
            "InkMuted on Void is ${"%.2f".format(ratio)}:1, expected >= 2.5:1",
            ratio >= 2.5,
        )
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
        return if (value <= 0.04045) {
            value / 12.92
        } else {
            ((value + 0.055) / 1.055).pow(2.4)
        }
    }
}
