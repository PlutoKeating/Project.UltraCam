package com.ultracam.app.core.style

/**
 * 三维查找表（.cube）。数据按 .cube 约定排列：红色变化最快，
 * 即 index = ((b * size + g) * size + r) * 3。
 *
 * 采样使用四面体插值，与 GPU 着色器中的算法一致。
 */
class CubeLut(
    val size: Int,
    private val data: FloatArray,
    val id: String? = null,
    val title: String? = null,
) {
    init {
        require(size >= 2) { "LUT 尺寸过小: $size" }
        require(data.size == size * size * size * 3) {
            "LUT 数据长度不符：期望 ${size * size * size * 3}，实际 ${data.size}"
        }
    }

    val entryCount: Int get() = size * size * size

    fun raw(): FloatArray = data

    private fun at(r: Int, g: Int, b: Int, channel: Int): Float {
        val rr = r.coerceIn(0, size - 1)
        val gg = g.coerceIn(0, size - 1)
        val bb = b.coerceIn(0, size - 1)
        return data[((bb * size + gg) * size + rr) * 3 + channel]
    }

    /** 输入 0..1 的 sRGB 分量，返回 0..1 的三元组。 */
    fun sample(r: Float, g: Float, b: Float): FloatArray = FloatArray(3).also { sampleInto(r, g, b, it) }

    /** 将采样的 RGB 写入调用方的 out[0..2]。 */
    fun sampleInto(r: Float, g: Float, b: Float, out: FloatArray) {
        val maxIndex = size - 1
        val rf = r.coerceIn(0f, 1f) * maxIndex
        val gf = g.coerceIn(0f, 1f) * maxIndex
        val bf = b.coerceIn(0f, 1f) * maxIndex

        val r0 = rf.toInt().coerceIn(0, maxIndex)
        val g0 = gf.toInt().coerceIn(0, maxIndex)
        val b0 = bf.toInt().coerceIn(0, maxIndex)
        val dr = rf - r0
        val dg = gf - g0
        val db = bf - b0

        for (c in 0 until 3) {
            val c000 = at(r0, g0, b0, c)
            val c111 = at(r0 + 1, g0 + 1, b0 + 1, c)
            out[c] = when {
                dr >= dg && dg >= db -> {
                    val c100 = at(r0 + 1, g0, b0, c)
                    val c110 = at(r0 + 1, g0 + 1, b0, c)
                    c000 + dr * (c100 - c000) + dg * (c110 - c100) + db * (c111 - c110)
                }
                dr >= db && db > dg -> {
                    val c100 = at(r0 + 1, g0, b0, c)
                    val c101 = at(r0 + 1, g0, b0 + 1, c)
                    c000 + dr * (c100 - c000) + db * (c101 - c100) + dg * (c111 - c101)
                }
                dr > dg -> {
                    val c001 = at(r0, g0, b0 + 1, c)
                    val c101 = at(r0 + 1, g0, b0 + 1, c)
                    c000 + db * (c001 - c000) + dr * (c101 - c001) + dg * (c111 - c101)
                }
                db >= dg -> {
                    val c001 = at(r0, g0, b0 + 1, c)
                    val c011 = at(r0, g0 + 1, b0 + 1, c)
                    c000 + db * (c001 - c000) + dg * (c011 - c001) + dr * (c111 - c011)
                }
                db >= dr -> {
                    val c010 = at(r0, g0 + 1, b0, c)
                    val c011 = at(r0, g0 + 1, b0 + 1, c)
                    c000 + dg * (c010 - c000) + db * (c011 - c010) + dr * (c111 - c011)
                }
                else -> {
                    val c010 = at(r0, g0 + 1, b0, c)
                    val c110 = at(r0 + 1, g0 + 1, b0, c)
                    c000 + dg * (c010 - c000) + dr * (c110 - c010) + db * (c111 - c110)
                }
            }
        }
    }

    companion object {
        /** 恒等 LUT，用于单元测试与「导入后对比」。 */
        fun identity(size: Int = 33): CubeLut {
            val data = FloatArray(size * size * size * 3)
            val maxIndex = size - 1
            var index = 0
            for (b in 0 until size) {
                for (g in 0 until size) {
                    for (r in 0 until size) {
                        data[index++] = r.toFloat() / maxIndex
                        data[index++] = g.toFloat() / maxIndex
                        data[index++] = b.toFloat() / maxIndex
                    }
                }
            }
            return CubeLut(size, data)
        }
    }
}
