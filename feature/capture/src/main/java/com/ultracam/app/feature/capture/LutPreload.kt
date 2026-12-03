package com.ultracam.app.feature.capture

import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.style.StyleLook
import com.ultracam.app.core.style.StyleStripEntries

/**
 * 风格条的可见/预取窗口。
 *
 * 保留选中 LUT，其余名额分给实际布局的条目与紧随其后的一个预取条目。
 */
object LutPreloadWindow {

    const val MAX_LUTS = 4

    fun idsOf(entries: List<StylePreset>, selectedEntryId: String, visible: List<String>): List<String> {
        val entryIds = entries.map { it.id }
        val last = entryIds.indexOf(visible.lastOrNull())
        val next = if (last >= 0) entryIds.getOrNull(last + 1) else null
        return (listOf(selectedEntryId) + visible + listOfNotNull(next)).asSequence()
            .filter { it in entryIds }.mapNotNull(StyleStripEntries::lutOf)
            .distinct().take(MAX_LUTS).toList()
    }
}

/**
 * 只接受当前窗口内的预加载结果：超过 4 项的输入被截断，旧窗口的迟到结果不会留在状态里。
 */
fun CaptureUiState.withPreloadedLuts(
    preloaded: Map<String, CubeLut>,
    window: List<String>,
): CaptureUiState {
    val bounded = window.asSequence()
        .distinct()
        .mapNotNull { id -> preloaded[id]?.let { id to it } }
        .take(LutPreloadWindow.MAX_LUTS)
        .toMap()
    return copy(loadedLuts = bounded)
}

/**
 * 取景预览的 look 只从 [CaptureUiState.loadedLuts] 取 LUT。
 *
 * 组合期因此没有任何读盘入口：LUT 由 ViewModel 预加载进状态，选中项变化只触发重组。
 */
fun livePreviewLook(state: CaptureUiState): StyleLook =
    StyleComposer.compose(state.style, state.style.lutId?.let(state.loadedLuts::get))
