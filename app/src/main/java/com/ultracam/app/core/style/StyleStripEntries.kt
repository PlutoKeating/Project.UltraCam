package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets

/**
 * 风格条的内容 = 10 款内置 + 用户导入的 .cube。
 *
 * 导入项在界面上是一个独立条目，但落到参数里仍然是「原色 + 该 LUT」，
 * 这样预设与 LUT 可以自由叠加，sidecar 也只需要记一个 lutId。
 */
object StyleStripEntries {

    const val LUT_PREFIX = "lut:"

    fun build(repository: StyleRepository): List<StylePreset> {
        val builtIn = StylePresets.ALL
        val imported = repository.importedLuts().map { entry ->
            StylePreset(
                id = LUT_PREFIX + entry.id,
                nameZh = entry.displayName.removeSuffix(".cube"),
                nameEn = entry.displayName.removeSuffix(".cube"),
                tagZh = "导入的三维 LUT",
                tagEn = "Imported 3D LUT",
            )
        }
        return builtIn + imported
    }

    fun entryIdOf(params: StyleParams): String =
        params.lutId?.let { LUT_PREFIX + it } ?: params.presetId

    /** 选中某个条目后的参数：内置项清空 LUT，导入项换成「原色 + 该 LUT」。 */
    fun paramsFor(entryId: String, current: StyleParams): StyleParams =
        if (entryId.startsWith(LUT_PREFIX)) {
            current.copy(presetId = StylePresets.NATURAL_ID, lutId = entryId.removePrefix(LUT_PREFIX))
        } else {
            current.copy(presetId = entryId, lutId = null)
        }

    fun lutOf(entryId: String): String? =
        if (entryId.startsWith(LUT_PREFIX)) entryId.removePrefix(LUT_PREFIX) else null
}
