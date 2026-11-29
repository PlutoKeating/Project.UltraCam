package com.ultracam.app.core.model

/** 一次读取的设置快照，界面只消费不可变快照。 */
data class SettingsSnapshot(
    val dualCaptureEnabled: Boolean = true,
    val mirrorFront: Boolean = true,
    val gridEnabled: Boolean = false,
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "UltraCam",
    val exportHeif: Boolean = false,
    val ultraHdrPreferred: Boolean = false,
    val keepOriginals: Boolean = true,
    val flashMode: String = "OFF",
)
