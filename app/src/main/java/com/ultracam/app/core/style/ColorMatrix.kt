package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset

/**
 * 3×3 颜色矩阵，行主序。
 *
 * 顺序：先饱和度，再色温与色调（tint）。饱和度为 0 时三行权重相同，
 * 输出即标准亮度，黑白风格靠它实现。
 */
object ColorMatrix {

    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    fun build(preset: StylePreset, params: StyleParams): FloatArray {
        val saturation = (1f + preset.saturation).coerceIn(0f, 2f)
        val warmth = (preset.warmth + params.warmth).coerceIn(-1f, 1f)
        val tint = preset.tint.coerceIn(-1f, 1f)

        val saturationMatrix = saturationMatrix(saturation)

        val redGain = 1f + warmth * 0.14f + tint * 0.02f
        val greenGain = 1f - tint * 0.07f
        val blueGain = 1f - warmth * 0.14f + tint * 0.02f
        val whiteBalance = floatArrayOf(
            redGain, 0f, 0f,
            0f, greenGain, 0f,
            0f, 0f, blueGain,
        )

        return multiply(whiteBalance, saturationMatrix)
    }

    fun saturationMatrix(saturation: Float): FloatArray {
        val inv = 1f - saturation
        val r = inv * LUMA_R
        val g = inv * LUMA_G
        val b = inv * LUMA_B
        return floatArrayOf(
            r + saturation, g, b,
            r, g + saturation, b,
            r, g, b + saturation,
        )
    }

    /** 3×3 行主序矩阵相乘：result = a × b。 */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        require(a.size == 9 && b.size == 9) { "3×3 矩阵必须为 9 个元素" }
        val out = FloatArray(9)
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                var sum = 0f
                for (k in 0 until 3) {
                    sum += a[row * 3 + k] * b[k * 3 + col]
                }
                out[row * 3 + col] = sum
            }
        }
        return out
    }

    fun apply(matrix: FloatArray, r: Float, g: Float, b: Float): FloatArray = floatArrayOf(
        matrix[0] * r + matrix[1] * g + matrix[2] * b,
        matrix[3] * r + matrix[4] * g + matrix[5] * b,
        matrix[6] * r + matrix[7] * g + matrix[8] * b,
    )
}
