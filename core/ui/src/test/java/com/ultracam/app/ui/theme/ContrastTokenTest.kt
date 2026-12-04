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
 * - 所有承载正常字号文本的 Ink 梯度与语义色（Ice / Amber）在所有画布上 >= 4.5:1；
 * - InkMuted 只作为未激活控件的填充色，不承载正文，因此不参与文本对比度断言。
 */
class ContrastTokenTest {

    private val surfaces = linkedMapOf(
        "mediaSurface" to Qz.mediaSurface,
        "mediaWell" to Qz.mediaWell,
        "mediaElevated" to Qz.mediaElevated,
    )

    private val normalText = linkedMapOf(
        "contentPrimary" to Qz.contentPrimary,
        "contentBody" to Qz.contentBody,
        "contentSupporting" to Qz.contentSupporting,
        "contentSecondary" to Qz.contentSecondary,
    )

    private val accents = linkedMapOf(
        "statusAutomatic" to Qz.statusAutomatic,
        "statusNeedsHuman" to Qz.statusNeedsHuman,
    )

    @Test
    fun normalTextMeetsWcagAaOnEverySurface() {
        for ((surfaceName, surface) in surfaces) {
            for ((tokenName, token) in normalText) {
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
