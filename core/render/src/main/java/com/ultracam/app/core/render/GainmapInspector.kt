package com.ultracam.app.core.render

/**
 * 一次 Ultra HDR 字节的增益图检查结果。
 *
 * `width` / `height` 是基础 SDR 图的解码尺寸；`gainMapWidth` / `gainMapHeight`
 * 是增益图自身的尺寸。没有增益图时全部只保留基础尺寸，增益图尺寸为 0。
 */
data class HdrInspection(
    val hasGainMap: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val gainMapWidth: Int = 0,
    val gainMapHeight: Int = 0,
)

/**
 * 只读的 gain map 检查端口。
 *
 * 接口放在 `core:render` 是为了让 [ImagePipeline] 消费，而实现（Android 的
 * `Bitmap.hasGainmap()` / `getGainmap()`）留在 `app`；这样既不需要
 * `core:render -> core:camera`，也不会把平台 API 带进纯 JVM 测试。
 *
 * 实现不得修改传入字节。
 */
interface GainmapInspector {
    fun inspect(bytes: ByteArray): HdrInspection
}

/** 不解析任何字节的默认实现：API 33 与 JVM 单元测试使用。 */
object NoGainmapInspector : GainmapInspector {
    override fun inspect(bytes: ByteArray): HdrInspection = HdrInspection(hasGainMap = false)
}
