package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import kotlin.math.pow

/**
 * 色调曲线：把「曝光 / 对比 / 提阴影 / 压高光 / 褪色 / 用户明暗枢轴」合成为 256 级查找表。
 *
 * 曲线在 GPU 与 CPU 两条路径上共用同一份 LUT 数据，保证预览与成片一致。
 * 结果强制单调不减：非单调曲线会在暗部产生硬边。
 */
object ToneCurve {

    const val SIZE = 256

    fun build(preset: StylePreset, params: StyleParams, size: Int = SIZE): FloatArray {
        require(size >= 2) { "LUT 尺寸至少为 2" }
        val exposureGain = 2f.pow(preset.exposure)
        val contrast = preset.contrast
        val shadowLift = preset.shadowLift
        val highlightRoll = preset.highlightRoll
        val fade = preset.fade
        val toneGamma = 1f + params.tone.coerceIn(-1f, 1f) * 0.45f

        val out = FloatArray(size)
        var previous = 0f
        for (i in 0 until size) {
            val x = i.toFloat() / (size - 1)
            var v = x

            // 曝光：整体线性增益
            v *= exposureGain

            // 对比：绕 0.5 中灰拉伸
            v = 0.5f + (v - 0.5f) * (1f + contrast * 0.55f)

            // 提阴影：按暗部权重抬升，不碰高光
            val shadowWeight = (1f - v).coerceIn(0f, 1f)
            v += shadowLift * 0.16f * shadowWeight * shadowWeight

            // 压高光：按亮部权重回压，保留过渡
            val highlightWeight = v.coerceIn(0f, 1f)
            v -= highlightRoll * 0.16f * highlightWeight * highlightWeight * highlightWeight

            // 褪色：抬黑位 + 降白点，做出哑光相纸感
            v = v * (1f - fade * 0.18f) + fade * 0.08f

            // 用户明暗枢轴：0 为不动，>0 提亮中间调
            if (toneGamma != 1f) {
                v = v.coerceIn(0f, 1f).pow(1f / toneGamma)
            }

            v = v.coerceIn(0f, 1f)
            if (v < previous) v = previous
            out[i] = v
            previous = v
        }
        return out
    }
}
