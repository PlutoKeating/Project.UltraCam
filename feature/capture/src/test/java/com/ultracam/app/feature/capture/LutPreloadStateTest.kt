package com.ultracam.app.feature.capture

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.StyleStripEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 可见/预取窗口与有界状态：窗口最多 4 个 LUT，`loadedLuts` 只保留窗口内的项，
 * 取景 look 只从这份状态取 LUT——组合期没有任何读盘入口。
 */
class LutPreloadStateTest {

    private val entries = listOf(
        builtIn(StylePresets.NATURAL_ID),
        builtIn("warm"),
        imported("a"),
        imported("b"),
        imported("c"),
        imported("d"),
        imported("e"),
        imported("f"),
    )

    @Test
    fun windowPinsSelectedAndUsesRemainingSlotsForVisibleLutsThenOnePrefetch() {
        assertEquals(listOf("a", "d", "e", "f"), LutPreloadWindow.idsOf(entries, "lut:a", listOf("lut:d", "lut:e")))
        assertEquals(listOf("a", "b", "c", "d"), LutPreloadWindow.idsOf(entries, "lut:a", entries.drop(3).map { it.id }))
    }

    @Test
    fun windowSkipsEntriesWithoutLut() {
        val onlyBuiltIns = entries.take(2)

        assertTrue(LutPreloadWindow.idsOf(onlyBuiltIns, StylePresets.NATURAL_ID, onlyBuiltIns.map { it.id }).isEmpty())
    }

    @Test
    fun loadedLutsKeepOnlyTheCurrentWindow() {
        val state = CaptureUiState(
            style = StyleParams(presetId = StylePresets.NATURAL_ID, lutId = "d"),
            styleEntries = entries,
            selectedEntryId = "lut:d",
        )
        val preloaded = listOf("a", "b", "c", "d", "e", "f").associateWith { CubeLut.identity(2) }

        val window = LutPreloadWindow.idsOf(entries, "lut:d", listOf("lut:c", "lut:d", "lut:e"))
        val bounded = state.withPreloadedLuts(preloaded, window)

        assertEquals(4, bounded.loadedLuts.size)
        assertTrue(bounded.loadedLuts.keys.all { it in window })
        assertSame(preloaded.getValue("d"), bounded.loadedLuts.getValue("d"))
        assertFalse("a" in bounded.loadedLuts)
        assertFalse("b" in bounded.loadedLuts)
    }

    @Test
    fun livePreviewLookOnlyUsesLoadedLuts() {
        val lut = CubeLut.identity(2)
        val state = CaptureUiState(
            style = StyleParams(presetId = StylePresets.NATURAL_ID, lutId = "d"),
        )

        assertNull("没有预加载结果时不能读盘，只能按无 LUT 组合", livePreviewLook(state).lut)

        val preloaded = state.copy(loadedLuts = mapOf("d" to lut))
        assertSame(lut, livePreviewLook(preloaded).lut)
    }

    private fun builtIn(id: String) = StylePreset(
        id = id,
        nameZh = id,
        nameEn = id,
        tagZh = id,
        tagEn = id,
    )

    private fun imported(id: String) = builtIn(StyleStripEntries.LUT_PREFIX + id)
}
