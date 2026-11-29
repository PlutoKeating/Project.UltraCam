package com.ultracam.app.core.style

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CubeParserTest {

    private fun serialize(lut: CubeLut, title: String = "test"): String {
        val builder = StringBuilder()
        builder.append("TITLE \"").append(title).append("\"\n")
        builder.append("# 由测试生成\n")
        builder.append("LUT_3D_SIZE ").append(lut.size).append("\n")
        val raw = lut.raw()
        var i = 0
        while (i < raw.size) {
            builder.append(raw[i]).append(' ')
                .append(raw[i + 1]).append(' ')
                .append(raw[i + 2]).append('\n')
            i += 3
        }
        return builder.toString()
    }

    @Test
    fun `解析恒等 LUT 后采样仍是原色`() {
        val parsed = CubeParser.parse(serialize(CubeLut.identity(33)))
        assertEquals(33, parsed.size)
        val sample = parsed.sample(0.25f, 0.5f, 0.75f)
        assertEquals(0.25f, sample[0], 0.005f)
        assertEquals(0.5f, sample[1], 0.005f)
        assertEquals(0.75f, sample[2], 0.005f)
    }

    @Test
    fun `解析 65 尺寸`() {
        val parsed = CubeParser.parse(serialize(CubeLut.identity(65)))
        assertEquals(65, parsed.size)
    }

    @Test
    fun `拒绝一维 LUT`() {
        val text = "LUT_1D_SIZE 32\n" + "0 0 0\n"
        val error = assertThrows(CubeFormatException::class.java) {
            CubeParser.parse(text)
        }
        assertTrue(error.message!!.contains("三维"))
    }

    @Test
    fun `拒绝不支持的尺寸`() {
        val error = assertThrows(CubeFormatException::class.java) {
            CubeParser.parse("LUT_3D_SIZE 17\n")
        }
        assertTrue(error.message!!.contains("不支持"))
    }

    @Test
    fun `数据条数不足时报错`() {
        val text = "LUT_3D_SIZE 33\n0 0 0\n1 1 1\n"
        val error = assertThrows(CubeFormatException::class.java) {
            CubeParser.parse(text)
        }
        assertTrue(error.message!!.contains("条数不符"))
    }

    @Test
    fun `拒绝超出色域的数值`() {
        val text = "LUT_3D_SIZE 33\n0 0 0\n1.4 0.5 0.5\n"
        val error = assertThrows(CubeFormatException::class.java) {
            CubeParser.parse(text)
        }
        assertTrue(error.message!!.contains("超出"))
    }

    @Test
    fun `接受常见 DOMAIN 声明`() {
        val body = serialize(CubeLut.identity(33))
        val text = body.replace("LUT_3D_SIZE 33", "DOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1 1\nLUT_3D_SIZE 33")
        val parsed = CubeParser.parse(text)
        assertEquals(33, parsed.size)
    }

    @Test
    fun `四面体插值在网格点处精确命中`() {
        val lut = CubeLut.identity(33)
        val step = 1f / 32f
        val sample = lut.sample(step * 8, step * 16, step * 24)
        assertEquals(8 * step, sample[0], 0.001f)
        assertEquals(16 * step, sample[1], 0.001f)
        assertEquals(24 * step, sample[2], 0.001f)
    }
}
