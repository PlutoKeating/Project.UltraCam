package com.ultracam.app.core.model

/** 成片可选的质感层。NONE 表示不加。 */
enum class TextureMode { NONE, SOFT_SKIN, GLOW, FILM }

/** 用户对质感的选择：FOLLOW_PRESET 表示沿用风格预设自带质感。 */
enum class TextureChoice { FOLLOW_PRESET, NONE, SOFT_SKIN, GLOW, FILM }

/**
 * 一次调色的全部用户参数。sidecar 里存的就是它，事后「再编辑」改的是同一份结构。
 *
 * 数值语义：
 * - [intensity] 0..1，最终画面与原图混合的比例，0 = 原图；
 * - [tone] -1..1，整体明暗过渡的枢轴偏移；
 * - [warmth] -1..1，叠加在预设色温之上的微调；
 * - [grain] 0..1，叠加在预设颗粒之上的颗粒感；
 * - [lutId] 可选的 .cube 查找表（33³ 或 65³）。
 */
data class StyleParams(
    val presetId: String = StylePresets.NATURAL_ID,
    val intensity: Float = 0.85f,
    val tone: Float = 0f,
    val warmth: Float = 0f,
    val grain: Float = 0f,
    val texture: TextureChoice = TextureChoice.FOLLOW_PRESET,
    val lutId: String? = null,
    val lutStrength: Float = 1f,
) {
    fun sanitized(): StyleParams = copy(
        intensity = intensity.coerceIn(0f, 1f),
        tone = tone.coerceIn(-1f, 1f),
        warmth = warmth.coerceIn(-1f, 1f),
        grain = grain.coerceIn(0f, 1f),
        lutStrength = lutStrength.coerceIn(0f, 1f),
    )

    val preset: StylePreset get() = StylePresets.byId(presetId)

    /** 解析出真正生效的质感：用户显式选择优先，否则跟随预设。 */
    val effectiveTexture: TextureMode
        get() = when (texture) {
            TextureChoice.FOLLOW_PRESET -> preset.texture
            TextureChoice.NONE -> TextureMode.NONE
            TextureChoice.SOFT_SKIN -> TextureMode.SOFT_SKIN
            TextureChoice.GLOW -> TextureMode.GLOW
            TextureChoice.FILM -> TextureMode.FILM
        }

    val effectiveGrain: Float get() = (preset.grain + grain).coerceIn(0f, 1f)

    val effectiveWarmth: Float get() = (preset.warmth + warmth).coerceIn(-1f, 1f)

    companion object {
        /** 完全不动画面的参数，用于「原片」与单元测试基准。 */
        val NEUTRAL = StyleParams(presetId = StylePresets.NATURAL_ID, intensity = 0f)
    }
}

/** 内置风格的固定观感参数（用户不可直接改，只能通过 [StyleParams] 微调）。 */
data class StylePreset(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val tagZh: String,
    val tagEn: String,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val shadowLift: Float = 0f,
    val highlightRoll: Float = 0f,
    val fade: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val texture: TextureMode = TextureMode.NONE,
    val shadowTint: Int? = null,
    val highlightTint: Int? = null,
) {
    fun name(chinese: Boolean): String = if (chinese) nameZh else nameEn
    fun tag(chinese: Boolean): String = if (chinese) tagZh else tagEn
}
