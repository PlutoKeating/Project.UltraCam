package com.ultracam.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Quetzalcoatl 令牌在 Compose 里的唯一来源。
 * 产品代码只准引用这里的名字与数值，不写零散的颜色/尺寸。
 */
object Qz {

    // 画布
    val Void = Color(0xFF000000)
    val Well = Color(0xFF0A0A0A)
    val Elevated = Color(0xFF0E0E0E)

    // 文字梯度
    val Ink = Color(0xFFFFFFFF)
    val InkSoft = Color(0xFFD4D4D4)
    val InkSupport = Color(0xFFB5B5B5)
    val InkSubtle = Color(0xFFA3A3A3)
    val InkSecondary = Color(0xFF8A8A8A)
    val InkQuiet = Color(0xFF666666)
    val InkMuted = Color(0xFF525252)

    // 线
    val Hairline = Color(0x13FFFFFF)
    val HairlineStrong = Color(0x1F2E2E2E)
    val LineControl = Color(0x24FFFFFF)
    val BorderStrong = Color(0x2EFFFFFF)

    // 语义色：只有两个
    val Ice = Color(0xFFBAE6FD)
    val Amber = Color(0xFFE5A03D)

    /** 间距阶梯（由 --qz-space-* 换算）。 */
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
        val xs = 4.dp
        val sm = 5.dp
        val md = 6.dp
        val lg = 8.dp
        val xl = 10.dp
        val xxl = 14.dp
    }

    object Stroke {
        val hair = 1.dp
        val accent = 1.5.dp
        val spine = 1.8.dp
    }

    object Motion {
        const val fast = 120
        const val base = 150
        const val slow = 180
    }

    object TypeScale {
        val display = 32.sp
        val title = 22.sp
        val body = 16.sp
        val control = 14.sp
        val mono = 11.sp
        val monoLarge = 12.sp
        val index = 12.sp
    }

    /** 一屏唯一白色实心的直径。 */
    val shutterSize = 68.dp
    val controlHeight = 44.dp
    val led = 6.dp
}
