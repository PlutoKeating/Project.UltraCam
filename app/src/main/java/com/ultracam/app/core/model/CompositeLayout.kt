package com.ultracam.app.core.model

/** 四种版式：角落小窗、上下分屏、左右分屏、全幅叠化。 */
enum class LayoutPreset { CORNER_PIP, TOP_BOTTOM, LEFT_RIGHT, FULL_BLEND }

/** 角落小窗的锚点。 */
enum class PipCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/**
 * 一次拍摄的构图参数。预览叠加层、照片合成、视频合成共享同一份实例，
 * 快门/开录瞬间各取一次快照，因此三者观感一致。
 */
data class CompositeLayout(
    val preset: LayoutPreset = LayoutPreset.CORNER_PIP,
    /** 小窗宽度占画布宽度的比例。 */
    val secondaryScale: Float = 0.30f,
    val corner: PipCorner = PipCorner.BOTTOM_RIGHT,
    /** 边距占画布宽度的比例。 */
    val marginRatio: Float = 0.035f,
    /** 圆角半径占小窗短边的比例。 */
    val cornerRadiusRatio: Float = 0.08f,
    /** 描边宽度占小窗短边的比例。 */
    val borderWidthRatio: Float = 0.006f,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    /** true 表示后置为主画面；false 表示前置为主画面（主次互换）。 */
    val primaryIsBack: Boolean = true,
    /** 叠化版式下副图的不透明度。 */
    val blendOpacity: Float = 0.5f,
) {
    /** 把所有比例夹到合法区间，避免外部写入非法值导致渲染异常。 */
    fun sanitized(): CompositeLayout = copy(
        secondaryScale = secondaryScale.coerceIn(0.12f, 0.6f),
        marginRatio = marginRatio.coerceIn(0f, 0.12f),
        cornerRadiusRatio = cornerRadiusRatio.coerceIn(0f, 0.5f),
        borderWidthRatio = borderWidthRatio.coerceIn(0f, 0.05f),
        blendOpacity = blendOpacity.coerceIn(0f, 1f),
    )

    fun withPreset(preset: LayoutPreset): CompositeLayout = copy(preset = preset)

    companion object {
        val DEFAULT = CompositeLayout()

        /** 版式的稳定顺序，供界面按固定顺序排列。 */
        val PRESET_ORDER: List<LayoutPreset> = listOf(
            LayoutPreset.CORNER_PIP,
            LayoutPreset.TOP_BOTTOM,
            LayoutPreset.LEFT_RIGHT,
            LayoutPreset.FULL_BLEND,
        )
    }
}
