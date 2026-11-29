package com.ultracam.app.core.style

class CubeFormatException(message: String) : IllegalArgumentException(message)

/**
 * .cube 解析器。只接受三维 LUT，尺寸必须是 33 或 65（AGSL/GL 上传的常规尺寸）。
 * 一维 LUT 会被明确拒绝，而不是悄悄降级成曲线。
 */
object CubeParser {

    val SUPPORTED_SIZES = setOf(33, 65)

    fun parse(text: String, id: String? = null): CubeLut {
        var declaredSize = -1
        var title: String? = null
        val values = ArrayList<Float>(33 * 33 * 33 * 3)
        var lineNumber = 0

        for (rawLine in text.lineSequence()) {
            lineNumber++
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            val upper = line.uppercase()
            when {
                upper.startsWith("TITLE") -> {
                    title = line.substring(5).trim().trim('"')
                }

                upper.startsWith("LUT_3D_SIZE") -> {
                    declaredSize = line.substringAfter("LUT_3D_SIZE").trim().toIntOrNull()
                        ?: throw CubeFormatException("第 $lineNumber 行的 LUT_3D_SIZE 不是整数")
                    if (declaredSize !in SUPPORTED_SIZES) {
                        throw CubeFormatException(
                            "LUT 尺寸 $declaredSize 不支持，仅支持 ${SUPPORTED_SIZES.joinToString(" / ")}",
                        )
                    }
                }

                upper.startsWith("LUT_1D_SIZE") -> {
                    throw CubeFormatException("这是一维 LUT，本应用只支持三维 LUT（33 或 65）")
                }

                upper.startsWith("DOMAIN_MIN") || upper.startsWith("DOMAIN_MAX") -> {
                    val keyword = if (upper.startsWith("DOMAIN_MIN")) "DOMAIN_MIN" else "DOMAIN_MAX"
                    val parts = line.substringAfter(' ').trim().split(Regex("\\s+"))
                    if (parts.size != 3) {
                        throw CubeFormatException("第 $lineNumber 行的 $keyword 需要 3 个数值")
                    }
                    val expected = if (keyword == "DOMAIN_MIN") 0f else 1f
                    if (parts.any { it.toFloatOrNull() != expected }) {
                        throw CubeFormatException("第 $lineNumber 行：只支持 0..1 的 DOMAIN")
                    }
                }

                else -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size != 3) {
                        throw CubeFormatException("第 $lineNumber 行应为 3 个数值，实际为 ${parts.size} 个")
                    }
                    for (part in parts) {
                        val value = part.toFloatOrNull()
                            ?: throw CubeFormatException("第 $lineNumber 行含非数字：$part")
                        if (value < -0.001f || value > 1.001f) {
                            throw CubeFormatException(
                                "第 $lineNumber 行的数值 $value 超出 0..1，只支持常规色域 LUT",
                            )
                        }
                        values.add(value.coerceIn(0f, 1f))
                    }
                }
            }
        }

        if (declaredSize < 0) {
            throw CubeFormatException("缺少 LUT_3D_SIZE，无法确定 LUT 尺寸")
        }
        val expectedValues = declaredSize * declaredSize * declaredSize * 3
        if (values.size != expectedValues) {
            throw CubeFormatException(
                "数据条数不符：$declaredSize³ 需要 ${expectedValues / 3} 行，实际 ${values.size / 3} 行",
            )
        }
        return CubeLut(declaredSize, values.toFloatArray(), id = id, title = title)
    }
}
