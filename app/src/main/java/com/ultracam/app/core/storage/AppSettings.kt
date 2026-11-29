package com.ultracam.app.core.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次读取的设置快照，界面只消费不可变快照。 */
data class SettingsSnapshot(
    val dualCaptureEnabled: Boolean = true,
    val mirrorFront: Boolean = true,
    val gridEnabled: Boolean = false,
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "UltraCam",
    val exportHeif: Boolean = false,
    val ultraHdrPreferred: Boolean = false,
    val rawEnabled: Boolean = false,
    val keepOriginals: Boolean = true,
    val flashMode: String = "OFF",
)

/** SharedPreferences 包装：写入后立即广播新快照，界面不用轮询。 */
class AppSettings(context: Context) {

    private val preferences: SharedPreferences =
        context.getSharedPreferences("ultracam_settings", Context.MODE_PRIVATE)

    private val state = MutableStateFlow(read())

    val snapshot: StateFlow<SettingsSnapshot> = state.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        state.value = read()
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    fun update(transform: (SettingsSnapshot) -> SettingsSnapshot) {
        val next = transform(state.value)
        preferences.edit()
            .putBoolean(KEY_DUAL, next.dualCaptureEnabled)
            .putBoolean(KEY_MIRROR, next.mirrorFront)
            .putBoolean(KEY_GRID, next.gridEnabled)
            .putBoolean(KEY_WATERMARK, next.watermarkEnabled)
            .putString(KEY_WATERMARK_TEXT, next.watermarkText)
            .putBoolean(KEY_HEIF, next.exportHeif)
            .putBoolean(KEY_ULTRA_HDR, next.ultraHdrPreferred)
            .putBoolean(KEY_RAW, next.rawEnabled)
            .putBoolean(KEY_KEEP_ORIGINALS, next.keepOriginals)
            .putString(KEY_FLASH, next.flashMode)
            .apply()
        state.value = next
    }

    private fun read(): SettingsSnapshot = SettingsSnapshot(
        dualCaptureEnabled = preferences.getBoolean(KEY_DUAL, true),
        mirrorFront = preferences.getBoolean(KEY_MIRROR, true),
        gridEnabled = preferences.getBoolean(KEY_GRID, false),
        watermarkEnabled = preferences.getBoolean(KEY_WATERMARK, false),
        watermarkText = preferences.getString(KEY_WATERMARK_TEXT, "UltraCam") ?: "UltraCam",
        exportHeif = preferences.getBoolean(KEY_HEIF, false),
        ultraHdrPreferred = preferences.getBoolean(KEY_ULTRA_HDR, false),
        rawEnabled = preferences.getBoolean(KEY_RAW, false),
        keepOriginals = preferences.getBoolean(KEY_KEEP_ORIGINALS, true),
        flashMode = preferences.getString(KEY_FLASH, "OFF") ?: "OFF",
    )

    companion object {
        private const val KEY_DUAL = "dual_capture_enabled"
        private const val KEY_MIRROR = "mirror_front"
        private const val KEY_GRID = "grid_enabled"
        private const val KEY_WATERMARK = "watermark_enabled"
        private const val KEY_WATERMARK_TEXT = "watermark_text"
        private const val KEY_HEIF = "export_heif"
        private const val KEY_ULTRA_HDR = "ultra_hdr"
        private const val KEY_RAW = "raw_capture"
        private const val KEY_KEEP_ORIGINALS = "keep_originals"
        private const val KEY_FLASH = "flash_mode"
    }
}
