package com.ultracam.app.core.style

import com.ultracam.app.core.model.StylePreset

/** 导入的 .cube 元信息，用于风格页列表。 */
data class LutEntry(
    val id: String,
    val displayName: String,
    val size: Int,
    val importedAtMillis: Long,
)

/**
 * 风格资产仓库：内置预设 + 用户导入的 .cube。
 *
 * 接口本身不依赖 Android，便于在 JVM 单元测试里替换成内存实现。
 */
interface StyleRepository {
    fun presets(): List<StylePreset>

    /** 取查找表；id 为空或不存在时返回 null，调用方按「无 LUT」处理。 */
    fun lut(id: String?): CubeLut?

    /**
     * 预取并解析一批 LUT，返回 id → LUT 的映射。
     *
     * 实现必须在 IO 调度器上读取与解析；缺失、损坏或空 id 直接跳过，不抛异常，
     * 语义与 [lut] 的「无 LUT」一致。界面只消费当前可见/预取窗口内的结果。
     */
    suspend fun preload(ids: Set<String>): Map<String, CubeLut>

    fun importedLuts(): List<LutEntry>

    /** 导入 .cube；失败抛 [CubeFormatException] 或 [java.io.IOException]。 */
    suspend fun importCube(source: CubeSource): LutEntry

    fun deleteImported(id: String)
}

/** 抽象「从哪读 cube」，避免接口直接依赖 Android 的 Uri。 */
interface CubeSource {
    val displayName: String
    suspend fun readText(): String
}
