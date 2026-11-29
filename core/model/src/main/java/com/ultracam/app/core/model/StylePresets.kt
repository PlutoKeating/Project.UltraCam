package com.ultracam.app.core.model

/**
 * 十款内置风格。全部为本项目自建的观感参数，命名自拟，
 * 不使用任何第三方的风格名、LUT 或商标。
 */
object StylePresets {

    const val NATURAL_ID = "natural"

    val NATURAL = StylePreset(
        id = NATURAL_ID,
        nameZh = "原色",
        nameEn = "Natural",
        tagZh = "接近现场，只把层次拉开",
        tagEn = "Close to life, with more separation",
        exposure = 0.04f,
        contrast = 0.06f,
        saturation = 0.02f,
        highlightRoll = 0.06f,
        vignette = 0.04f,
        grain = 0.02f,
    )

    val WARM_FILM = StylePreset(
        id = "warm_film",
        nameZh = "暖负片",
        nameEn = "Warm Negative",
        tagZh = "暖肤色，阴影偏棕",
        tagEn = "Warm skin, brown shadows",
        exposure = 0.02f,
        contrast = 0.14f,
        saturation = -0.04f,
        warmth = 0.44f,
        tint = 0.04f,
        shadowLift = 0.12f,
        highlightRoll = 0.18f,
        fade = 0.10f,
        vignette = 0.14f,
        grain = 0.10f,
        texture = TextureMode.FILM,
        shadowTint = 0x40301C,
        highlightTint = 0xFFE0B8,
    )

    val COOL_FILM = StylePreset(
        id = "cool_film",
        nameZh = "冷负片",
        nameEn = "Cool Negative",
        tagZh = "青蓝阴影，克制的饱和",
        tagEn = "Cyan shadows, restrained colour",
        contrast = 0.10f,
        saturation = -0.08f,
        warmth = -0.32f,
        tint = -0.02f,
        shadowLift = 0.08f,
        highlightRoll = 0.16f,
        fade = 0.08f,
        vignette = 0.12f,
        grain = 0.10f,
        texture = TextureMode.FILM,
        shadowTint = 0x1C3444,
        highlightTint = 0xE8ECF0,
    )

    val HIGH_KEY = StylePreset(
        id = "high_key",
        nameZh = "高调",
        nameEn = "High Key",
        tagZh = "亮部通透，阴影几乎不见",
        tagEn = "Open highlights, almost no shadow",
        exposure = 0.44f,
        contrast = -0.18f,
        saturation = -0.05f,
        warmth = 0.05f,
        shadowLift = 0.40f,
        highlightRoll = 0.30f,
        fade = 0.06f,
        vignette = 0f,
        grain = 0.03f,
        texture = TextureMode.SOFT_SKIN,
    )

    val LOW_KEY = StylePreset(
        id = "low_key",
        nameZh = "低调",
        nameEn = "Low Key",
        tagZh = "压暗四角，留住窗光",
        tagEn = "Dark corners, one window of light",
        exposure = -0.24f,
        contrast = 0.34f,
        saturation = -0.10f,
        warmth = -0.05f,
        highlightRoll = 0.10f,
        vignette = 0.36f,
        grain = 0.08f,
    )

    val FADED = StylePreset(
        id = "faded",
        nameZh = "褪色",
        nameEn = "Faded",
        tagZh = "低反差，像放了很久的相纸",
        tagEn = "Low contrast, like old paper",
        exposure = 0.08f,
        contrast = -0.10f,
        saturation = -0.24f,
        warmth = 0.10f,
        tint = 0.02f,
        shadowLift = 0.36f,
        highlightRoll = 0.24f,
        fade = 0.28f,
        vignette = 0.10f,
        grain = 0.12f,
        texture = TextureMode.FILM,
    )

    val GRAPHITE = StylePreset(
        id = "graphite",
        nameZh = "石墨",
        nameEn = "Graphite",
        tagZh = "黑白，中间调压给细节",
        tagEn = "Black and white, detail in the midtones",
        contrast = 0.24f,
        saturation = -1f,
        shadowLift = 0.06f,
        highlightRoll = 0.14f,
        fade = 0.04f,
        vignette = 0.20f,
        grain = 0.14f,
        texture = TextureMode.FILM,
    )

    val HORIZON = StylePreset(
        id = "horizon",
        nameZh = "天际线",
        nameEn = "Horizon",
        tagZh = "暗部偏青，暖部偏橙",
        tagEn = "Teal shadows, orange warmth",
        contrast = 0.18f,
        saturation = 0.10f,
        warmth = 0.08f,
        tint = 0.06f,
        shadowLift = 0.05f,
        highlightRoll = 0.10f,
        vignette = 0.12f,
        grain = 0.05f,
        shadowTint = 0x0E3A46,
        highlightTint = 0xFFC078,
    )

    val SOFT_SKIN = StylePreset(
        id = "soft_skin",
        nameZh = "柔肤",
        nameEn = "Soft Skin",
        tagZh = "磨平细碎纹理，保留五官",
        tagEn = "Smooths texture, keeps the features",
        exposure = 0.14f,
        contrast = -0.05f,
        saturation = -0.05f,
        warmth = 0.12f,
        tint = 0.02f,
        shadowLift = 0.18f,
        highlightRoll = 0.24f,
        fade = 0.05f,
        vignette = 0.05f,
        grain = 0.02f,
        texture = TextureMode.SOFT_SKIN,
    )

    val HALO = StylePreset(
        id = "halo",
        nameZh = "光晕",
        nameEn = "Halo",
        tagZh = "亮部向外散开一层薄光",
        tagEn = "A thin bloom around the highlights",
        exposure = 0.24f,
        contrast = 0.02f,
        saturation = -0.04f,
        warmth = 0.08f,
        shadowLift = 0.18f,
        highlightRoll = 0.46f,
        fade = 0.14f,
        vignette = 0.08f,
        grain = 0.04f,
        texture = TextureMode.GLOW,
        highlightTint = 0xFFEBD2,
    )

    val ALL: List<StylePreset> = listOf(
        NATURAL,
        WARM_FILM,
        COOL_FILM,
        HIGH_KEY,
        LOW_KEY,
        FADED,
        GRAPHITE,
        HORIZON,
        SOFT_SKIN,
        HALO,
    )

    private val byId: Map<String, StylePreset> = ALL.associateBy { it.id }

    fun byId(id: String): StylePreset = byId[id] ?: NATURAL

    fun isBuiltIn(id: String): Boolean = byId.containsKey(id)
}
