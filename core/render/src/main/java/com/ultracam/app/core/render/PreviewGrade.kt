package com.ultracam.app.core.render

import android.graphics.ColorMatrix
import com.ultracam.app.core.style.StyleLook

/**
 * 取景画面的色彩近似。
 *
 * 完整风格（曲线 + 3D LUT + 质感 + 颗粒 + 暗角）在成片与风格缩略图上按逐像素计算；
 * 实时取景用的是系统 RenderEffect + [ColorMatrix]，因此这里把曲线在中间调的斜率
 * 折算成对比度、把黑位偏移折算成亮度，得到「色彩走向一致、细节略简」的预览。
 */
object PreviewGrade {

    fun colorMatrix(look: StyleLook): ColorMatrix? {
        val intensity = look.intensity.coerceIn(0f, 1f)
        if (intensity <= 0.001f) return null
        val curve = look.curve
        val lowIndex = (curve.size * 0.25f).toInt().coerceIn(0, curve.size - 1)
        val highIndex = (curve.size * 0.75f).toInt().coerceIn(0, curve.size - 1)
        val slope = ((curve[highIndex] - curve[lowIndex]) / 0.5f).coerceIn(0.2f, 2.5f)
        val black = curve[0]
        val translate = (black + (0.5f - 0.5f * slope)) * 255f

        val m = look.matrix
        val identity = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
        val target = floatArrayOf(
            slope * m[0], slope * m[1], slope * m[2],
            slope * m[3], slope * m[4], slope * m[5],
            slope * m[6], slope * m[7], slope * m[8],
        )
        val blended = FloatArray(9) { index ->
            identity[index] + (target[index] - identity[index]) * intensity
        }
        val offset = translate * intensity
        val values = floatArrayOf(
            blended[0], blended[1], blended[2], 0f, offset,
            blended[3], blended[4], blended[5], 0f, offset,
            blended[6], blended[7], blended[8], 0f, offset,
            0f, 0f, 0f, 1f, 0f,
        )
        return ColorMatrix(values)
    }
}
