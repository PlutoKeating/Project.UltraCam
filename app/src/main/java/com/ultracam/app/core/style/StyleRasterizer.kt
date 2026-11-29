package com.ultracam.app.core.style

import com.ultracam.app.core.model.TextureMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * CPU 版调色光栅化器。与 GPU 着色器使用同一份 [StyleLook]（同一张曲线 LUT、
 * 同一个矩阵、同一个 3D LUT），用于生成风格条缩略图，以及在没有帧数据时出图。
 *
 * 逐像素顺序：分离色调 → 颜色矩阵 → 曲线 → 3D LUT → 质感 → 暗角 → 颗粒 → 按强度混合。
 */
object StyleRasterizer {

    fun apply(source: IntArray, width: Int, height: Int, look: StyleLook): IntArray {
        require(width > 0 && height > 0) { "尺寸必须为正" }
        require(source.size == width * height) {
            "像素数量 ${source.size} 与 ${width}x$height 不符"
        }
        val blurred = if (look.texture == TextureMode.NONE) null else boxBlur(source, width, height)
        val out = IntArray(source.size)
        val curve = look.curve
        val maxCurveIndex = curve.size - 1
        val intensity = look.intensity.coerceIn(0f, 1f)

        for (y in 0 until height) {
            val ny = if (height > 1) y.toFloat() / (height - 1) * 2f - 1f else 0f
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = source[index]
                val ar = ((pixel shr 16) and 0xFF) / 255f
                val ag = ((pixel shr 8) and 0xFF) / 255f
                val ab = (pixel and 0xFF) / 255f
                var r = ar
                var g = ag
                var b = ab

                // 1. 分离色调：暗部与亮部各自向预设色偏移，偏移量是色度差而不是绝对色
                if (look.splitStrength > 0f) {
                    val luma = luminance(r, g, b)
                    val shadowWeight = (1f - luma).coerceIn(0f, 1f).pow(2f)
                    val highlightWeight = luma.coerceIn(0f, 1f).pow(2f)
                    val amount = 0.35f * look.splitStrength
                    r += (look.shadowTint[0] - luma) * amount * shadowWeight
                    g += (look.shadowTint[1] - luma) * amount * shadowWeight
                    b += (look.shadowTint[2] - luma) * amount * shadowWeight
                    r += (look.highlightTint[0] - luma) * amount * highlightWeight
                    g += (look.highlightTint[1] - luma) * amount * highlightWeight
                    b += (look.highlightTint[2] - luma) * amount * highlightWeight
                }

                // 2. 颜色矩阵（饱和度 + 色温 + 色调）
                val m = look.matrix
                val mr = m[0] * r + m[1] * g + m[2] * b
                val mg = m[3] * r + m[4] * g + m[5] * b
                val mb = m[6] * r + m[7] * g + m[8] * b

                // 3. 曲线
                r = sampleCurve(curve, maxCurveIndex, mr)
                g = sampleCurve(curve, maxCurveIndex, mg)
                b = sampleCurve(curve, maxCurveIndex, mb)

                // 4. 3D LUT
                val lut = look.lut
                if (lut != null && look.lutStrength > 0f) {
                    val mapped = lut.sample(r, g, b)
                    val t = look.lutStrength
                    r += (mapped[0] - r) * t
                    g += (mapped[1] - g) * t
                    b += (mapped[2] - b) * t
                }

                // 5. 质感
                if (blurred != null) {
                    val bp = blurred[index]
                    val br = ((bp shr 16) and 0xFF) / 255f
                    val bg = ((bp shr 8) and 0xFF) / 255f
                    val bb = (bp and 0xFF) / 255f
                    when (look.texture) {
                        TextureMode.SOFT_SKIN -> {
                            val luma = luminance(r, g, b)
                            val strength = 0.5f * (1f - abs(luma - 0.5f) * 1.4f).coerceIn(0f, 1f)
                            r += (br - r) * strength
                            g += (bg - g) * strength
                            b += (bb - b) * strength
                        }

                        TextureMode.GLOW -> {
                            val luma = luminance(r, g, b)
                            val strength = max(0f, (luma - 0.55f) / 0.45f) * 0.45f
                            r += (br - r) * strength
                            g += (bg - g) * strength
                            b += (bb - b) * strength
                        }

                        TextureMode.FILM -> {
                            val nr = r * 0.97f + g * 0.03f
                            val ng = g * 0.98f + b * 0.02f
                            val nb = b * 0.98f + r * 0.02f
                            r = nr
                            g = ng
                            b = nb
                        }

                        TextureMode.NONE -> Unit
                    }
                }

                // 6. 暗角
                if (look.vignette > 0f) {
                    val nx = if (width > 1) x.toFloat() / (width - 1) * 2f - 1f else 0f
                    val distance = sqrt(nx * nx + ny * ny) / sqrt(2f)
                    val falloff = smoothStep(0.55f, 1.0f, distance)
                    val factor = 1f - look.vignette * falloff * 0.55f
                    r *= factor
                    g *= factor
                    b *= factor
                }

                // 7. 颗粒
                if (look.grain > 0f) {
                    val noise = hashedNoise(x, y) * look.grain * 0.10f
                    r += noise
                    g += noise
                    b += noise
                }

                // 8. 按强度与原片混合
                r = ar + (r - ar) * intensity
                g = ag + (g - ag) * intensity
                b = ab + (b - ab) * intensity

                val alpha = (pixel ushr 24) and 0xFF
                out[index] = (alpha shl 24) or
                    (toByte(r) shl 16) or
                    (toByte(g) shl 8) or
                    toByte(b)
            }
        }
        return out
    }

    private fun sampleCurve(curve: FloatArray, maxIndex: Int, value: Float): Float {
        val clamped = value.coerceIn(0f, 1f)
        val position = clamped * maxIndex
        val low = floor(position).toInt().coerceIn(0, maxIndex)
        val high = min(low + 1, maxIndex)
        val frac = position - low
        return curve[low] + (curve[high] - curve[low]) * frac
    }

    private fun luminance(r: Float, g: Float, b: Float): Float = 0.2126f * r + 0.7152f * g + 0.0722f * b

    private fun toByte(value: Float): Int = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 与着色器同构的确定性噪声：同一坐标永远得到同一个值，便于回归测试。 */
    private fun hashedNoise(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h shr 13)) * 1274126177
        h = h xor (h shr 16)
        return (h and 0xFFFF) / 65535f * 2f - 1f
    }

    private fun boxBlur(source: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(source.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dy in -1..1) {
                    val yy = (y + dy).coerceIn(0, height - 1)
                    for (dx in -1..1) {
                        val xx = (x + dx).coerceIn(0, width - 1)
                        val p = source[yy * width + xx]
                        r += (p shr 16) and 0xFF
                        g += (p shr 8) and 0xFF
                        b += p and 0xFF
                        count++
                    }
                }
                out[y * width + x] = (0xFF shl 24) or
                    ((r / count) shl 16) or
                    ((g / count) shl 8) or
                    (b / count)
            }
        }
        return out
    }
}
