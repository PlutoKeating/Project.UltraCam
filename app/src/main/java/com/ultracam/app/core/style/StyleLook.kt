package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.TextureMode

/**
 * 一次调色在渲染层的完整描述。GPU 路径把它上传成 uniform + 两张纹理
 * （256 级曲线、可选 3D LUT），CPU 路径按同样的顺序逐像素复算。
 */
class StyleLook(
    val presetId: String,
    val curve: FloatArray,
    val matrix: FloatArray,
    val shadowTint: FloatArray,
    val highlightTint: FloatArray,
    val splitStrength: Float,
    val vignette: Float,
    val grain: Float,
    val texture: TextureMode,
    val intensity: Float,
    val lut: CubeLut?,
    val lutStrength: Float,
) {
    companion object {
        val NEUTRAL: StyleLook = StyleComposer.compose(StyleParams.NEUTRAL, null)
    }
}

object StyleComposer {

    fun compose(params: StyleParams, lut: CubeLut?): StyleLook {
        val safe = params.sanitized()
        val preset = safe.preset
        return StyleLook(
            presetId = preset.id,
            curve = ToneCurve.build(preset, safe),
            matrix = ColorMatrix.build(preset, safe),
            shadowTint = rgbOf(preset.shadowTint),
            highlightTint = rgbOf(preset.highlightTint),
            splitStrength = if (preset.shadowTint == null && preset.highlightTint == null) 0f else 1f,
            vignette = preset.vignette,
            grain = safe.effectiveGrain,
            texture = safe.effectiveTexture,
            intensity = safe.intensity,
            lut = lut,
            lutStrength = if (lut == null) 0f else safe.lutStrength,
        )
    }

    private fun rgbOf(color: Int?): FloatArray {
        if (color == null) return floatArrayOf(0f, 0f, 0f)
        return floatArrayOf(
            ((color shr 16) and 0xFF) / 255f,
            ((color shr 8) and 0xFF) / 255f,
            (color and 0xFF) / 255f,
        )
    }
}
